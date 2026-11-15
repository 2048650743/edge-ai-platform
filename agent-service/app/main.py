import os
os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")
os.environ.setdefault("HF_HUB_OFFLINE", "1")

import asyncio
import json
import logging
import uuid
from contextlib import asynccontextmanager
from datetime import datetime
from typing import Any, Dict, Optional

from fastapi import FastAPI, HTTPException, WebSocket, WebSocketDisconnect, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse, JSONResponse

from app.agents.workflow import workflow
from app.config import settings
from app.memory.manager import memory_manager
from app.nacos_client import NacosClient
from app.rag.knowledge_loader import initialize_knowledge_base
from app.schemas import (
    AgentStatus,
    AgentStep,
    ChatRequest,
    ChatResponse,
    DiagnosisRequest,
    DiagnosisResponse,
    HealthResponse,
    ReviewDecision,
    SimpleDiagnosisRequest,
    SimpleDiagnosisResponse,
)
from app.websocket.manager import ws_manager
from app.middleware.rate_limiter import rate_limiter, sliding_limiter
from app.middleware.degradation import RateLimitExceededError
from app.queue.rabbitmq import setup_queues, close_rabbitmq, publish_task
from app.queue.worker import start_workers, stop_workers
from app.tracing.tracer import tracer
from app.middleware.concurrency import ConcurrencyControlMiddleware, GracefulShutdownMiddleware
from app.redis_pool import get_shared_redis

# OpenTelemetry distributed tracing
from app.telemetry import setup_telemetry, instrument_app, shutdown_telemetry

logger = logging.getLogger(__name__)

# #region debug-point instrumentation
import urllib.request
_DEBUG_SERVER_URL = 'http://127.0.0.1:7777/event'
_DEBUG_SESSION_ID = 'agent-fetch-failed'
def _debug_log_sync(hypothesis_id: str, location: str, msg: str, data: dict = None):
    try:
        payload = json.dumps({"sessionId": _DEBUG_SESSION_ID, "runId": "pre", "hypothesisId": hypothesis_id, "location": location, "msg": f"[DEBUG] {msg}", "data": data or {}, "ts": datetime.now().isoformat()}).encode()
        req = urllib.request.Request(_DEBUG_SERVER_URL, data=payload, headers={"Content-Type": "application/json"}, method='POST')
        urllib.request.urlopen(req, timeout=2)
    except Exception:
        pass
async def _debug_log(hypothesis_id: str, location: str, msg: str, data: dict = None):
    try:
        await asyncio.get_event_loop().run_in_executor(None, _debug_log_sync, hypothesis_id, location, msg, data)
    except Exception:
        pass
# #endregion

nacos_client = NacosClient(
    server_addr=settings.NACOS_SERVER_ADDR,
    namespace=settings.NACOS_NAMESPACE,
    service_name=settings.SERVICE_NAME,
    service_ip=settings.SERVICE_IP,
    service_port=settings.SERVICE_PORT,
)

_llm_connected = False
_rag_ready = False
_memory_ready = False


@asynccontextmanager
async def lifespan(app: FastAPI):
    global _llm_connected, _rag_ready, _memory_ready

    # Initialize OpenTelemetry tracing
    if settings.OTEL_ENABLED:
        setup_telemetry(service_name=settings.SERVICE_NAME)
        instrument_app(app)
        logger.info("OpenTelemetry tracing enabled")

    nacos_client.register()
    nacos_client.start_heartbeat()

    try:
        from app.llm.factory import create_llm
        llm = create_llm()
        _llm_connected = True
        logger.info("LLM connection verified")
    except Exception as e:
        logger.warning(f"LLM connection check failed: {e}")

    try:
        await asyncio.wait_for(initialize_knowledge_base(), timeout=30)
        _rag_ready = True
        logger.info("RAG knowledge base initialized")
    except asyncio.TimeoutError:
        logger.warning("RAG initialization timed out after 30s, continuing without RAG")
    except Exception as e:
        logger.warning(f"RAG initialization failed: {e}")

    try:
        from app.memory.short_term import get_redis
        r = await get_redis()
        await r.ping()
        _memory_ready = True
        logger.info("Memory system initialized")
    except Exception as e:
        logger.warning(f"Memory system initialization failed: {e}")

    try:
        await setup_queues()
        logger.info("RabbitMQ queues initialized")
    except Exception as e:
        logger.warning(f"RabbitMQ initialization failed: {e}")

    # Register Saga steps for distributed transaction coordination
    try:
        from app.saga.diagnosis_saga import register_diagnosis_saga
        register_diagnosis_saga()
        logger.info("Diagnosis Saga registered")
    except Exception as e:
        logger.warning(f"Saga registration failed: {e}")

    try:
        if settings.GRAPH_RAG_ENABLED:
            from app.graph.medical_data import initialize_medical_graph
            await initialize_medical_graph()
            logger.info("Medical knowledge graph initialized")
    except Exception as e:
        logger.warning(f"Knowledge graph initialization failed: {e}")

    yield

    try:
        await stop_workers()
    except Exception:
        pass

    try:
        from app.http_pool import close_http_client
        await close_http_client()
    except Exception:
        pass

    try:
        from app.graph.neo4j_store import close_neo4j
        await close_neo4j()
    except Exception:
        pass

    nacos_client.stop_heartbeat()
    nacos_client.deregister()

    # Shutdown OpenTelemetry
    if settings.OTEL_ENABLED:
        shutdown_telemetry()


