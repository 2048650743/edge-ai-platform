import json
import logging
from datetime import datetime
from typing import Any, Dict, List, Optional
import asyncio

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage
from langchain_core.tools import tool

from app.agents.state import DiagnosisState
from app.config import settings
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus
from app.tools.service_tools import ecg_inference, query_patient_history, query_patient_info

logger = logging.getLogger(__name__)


@tool
async def query_knowledge_graph(
    ecg_findings: List[str],
    symptoms: Optional[List[str]] = None,
) -> Dict[str, Any]:
    """查询医学知识图谱，基于心电图发现和症状进行鉴别诊断。

    在Neo4j中执行图遍历，查找相关疾病、用药方案和诊断检查。

    Args:
        ecg_findings: 心电图发现名称列表（如["ST段抬高", "T波倒置"]）
        symptoms: 可选的症状名称列表（如["胸痛", "呼吸困难"]）
    """
    if not settings.GRAPH_RAG_ENABLED:
        return {"error": "Knowledge graph is not enabled"}

    try:
        from app.graph.hybrid_retriever import graph_rag_retriever

        result = await graph_rag_retriever.hybrid_retrieve(
            query=" ".join(ecg_findings),
            ecg_findings=ecg_findings,
            symptoms=symptoms or [],
        )

        return {
            "differential_diagnoses": result["graph_results"].get("differential_diagnoses", []),
            "treatment_paths": result["graph_results"].get("treatment_paths", {}),
            "context": result["context"][:3000],
        }
    except Exception as e:
        logger.error(f"Knowledge graph query failed: {e}")
        return {"error": str(e)}


ANALYSIS_SYSTEM_PROMPT = """你是一名心电图分析智能体，采用ReAct（推理+行动）模式进行诊断。

你可以使用以下工具：
1. `ecg_inference` - 调用深度学习模型对心电图进行分类
2. `query_patient_history` - 查询患者的历史诊断记录
3. `query_knowledge_graph` - 查询医学知识图谱（Neo4j），基于心电图发现和症状进行鉴别诊断
4. `query_patient_info` - 查询患者的基本信息（年龄、性别、病史等）

你的工作流程：
1. **思考**：首先分析分诊信息，判断需要哪些数据支持诊断。
2. **行动**：调用`query_patient_info`获取患者的个人信息（年龄、性别、病史等），这些信息对诊断很重要。
3. **行动**：如果尚未有推理结果，调用`ecg_inference`获取模型预测；如果已有推理结果，直接使用。
4. **观察**：查看推理结果——检测到了哪些心电图异常？
5. **行动**：调用`query_knowledge_graph`，传入检测到的心电图发现，获取鉴别诊断。知识图谱提供相关疾病、用药方案和检查建议等结构化医学知识。
6. **再次思考**：将模型预测与知识图谱结果交叉验证，是否有需要考虑的鉴别诊断？
7. **行动**：调用`query_patient_history`获取患者的历史诊断记录，结合历史数据进行综合评估。
8. **结论**：综合深度学习模型预测结果、知识图谱医学知识、患者历史数据和个人信息，给出最终的临床解读。

重要规则：
- 必须调用`query_patient_info`获取患者的个人信息（年龄、性别、病史等），这些信息对诊断很重要
- 如果没有推理结果，必须先调用`ecg_inference`
- 必须调用`query_knowledge_graph`验证诊断，知识图谱提供鉴别诊断、用药路径和相关疾病
- 必须调用`query_patient_history`获取患者历史记录，结合历史数据进行综合评估
- 最终诊断必须综合考虑：模型预测 + 知识图谱 + 患者历史 + 个人信息

心电图分类映射：N=正常，S=室上性早搏，V=室性早搏，F=融合搏动，Q=未知

收集所有信息后，以JSON格式返回最终诊断：
```json
{
    "predicted_class": "<来自推理结果>",
    "predicted_label": "<来自推理结果>",
    "confidence": <来自推理结果>,
    "rejected": <来自推理结果>,
    "risk_level": "<基于综合评估的LOW/MEDIUM/HIGH>",
    "clinical_interpretation": "<综合模型预测、知识图谱、患者历史和个人信息的详细临床解读>",
    "differential_diagnoses": ["<来自知识图谱的鉴别诊断列表>"],
    "patient_history_summary": "<来自患者历史记录的关键信息>",
    "patient_info": "<来自患者个人信息的关键信息（年龄、性别、病史等）>",
    "knowledge_graph_used": true
}
```"""