app = FastAPI(
    title="FHGNet Agent Service",
    version="1.0.0",
    description="Multi-Agent ECG Diagnosis System powered by LangGraph",
    lifespan=lifespan,
)

# Ensure all Pydantic models serialize using camelCase aliases
from fastapi.responses import JSONResponse

class AliasJSONResponse(JSONResponse):
    def render(self, content: Any) -> bytes:
        if hasattr(content, "model_dump"):
            return super().render(content.model_dump(by_alias=True))
        return super().render(content)

app.default_response_class = AliasJSONResponse

# 入站内部令牌校验（HTTP 401 / WebSocket 握手拒绝）。
# 需注册在 CORSMiddleware 之前，使 CORS 位于外层：浏览器 preflight OPTIONS 由 CORS
# 直接短路应答，不会被令牌校验拦截。
from app.middleware.internal_auth import InternalTokenMiddleware

app.add_middleware(InternalTokenMiddleware)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

graceful_shutdown = GracefulShutdownMiddleware(app)
app.add_middleware(ConcurrencyControlMiddleware)

try:
    from app.mcp.server import mcp_server
    sse_transport = mcp_server.get_sse_transport()

    @app.get("/mcp/sse")
    async def mcp_sse(request: Request):
        return await sse_transport.handle_sse_connection(request)

    @app.post("/mcp/messages")
    async def mcp_messages(request: Request):
        return await sse_transport.handle_post_message(request)

    logger.info("MCP Server SSE endpoints mounted at /mcp/sse and /mcp/messages")
except Exception as e:
    logger.warning(f"MCP Server initialization skipped: {e}")


@app.get("/health", response_model=HealthResponse)
async def health():
    return HealthResponse(
        status="ok",
        llm_connected=_llm_connected,
        rag_ready=_rag_ready,
        memory_ready=_memory_ready,
    )


@app.get("/v1/saga/{saga_id}")
async def get_saga_status(saga_id: str):
    """Query saga execution status for distributed transaction monitoring."""
    from app.saga import saga_orchestrator
    state = await saga_orchestrator.get_saga_state(saga_id)
    if not state:
        raise HTTPException(status_code=404, detail=f"Saga {saga_id} not found")
    return state


@app.post("/v1/diagnosis", response_model=DiagnosisResponse)
async def create_diagnosis(request: DiagnosisRequest):
    from app.telemetry import get_tracer
    _tracer = get_tracer()

    with _tracer.start_as_current_span("diagnosis.request", attributes={
        "patient.id": request.patient_id,
        "request.id": request.request_id,
        "signal.length": len(request.signal),
        "sampling.rate": request.sampling_rate,
    }) as span:
        # Idempotency check: reject duplicate request_id within 5 minutes
        idempotency_key = f"idempotency:{request.request_id}"
        try:
            r = await get_shared_redis()
            existing = await r.get(idempotency_key)
            if existing:
                logger.warning(f"Duplicate request detected: {request.request_id}")
                raise HTTPException(status_code=409, detail="Duplicate request: this request_id has already been processed")
            await r.setex(idempotency_key, 300, "1")
        except HTTPException:
            raise
        except Exception:
            pass  # Redis unavailable, skip idempotency check

        session_id = str(uuid.uuid4())

        memory_context = {}
        try:
            memory_context = await memory_manager.get_context_for_session(request.patient_id)
        except Exception as e:
            logger.warning(f"Failed to load memory context: {e}")

        try:
            result = await workflow.run(
                session_id=session_id,
                request_id=request.request_id,
                patient_id=request.patient_id,
                sampling_rate=request.sampling_rate,
                signal=request.signal,
                metadata=request.metadata,
                short_term_memory=memory_context.get("recent_diagnoses", []),
                long_term_memory_summary=memory_context.get("long_term_memory_summary"),
            )

            if result.get("status") == AgentStatus.COMPLETED:
                # Execute Saga for cross-service distributed transaction
                try:
                    from app.saga import SagaContext
                    from app.saga.diagnosis_saga import saga_orchestrator, SAGA_NAME

                    saga_ctx = SagaContext(
                        saga_id=str(uuid.uuid4()),
                        session_id=session_id,
                        request_id=request.request_id,
                        patient_id=request.patient_id,
                        data={
                            "sampling_rate": request.sampling_rate,
                            "signal": request.signal,
                            "summary": result.get("explanation_summary", ""),
                        },
                    )
                    saga_result = await saga_orchestrator.execute(SAGA_NAME, saga_ctx)

                    if saga_result.status.value == "COMPENSATED":
                        logger.warning(f"[Saga] Diagnosis compensated for {request.request_id}")
                        result["saga_status"] = "COMPENSATED"
                    else:
                        result["saga_status"] = "COMPLETED"
                except Exception as e:
                    logger.warning(f"Saga execution failed (non-critical): {e}")
                    # Saga failure is non-critical: the agent workflow result is still valid
                    result["saga_status"] = "SKIPPED"

                span.set_attribute("diagnosis.predicted_class", result.get("analysis_predicted_class", ""))
                span.set_attribute("diagnosis.confidence", result.get("analysis_confidence", 0))
                span.set_attribute("diagnosis.risk_level", result.get("analysis_risk_level", ""))

                # NOTE: Auto-persist removed - doctor reviews drafts on Dashboard and submits manually
                # try:
                #     await _persist_agent_results(
                #         request_id=request.request_id,
                #         patient_id=request.patient_id,
                #         session_id=session_id,
                #         final_state=result,
                #     )
                # except Exception as e:
                #     logger.warning(f"Failed to persist agent results to DB: {e}")

            return _build_diagnosis_response(session_id, request, result)

        except Exception as e:
            span.set_attribute("error", True)
            span.set_attribute("error.message", str(e))
            logger.error(f"Diagnosis failed: {e}")
            raise HTTPException(status_code=500, detail=f"Diagnosis failed: {str(e)}")


async def _persist_agent_results(
    request_id: str,
    patient_id: str,
    session_id: str,
    final_state: dict,
) -> None:
    """Persist agent-generated advice and followup to case-service DB."""
    import httpx
    from app.config import settings

    case_service_url = settings.CASE_SERVICE_URL
    headers = {
        "Content-Type": "application/json",
        "X-Internal-Token": settings.INTERNAL_TOKEN,
    }

    # 1. Persist advice (from explanation)
    explanation_summary = final_state.get("explanation_summary", "")
    clinical_significance = final_state.get("explanation_clinical_significance", "")
    risk_level = final_state.get("analysis_risk_level", "LOW")
    predicted_label = final_state.get("analysis_predicted_label", "")

    if explanation_summary:
        advice_content = explanation_summary
        if clinical_significance:
            advice_content += f"\n\n临床意义：{clinical_significance}"

        advice_payload = {
            "patientId": patient_id,
            "requestId": request_id,
            "type": "MEDICATION",
            "priority": "HIGH" if risk_level == "HIGH" else "MEDIUM" if risk_level == "MEDIUM" else "LOW",
            "content": advice_content,
        }
        try:
            async with httpx.AsyncClient(timeout=10) as client:
                resp = await client.post(
                    f"{case_service_url}/api/advice/internal",
                    json=advice_payload,
                    headers=headers,
                )
                if resp.status_code < 300:
                    logger.info(f"[Persist] Advice saved for request {request_id}")
                else:
                    logger.warning(f"[Persist] Advice save failed: {resp.status_code} {resp.text}")
        except Exception as e:
            logger.warning(f"[Persist] Advice save error: {e}")

    # 2. Persist followup
    followup_type = final_state.get("followup_type", "NONE")
    followup_instructions = final_state.get("followup_instructions", [])
    followup_scheduled = final_state.get("followup_scheduled_date")
    followup_alerts = final_state.get("followup_alert_conditions", [])

    if followup_type and followup_type != "NONE":
        title_map = {
            "RECHECK": "复查",
            "MONITORING": "持续监测",
            "CONSULTATION": "专科会诊",
            "LIFESTYLE": "生活方式调整",
            "EMERGENCY": "紧急处理",
        }
        title = title_map.get(followup_type, followup_type)
        description_parts = []
        if followup_instructions:
            description_parts.append("注意事项：" + "；".join(followup_instructions))
        if followup_alerts:
            description_parts.append("警示条件：" + "；".join(followup_alerts))

        followup_payload = {
            "patientId": patient_id,
            "requestId": request_id,
            "title": f"[AI] {title} - {predicted_label}",
            "description": "\n".join(description_parts) if description_parts else None,
            "scheduledAt": followup_scheduled or (datetime.now() + timedelta(days=30)).isoformat(),
        }
        try:
            async with httpx.AsyncClient(timeout=10) as client:
                resp = await client.post(
                    f"{case_service_url}/api/followups/internal",
                    json=followup_payload,
                    headers=headers,
                )
                if resp.status_code < 300:
                    logger.info(f"[Persist] Followup saved for request {request_id}")
                else:
                    logger.warning(f"[Persist] Followup save failed: {resp.status_code} {resp.text}")
        except Exception as e:
            logger.warning(f"[Persist] Followup save error: {e}")