async def analysis_node(state: DiagnosisState) -> dict:
    logger.info(f"[Analysis Agent] Processing request {state['request_id']} (ReAct + Function Calling + GraphRAG)")

    step_record = {
        "step": AgentStep.ANALYSIS,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        # 判断是否已有推理结果（来自实时诊断）
        has_existing_inference = state.get("analysis_predicted_class") and state.get("analysis_confidence", 0) > 0
        if has_existing_inference:
            logger.info(f"[Analysis Agent] Using existing inference result: class={state['analysis_predicted_class']}, confidence={state['analysis_confidence']}. Will still query patient history and knowledge graph.")

        # 如果已有推理结果，只跳过 ecg_inference，但仍需调用 query_patient_info、query_patient_history 和 query_knowledge_graph
        if has_existing_inference:
            tools_for_llm = [query_patient_info, query_patient_history, query_knowledge_graph]
        else:
            tools_for_llm = [ecg_inference, query_patient_info, query_patient_history, query_knowledge_graph]
        tools_by_name = {t.name: t for t in tools_for_llm}

        llm = create_llm(temperature=0.1)
        llm_with_tools = llm.bind_tools(tools_for_llm)

        triage_context = f"""分诊评估结果：
- 紧急程度：{state.get('triage_urgency', '未知')}
- 分诊类别：{state.get('triage_category', '未知')}
- 分诊推理：{state.get('triage_reasoning', '无')}
- 建议措施：{state.get('triage_recommended_actions', [])}

患者ID：{state['patient_id']}
请求ID：{state['request_id']}
采样率：{state['sampling_rate']} Hz
信号长度：{len(state['signal'])} 个采样点
患者历史摘要：{state.get('long_term_memory_summary', '无既往病史记录')}"""

        if has_existing_inference:
            triage_context += f"""
已有推理结果（来自TSTModel深度学习模型，无需再次调用ecg_inference）：
- 预测类别：{state['analysis_predicted_class']}
- 预测标签：{state.get('analysis_predicted_label', '')}
- 置信度：{state['analysis_confidence']}
- 风险等级：{state.get('analysis_risk_level', 'LOW')}
- 是否拒绝：{state.get('analysis_rejected', False)}

你已经有了深度学习模型的推理结果，请勿再次调用ecg_inference。
你必须调用query_patient_info获取患者的个人信息（年龄、性别、病史等），这些信息对诊断很重要。
你必须调用query_knowledge_graph验证诊断，获取鉴别诊断和医学知识。
你必须调用query_patient_history获取患者的历史诊断记录，结合历史数据进行综合评估。
请综合模型预测、知识图谱、患者历史和个人信息四方面信息，给出全面的临床解读。"""

        # Self-Reflection feedback: if retrying, include corrective feedback
        reflection_feedback = state.get("reflection_feedback", "")
        reflection_issues = state.get("reflection_issues", [])
        reflection_retry_count = state.get("reflection_retry_count", 0)

        if reflection_feedback:
            triage_context += f"""

⚠️ SELF-REFLECTION RETRY (attempt {reflection_retry_count}/2):
Previous analysis had issues: {reflection_issues}
Corrective feedback: {reflection_feedback}
Please address these issues in your new analysis."""

        messages = [
            SystemMessage(content=ANALYSIS_SYSTEM_PROMPT),
            HumanMessage(content=f"请使用ReAct推理分析该心电图病例：\n\n{triage_context}"),
        ]

        max_iterations = 8
        tool_calls_log = []
        inference_result = None
        graph_result = None
        final_interpretation = None
        iteration = 0

        for iteration in range(max_iterations):
            logger.info(f"[Analysis Agent] ReAct iteration {iteration + 1}/{max_iterations}")

            try:
                response = await asyncio.wait_for(llm_with_tools.ainvoke(messages), timeout=120)
            except asyncio.TimeoutError:
                logger.warning(f"[Analysis Agent] LLM call timed out at iteration {iteration + 1}")
                break

            if isinstance(response, AIMessage) and response.tool_calls:
                messages.append(response)

                for tool_call in response.tool_calls:
                    tool_name = tool_call["name"]
                    tool_args = tool_call["args"]
                    tool_call_id = tool_call["id"]

                    logger.info(f"[Analysis Agent] Function Calling: {tool_name}({json.dumps(tool_args, default=str)[:200]})")
                    tool_calls_log.append({
                        "iteration": iteration + 1,
                        "tool": tool_name,
                        "args_summary": {k: str(v)[:100] for k, v in tool_args.items()},
                    })

                    try:
                        if tool_name == "ecg_inference":
                            tool_args["request_id"] = state["request_id"]
                            tool_args["patient_id"] = state["patient_id"]
                            tool_args["sampling_rate"] = state["sampling_rate"]
                            tool_args["signal"] = state["signal"]

                        tool_result = await tools_by_name[tool_name].ainvoke(tool_args)

                        if tool_name == "ecg_inference" and isinstance(tool_result, dict):
                            inference_result = tool_result

                        if tool_name == "query_knowledge_graph" and isinstance(tool_result, dict):
                            graph_result = tool_result

                        messages.append(ToolMessage(
                            content=json.dumps(tool_result, default=str, ensure_ascii=False),
                            tool_call_id=tool_call_id,
                        ))

                    except Exception as e:
                        logger.error(f"[Analysis Agent] Tool {tool_name} failed: {e}")
                        messages.append(ToolMessage(
                            content=json.dumps({"error": str(e)}),
                            tool_call_id=tool_call_id,
                        ))
            else:
                content = response.content if isinstance(response, AIMessage) else str(response)
                messages.append(response)

                try:
                    json_match = content
                    if "```json" in content:
                        json_match = content.split("```json")[1].split("```")[0].strip()
                    elif "```" in content:
                        json_match = content.split("```")[1].split("```")[0].strip()
                    final_interpretation = json.loads(json_match)
                except (json.JSONDecodeError, IndexError):
                    final_interpretation = {"clinical_interpretation": content}

                break

        if inference_result is None:
            if has_existing_inference:
                # 使用已有的推理结果
                inference_result = {
                    "predictedClass": state["analysis_predicted_class"],
                    "predictedLabel": state.get("analysis_predicted_label", ""),
                    "confidence": state["analysis_confidence"],
                    "rejected": state.get("analysis_rejected", False),
                    "riskLevel": state.get("analysis_risk_level", "LOW"),
                    "latencyMs": state.get("analysis_latency_ms", 0),
                    "modelVersion": state.get("analysis_model_version", "unknown"),
                }
                logger.info(f"[Analysis Agent] Using existing inference result for final output")
            else:
                logger.warning("[Analysis Agent] No inference result obtained, falling back to direct call")
                inference_result = await ecg_inference.ainvoke({
                    "request_id": state["request_id"],
                    "patient_id": state["patient_id"],
                    "sampling_rate": state["sampling_rate"],
                    "signal": state["signal"],
                })

        predicted_class = inference_result.get("predictedClass", "Unknown")
        confidence = inference_result.get("confidence", 0)
        risk_level = inference_result.get("riskLevel", "LOW")

        # 置信度和风险等级以深度学习模型为准，不被 LLM 覆盖
        if confidence < 0.5:
            risk_level = "HIGH"
        elif confidence < 0.75:
            if risk_level == "LOW":
                risk_level = "MEDIUM"

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = {
            "inference_result": inference_result,
            "graph_result": graph_result,
            "tool_calls": tool_calls_log,
            "react_iterations": iteration + 1,
        }

        logger.info(
            f"[Analysis Agent] ReAct completed: class={predicted_class}, "
            f"confidence={confidence}, risk={risk_level}, "
            f"tool_calls={len(tool_calls_log)}, iterations={iteration + 1}, "
            f"graph_used={graph_result is not None}"
        )

        return {
            "current_step": AgentStep.EXPLANATION,
            "analysis_predicted_class": predicted_class,
            "analysis_predicted_label": inference_result.get("predictedLabel", ""),
            "analysis_confidence": confidence,
            "analysis_rejected": inference_result.get("rejected", False),
            "analysis_risk_level": risk_level,
            "analysis_latency_ms": inference_result.get("latencyMs", 0),
            "analysis_model_version": inference_result.get("modelVersion", "unknown"),
            "messages": messages,
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Analysis Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "status": AgentStatus.FAILED,
            "error": f"Analysis failed: {str(e)}",
            "step_history": state.get("step_history", []) + [step_record],
        }