@app.post("/v1/diagnosis/stream")
async def create_diagnosis_stream(request: DiagnosisRequest):
    await _debug_log('A', 'main.py:create_diagnosis_stream', 'Agent stream 端点收到请求', {"request_id": request.request_id, "patient_id": request.patient_id, "signal_len": len(request.signal) if request.signal else 0})
    # Idempotency check for streaming endpoint
    idempotency_key = f"idempotency:{request.request_id}"
    try:
        r = await get_shared_redis()
        existing = await r.get(idempotency_key)
        if existing:
            raise HTTPException(status_code=409, detail="Duplicate request: this request_id has already been processed")
        await r.setex(idempotency_key, 300, "1")
    except HTTPException:
        raise
    except Exception:
        pass

    session_id = str(uuid.uuid4())

    memory_context = {}
    try:
        memory_context = await memory_manager.get_context_for_session(request.patient_id)
    except Exception as e:
        logger.warning(f"Failed to load memory context: {e}")

    async def event_generator():
        final_state = {}
        try:
            async for event in workflow.run_stream(
                session_id=session_id,
                request_id=request.request_id,
                patient_id=request.patient_id,
                sampling_rate=request.sampling_rate,
                signal=request.signal,
                metadata=request.metadata,
                short_term_memory=memory_context.get("recent_diagnoses", []),
                long_term_memory_summary=memory_context.get("long_term_memory_summary"),
                existing_analysis=request.existing_analysis,
            ):
                for node_name, node_state in event.items():
                    if isinstance(node_state, dict):
                        final_state.update(node_state)
                    sse_data = {
                        "sessionId": session_id,
                        "requestId": request.request_id,
                        "step": node_name,
                        "status": node_state.get("status", "RUNNING") if isinstance(node_state, dict) else "RUNNING",
                        "timestamp": datetime.now().isoformat(),
                    }

                    if isinstance(node_state, dict):
                        error_msg = node_state.get("error")
                        if error_msg:
                            sse_data["error"] = error_msg
                        if node_name == "triage":
                            sse_data["data"] = {
                                "urgency": node_state.get("triage_urgency"),
                                "category": node_state.get("triage_category"),
                                "reasoning": node_state.get("triage_reasoning"),
                                "recommendedActions": node_state.get("triage_recommended_actions", []),
                            }
                        elif node_name == "analysis":
                            sse_data["data"] = {
                                "predictedClass": node_state.get("analysis_predicted_class"),
                                "predictedLabel": node_state.get("analysis_predicted_label"),
                                "confidence": node_state.get("analysis_confidence"),
                                "rejected": node_state.get("analysis_rejected", False),
                                "riskLevel": node_state.get("analysis_risk_level"),
                            }
                        elif node_name == "reflection":
                            sse_data["data"] = {
                                "passed": node_state.get("reflection_passed"),
                                "issues": node_state.get("reflection_issues", []),
                                "retryCount": node_state.get("reflection_retry_count", 0),
                            }
                        elif node_name == "debate":
                            debate_challenge = node_state.get("debate_challenge", {}) or {}
                            debate_defense = node_state.get("debate_defense", {}) or {}
                            sse_data["data"] = {
                                "debateOutcome": node_state.get("debate_outcome"),
                                "challengeStrength": debate_challenge.get("challenge_strength") if isinstance(debate_challenge, dict) else None,
                                "challengeReasoning": debate_challenge.get("challenge_reasoning") if isinstance(debate_challenge, dict) else None,
                                "defenseReasoning": debate_defense.get("defense_reasoning") if isinstance(debate_defense, dict) else None,
                            }
                        elif node_name == "explanation":
                            sse_data["data"] = {
                                "summary": node_state.get("explanation_summary"),
                                "knowledgeReferences": node_state.get("explanation_knowledge_references"),
                            }
                        elif node_name == "review":
                            sse_data["data"] = {
                                "approved": node_state.get("review_approved"),
                                "requiresHuman": node_state.get("review_requires_human"),
                            }
                        elif node_name == "followup":
                            sse_data["data"] = {
                                "followupType": node_state.get("followup_type"),
                                "scheduledDate": node_state.get("followup_scheduled_date"),
                                "instructions": node_state.get("followup_instructions", []),
                                "alertConditions": node_state.get("followup_alert_conditions", []),
                            }

                    yield f"data: {json.dumps(sse_data, ensure_ascii=False)}\n\n"

            completion_event = {
                "sessionId": session_id,
                "requestId": request.request_id,
                "step": "completed",
                "status": "COMPLETED",
                "timestamp": datetime.now().isoformat(),
            }
            yield f"data: {json.dumps(completion_event, ensure_ascii=False)}\n\n"

            # Store diagnosis memory after stream completes
            if final_state and final_state.get("status") == AgentStatus.COMPLETED:
                try:
                    diagnosis_data = {
                        "predicted_class": final_state.get("analysis_predicted_class"),
                        "predicted_label": final_state.get("analysis_predicted_label"),
                        "confidence": final_state.get("analysis_confidence"),
                        "risk_level": final_state.get("analysis_risk_level"),
                    }
                    summary = final_state.get("explanation_summary", "")
                    await memory_manager.store_diagnosis_result(
                        patient_id=request.patient_id,
                        session_id=session_id,
                        request_id=request.request_id,
                        diagnosis_data=diagnosis_data,
                        summary=summary,
                    )
                except Exception as e:
                    logger.warning(f"Failed to store stream diagnosis memory: {e}")

                # NOTE: Auto-persist removed - doctor reviews drafts on Dashboard and submits manually
                # try:
                #     await _persist_agent_results(
                #         request_id=request.request_id,
                #         patient_id=request.patient_id,
                #         session_id=session_id,
                #         final_state=final_state,
                #     )
                # except Exception as e:
                #     logger.warning(f"Failed to persist agent results to DB: {e}")

        except Exception as e:
            error_event = {
                "sessionId": session_id,
                "requestId": request.request_id,
                "step": "error",
                "status": "FAILED",
                "error": str(e),
                "timestamp": datetime.now().isoformat(),
            }
            yield f"data: {json.dumps(error_event, ensure_ascii=False)}\n\n"

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
        },
    )


@app.post("/v1/diagnosis/{session_id}/review")
async def submit_human_review(session_id: str, decision: ReviewDecision):
    try:
        result = await workflow.resume_after_human_review(
            session_id=session_id,
            approved=decision.approved,
            reviewer_comment=decision.reviewer_comment or "",
            override_risk_level=decision.override_risk_level,
        )
        return _build_diagnosis_response(session_id, None, result)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Review submission failed: {str(e)}")


# ============ Simplified Diagnosis (Patient-facing) ============

@app.post("/v1/diagnosis/simple", response_model=SimpleDiagnosisResponse)
async def create_simple_diagnosis(request: SimpleDiagnosisRequest):
    """
    简化诊断：先调用 AI 推理服务（与 Web 端相同），再用 DeepSeek 生成解释和建议
    保证深度学习模型推理结果与 Web 端一致
    """
    from app.llm.factory import create_llm, invoke_with_fallback
    from langchain_core.messages import HumanMessage, SystemMessage
    import httpx

    session_id = str(uuid.uuid4())

    # 加载患者历史记忆
    memory_context = {}
    try:
        memory_context = await memory_manager.get_context_for_session(request.patient_id)
    except Exception as e:
        logger.warning(f"Failed to load memory context: {e}")

    recent_diagnoses = memory_context.get("recent_diagnoses", [])
    long_term_summary = memory_context.get("long_term_memory_summary", "无既往病史记录")

    patient_info = request.patient_info or {}

    # Step 1: 调用 AI 推理服务（与 Web 端完全一致）
    signal = request.signal
    # 转置信号：[channels][samples] → [samples][channels]
    if signal and len(signal) > 0 and len(signal[0]) > 0:
        num_samples, num_channels = len(signal[0]), len(signal)
        signal_for_inference = [[signal[c][s] for c in range(num_channels)] for s in range(num_samples)]
    else:
        signal_for_inference = signal
    inference_result = None
    try:
        async with httpx.AsyncClient(
            timeout=30,
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        ) as client:
            inference_payload = {
                "requestId": session_id,
                "patientId": request.patient_id,
                "samplingRate": request.sampling_rate,
                "signal": signal_for_inference,
            }
            resp = await client.post(
                f"{settings.AI_INFERENCE_URL}/v1/inference/ecg",
                json=inference_payload,
            )
            if resp.status_code == 200:
                inference_result = resp.json()
                logger.info(f"[SimpleDiagnosis] Inference: {inference_result.get('predictedClass')} "
                           f"confidence={inference_result.get('confidence')}")
            else:
                logger.warning(f"[SimpleDiagnosis] Inference returned {resp.status_code}")
    except Exception as e:
        logger.warning(f"[SimpleDiagnosis] Inference call failed: {e}")

    # 构建基础诊断（优先用 ML 推理结果）
    if inference_result:
        base_diagnosis = inference_result.get("predictedLabel", "未知")
        base_confidence = inference_result.get("confidence", 0)
        base_risk = inference_result.get("riskLevel", "LOW")
        model_version = inference_result.get("modelVersion", "unknown")
    else:
        base_diagnosis = "未知"
        base_confidence = 0
        base_risk = "LOW"
        model_version = "N/A"

    system_prompt = f"""你是一位心内科医生，负责为患者解读心电图诊断结果并给出建议。

⚠️ 强制规则：以下诊断结果是患者的真实数据，必须严格遵循。

AI 模型分析结果：
- 诊断: {base_diagnosis}
- 置信度: {base_confidence}（这是一个0到1之间的精确数值）
- 风险等级: {base_risk}

⚠️ 置信度强制规则：
- 置信度必须使用 {base_confidence}，不得编造、四舍五入或修改
- 如果置信度是 0.977，在解释文本中必须写"置信度 97.7%"，不能写"75%"、"80%"或其他任何数字
- JSON 中的 "confidence" 字段必须填 {base_confidence}

输出 JSON：
{{{{
    "diagnosis": "诊断结论（中文）",
    "confidence": {base_confidence},
    "risk_level": "{base_risk}",
    "explanation": "通俗语言解释，必须包含正确的置信度百分比",
    "suggestions": ["具体建议1", "具体建议2"]
}}}}

强制要求：
1. 风险等级必须是 {base_risk}，不得更改
2. 诊断以 AI 模型结果为准
3. 置信度必须使用 {base_confidence}，不得编造
4. 返回 ONLY JSON"""

    patient_info_str = f"""
患者ID: {request.patient_id}
年龄: {patient_info.get('age', '未知')}
性别: {patient_info.get('gender', '未知')}
病史: {patient_info.get('medicalHistory', '无')}
    """.strip()

    history_summary = "无近期诊断记录"
    if recent_diagnoses:
        lines = []
        for d in recent_diagnoses[-5:]:
            lines.append(f"- {d.get('diagnosis', '未知')}")
        history_summary = "\n".join(lines)

    user_prompt = f"""【患者信息】
{patient_info_str}

【既往病史】
{long_term_summary}

【近期诊断】
{history_summary}

【AI 模型诊断结果】
诊断: {base_diagnosis}
置信度: {base_confidence:.1%}
风险等级: {base_risk}

请生成详细的诊断解释和个性化建议。"""

    try:
        llm = create_llm(temperature=0.1)
        messages = [
            SystemMessage(content=system_prompt),
            HumanMessage(content=user_prompt),
        ]
        response, used_fallback = await invoke_with_fallback(llm, messages)
        content = response.content if hasattr(response, 'content') else str(response)

        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()

        result = json.loads(json_str)

        # 强制用模型的置信度替换 LLM 幻觉的值
        explanation = result.get("explanation", "")
        if explanation and base_confidence > 0:
            import re
            correct_pct = f"{base_confidence * 100:.1f}%"
            explanation = re.sub(r'(置信度[为是]?\s*)\d+\.?\d*%', f'\g<1>' + correct_pct, explanation)
            explanation = re.sub(r'\d+\.?\d*%[^。\n]*置信度', correct_pct, explanation)
            explanation = re.sub(r'置信度[^\d]*\d+\.?\d*%', f'置信度{correct_pct}', explanation)
            result["explanation"] = explanation

        try:
            await memory_manager.add_diagnosis(request.patient_id, {
                "session_id": session_id,
                "diagnosis": result.get("diagnosis", base_diagnosis),
                "confidence": base_confidence,
                "risk_level": result.get("risk_level", base_risk),
                "suggestions": result.get("suggestions", []),
                "explanation": result.get("explanation", ""),
                "source": "patient_app",
                "timestamp": datetime.now().isoformat(),
            })
        except Exception as e:
            logger.warning(f"Failed to save to memory: {e}")

        # 保存到 case-service（供医生端查看）
        try:
            import httpx
            # 转置信号用于分析请求: [channels][samples] -> [samples][channels]
            sig = request.signal
            if sig and len(sig) > 0 and len(sig[0]) > 0:
                transposed = [[sig[c][s] for c in range(len(sig))] for s in range(len(sig[0]))]
            else:
                transposed = sig
            
            analyze_payload = {
                "requestId": session_id,
                "patientId": request.patient_id,
                "samplingRate": request.sampling_rate,
                "leadNames": ["ECG1", "ECG2"],
                "signal": transposed,
                "metadata": {
                    "diagnosis": result.get("diagnosis", base_diagnosis),
                    "confidence": str(base_confidence),
                    "riskLevel": result.get("risk_level", base_risk),
                    "explanation": result.get("explanation", ""),
                    "suggestions": json.dumps(result.get("suggestions", []), ensure_ascii=False),
                    "source": "patient_app",
                },
                "sourceType": "PATIENT_APP",
                "createdBy": request.patient_id,
            }
            async with httpx.AsyncClient(
                timeout=30,
                headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
            ) as client:
                resp = await client.post(
                    f"{settings.CASE_SERVICE_URL}/api/cases/analyze",
                    json=analyze_payload,
                )
                if resp.status_code < 300:
                    logger.info(f"Case saved successfully: {session_id}")
                else:
                    logger.warning(f"Case save returned {resp.status_code}")
        except Exception as e:
            logger.warning(f"Failed to persist to case-service: {e}")

        return SimpleDiagnosisResponse(
            session_id=session_id,
            diagnosis=result.get("diagnosis", base_diagnosis),
            confidence=base_confidence,
            risk_level=result.get("risk_level", base_risk),
            explanation=result.get("explanation", ""),
            suggestions=result.get("suggestions", []),
            details=result.get("details"),
        )

    except Exception as e:
        logger.error(f"[SimpleDiagnosis] LLM failed: {e}")
        if inference_result:
            return SimpleDiagnosisResponse(
                session_id=session_id,
                diagnosis=base_diagnosis,
                confidence=base_confidence,
                risk_level=base_risk,
                explanation=f"AI 模型诊断：{base_diagnosis}（置信度：{base_confidence:.1%}）",
                suggestions=["请咨询医生获取详细建议"],
                details=f"模型版本: {model_version}",
            )
        raise HTTPException(status_code=500, detail=f"诊断分析失败: {str(e)}")


@app.get("/v1/diagnosis/{session_id}")
async def get_diagnosis_session(session_id: str):
    state = await workflow.get_session_state(session_id)
    if state is None:
        raise HTTPException(status_code=404, detail="Session not found")
    return state


# ============ AI Doctor Chat ============

@app.post("/v1/chat", response_model=ChatResponse)
async def ai_chat(request: ChatRequest):
    """
    AI 医生对话：患者可对诊断结果进行追问
    支持工具调用（查询患者数据 + 联网搜索）
    """
    from app.agents.consult_agent import consult

    try:
        history_dicts = []
        if request.history:
            for msg in request.history:
                history_dicts.append({"role": msg.role, "content": msg.content})

        result = await consult(
            patient_id=request.patient_id,
            message=request.message,
            history=history_dicts,
            diagnosis_context=request.diagnosis_context,
        )

        return ChatResponse(
            reply=result.get("reply", "抱歉，AI 医生暂时无法回答。"),
            suggestions=result.get("suggestions", []),
        )

    except Exception as e:
        logger.error(f"AI chat failed: {e}")
        try:
            from app.llm.factory import create_llm, invoke_with_fallback
            from langchain_core.messages import HumanMessage, SystemMessage
            llm = create_llm(temperature=0.3, max_tokens=2048)
            msg = [SystemMessage(content="你是一位专业的 AI 医生助手。"), HumanMessage(content=request.message)]
            resp, _ = await invoke_with_fallback(llm, msg)
            reply = resp.content if hasattr(resp, 'content') else str(resp)
            return ChatResponse(reply=reply, suggestions=[])
        except Exception:
            raise HTTPException(status_code=500, detail=f"AI 医生暂时无法回答: {str(e)}")


@app.get("/v1/memory/{patient_id}")
async def get_patient_memory(patient_id: str, limit: int = 20):
    try:
        history = await memory_manager.long_term.get_patient_history(patient_id, limit=limit)
        return {"patientId": patient_id, "history": history}
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Failed to retrieve memory: {str(e)}")


@app.get("/v1/memory/{patient_id}/similar")
async def find_similar_cases(patient_id: str, query: str, k: int = 5):
    try:
        cases = await memory_manager.find_similar_cases(query, patient_id=patient_id, k=k)
        return {"patientId": patient_id, "similarCases": cases}
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Similar case search failed: {str(e)}")


@app.post("/v1/knowledge/reload")
async def reload_knowledge_base():
    try:
        await initialize_knowledge_base()
        return {"status": "ok", "message": "Knowledge base reloaded"}
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Knowledge base reload failed: {str(e)}")


# ─── Evaluation / Monitoring Endpoints ────────────────────────────────────

@app.get("/v1/evaluation/dashboard")
async def get_evaluation_dashboard():
    """Agent monitoring dashboard statistics."""
    from app.evaluation.tracker import evaluation_tracker
    return await evaluation_tracker.get_dashboard_stats()


@app.get("/v1/evaluation/recent")
async def get_recent_diagnoses(limit: int = 20):
    """Recent diagnosis records for monitoring."""
    from app.evaluation.tracker import evaluation_tracker
    diagnoses = await evaluation_tracker.get_recent_diagnoses(limit)
    return {"diagnoses": diagnoses}


@app.get("/v1/evaluation/latency")
async def get_latency_trend(hours: int = 24):
    """Latency trend data for monitoring."""
    from app.evaluation.tracker import evaluation_tracker
    return await evaluation_tracker.get_latency_trend(hours)


def _build_diagnosis_response(
    session_id: str,
    request: Optional[DiagnosisRequest],
    state: Dict[str, Any],
) -> DiagnosisResponse:
    from app.schemas import (
        AnalysisResult,
        DebateResult,
        ExplanationResult,
        FollowupPlan,
        ReflectionResult,
        ReviewDecision,
        TriageResult,
    )

    triage = None
    if state.get("triage_urgency"):
        triage = TriageResult(
            urgency=state["triage_urgency"],
            category=state.get("triage_category", ""),
            reasoning=state.get("triage_reasoning", ""),
            recommendedActions=state.get("triage_recommended_actions", []),
        )

    analysis = None
    if state.get("analysis_predicted_class"):
        analysis = AnalysisResult(
            predicted_class=state["analysis_predicted_class"],
            predicted_label=state.get("analysis_predicted_label", ""),
            confidence=state.get("analysis_confidence", 0),
            rejected=state.get("analysis_rejected", False),
            risk_level=state.get("analysis_risk_level", "LOW"),
            latency_ms=state.get("analysis_latency_ms", 0),
            model_version=state.get("analysis_model_version", ""),
        )

    debate = None
    if state.get("debate_outcome"):
        challenge = state.get("debate_challenge", {}) or {}
        debate = DebateResult(
            debate_outcome=state["debate_outcome"],
            challenge_strength=challenge.get("challenge_strength") if isinstance(challenge, dict) else None,
            challenge_reasoning=challenge.get("challenge_reasoning") if isinstance(challenge, dict) else None,
            defense_reasoning=state.get("debate_defense", {}).get("defense_reasoning") if isinstance(state.get("debate_defense"), dict) else None,
        )

    reflection = None
    if state.get("reflection_passed") is not None:
        reflection = ReflectionResult(
            passed=state["reflection_passed"],
            issues=state.get("reflection_issues", []),
            retry_count=state.get("reflection_retry_count", 0),
            feedback=state.get("reflection_feedback"),
        )

    explanation = None
    if state.get("explanation_summary"):
        explanation = ExplanationResult(
            summary=state["explanation_summary"],
            detailedFindings=state.get("explanation_detailed_findings", ""),
            knowledgeReferences=state.get("explanation_knowledge_references", []),
            clinicalSignificance=state.get("explanation_clinical_significance", ""),
            recommendations=state.get("explanation_recommendations", []),
        )

    review = None
    if state.get("review_approved") is not None:
        review = ReviewDecision(
            approved=state["review_approved"],
            requiresHuman=state.get("review_requires_human", False),
            reviewerComment=state.get("review_reviewer_comment"),
            overrideRiskLevel=state.get("review_override_risk_level"),
        )

    followup = None
    if state.get("followup_type"):
        followup = FollowupPlan(
            followupType=state["followup_type"],
            scheduledDate=state.get("followup_scheduled_date"),
            instructions=state.get("followup_instructions", []),
            alertConditions=state.get("followup_alert_conditions", []),
        )

    return DiagnosisResponse(
        sessionId=session_id,
        requestId=state.get("request_id") or (request.request_id if request else ""),
        patientId=state.get("patient_id") or (request.patient_id if request else ""),
        status=state.get("status", AgentStatus.PENDING),
        currentStep=state.get("current_step", AgentStep.TRIAGE),
        triageResult=triage,
        analysisResult=analysis,
        debateResult=debate,
        reflectionResult=reflection,
        explanationResult=explanation,
        reviewDecision=review,
        followupPlan=followup,
        stepHistory=state.get("step_history", []),
        sagaStatus=state.get("saga_status"),
    )



@app.exception_handler(RateLimitExceededError)
async def rate_limit_exception_handler(request: Request, exc: RateLimitExceededError):
    return JSONResponse(
        status_code=429,
        content={"detail": str(exc)},
    )


@app.post("/v1/diagnosis/async")
async def create_diagnosis_async(request: DiagnosisRequest):
    try:
        task_id = await publish_task(
            task_type="diagnosis",
            payload=request.model_dump() if hasattr(request, "model_dump") else request.dict(),
        )
        return {
            "taskId": task_id,
            "status": "QUEUED",
            "message": "Diagnosis task has been queued for processing",
        }
    except Exception as e:
        logger.error(f"Failed to queue diagnosis task: {e}")
        raise HTTPException(status_code=503, detail="Task queue unavailable")


@app.websocket("/ws/agent/{user_id}")
async def websocket_agent_endpoint(websocket: WebSocket, user_id: str):
    await ws_manager.connect(websocket, user_id)
    try:
        while True:
            data = await websocket.receive_text()
            try:
                msg = json.loads(data)
                action = msg.get("action")

                if action == "subscribe_session":
                    session_id = msg.get("sessionId")
                    if session_id:
                        await ws_manager.subscribe_session(websocket, session_id)
                        await websocket.send_text(json.dumps({
                            "type": "subscribed",
                            "sessionId": session_id,
                        }))

                elif action == "unsubscribe_session":
                    session_id = msg.get("sessionId")
                    if session_id:
                        await ws_manager.unsubscribe_session(websocket, session_id)

            except json.JSONDecodeError:
                await websocket.send_text(json.dumps({
                    "type": "error",
                    "message": "Invalid JSON",
                }))

    except WebSocketDisconnect:
        await ws_manager.disconnect(websocket, user_id)


@app.get("/v1/self-tests")
async def get_self_tests():
    """获取患者自测数据"""
    import httpx
    try:
        async with httpx.AsyncClient(
            timeout=10,
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        ) as client:
            resp = await client.get(f"{settings.CASE_SERVICE_URL}/api/cases/history?limit=200")
            if resp.status_code == 200:
                data = resp.json()
                records = data if isinstance(data, list) else data.get("data", data.get("records", []))
                self_tests = [r for r in (records if isinstance(records, list) else []) 
                             if isinstance(r, dict) and r.get("sourceType") == "patient_app"]
                return {"data": self_tests, "total": len(self_tests)}
            return {"data": [], "total": 0, "error": f"HTTP {resp.status_code}"}
    except Exception as e:
        logger.warning(f"Self-tests query failed: {e}")
        return {"data": [], "total": 0, "error": str(e)}


@app.get("/v1/stats")
async def get_system_stats():
    return {
        "websocket": {
            "totalConnections": ws_manager.total_connections,
            "activeSessions": ws_manager.total_sessions,
        },
        "services": {
            "llm": _llm_connected,
            "rag": _rag_ready,
            "memory": _memory_ready,
        },
    }


@app.get("/v1/traces/{trace_id}")
async def get_trace(trace_id: str):
    return tracer.get_trace_summary(trace_id)


@app.get("/v1/traces/{trace_id}/spans")
async def get_trace_spans(trace_id: str):
    return {"traceId": trace_id, "spans": tracer.get_trace(trace_id)}


@app.get("/v1/evaluation/dashboard")
async def get_evaluation_dashboard():
    from app.evaluation.tracker import evaluation_tracker
    return await evaluation_tracker.get_dashboard_stats()


@app.get("/v1/evaluation/recent")
async def get_recent_diagnoses(limit: int = 20):
    from app.evaluation.tracker import evaluation_tracker
    return {"diagnoses": await evaluation_tracker.get_recent_diagnoses(limit)}


@app.get("/v1/evaluation/latency")
async def get_latency_trend(hours: int = 24):
    from app.evaluation.tracker import evaluation_tracker
    return {"trend": await evaluation_tracker.get_latency_trend(hours)}
