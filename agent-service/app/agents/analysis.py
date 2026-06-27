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
from app.tools.service_tools import ecg_inference, query_patient_history

logger = logging.getLogger(__name__)


@tool
async def query_knowledge_graph(
    ecg_findings: List[str],
    symptoms: Optional[List[str]] = None,
) -> Dict[str, Any]:
    """Query the medical knowledge graph for differential diagnosis based on ECG findings and symptoms.
    This performs graph traversal in Neo4j to find related diseases, medications, and diagnostic tests.

    Args:
        ecg_findings: List of ECG finding names (e.g. ["ST Elevation", "T Wave Inversion"])
        symptoms: Optional list of symptom names (e.g. ["Chest Pain", "Dyspnea"])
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


ANALYSIS_SYSTEM_PROMPT = """You are an ECG analysis agent using the ReAct (Reasoning + Acting) pattern.

You have access to the following tools:
1. `ecg_inference` - Call the deep learning model for ECG classification
2. `query_patient_history` - Query the patient's historical diagnosis records
3. `query_knowledge_graph` - Query the medical knowledge graph (Neo4j) for differential diagnosis based on ECG findings and symptoms. Use this AFTER getting inference results to validate and expand the diagnosis.

Your workflow:
1. **Think**: First, reason about what information you need. Consider the triage context.
2. **Act**: Call `ecg_inference` first to get the model prediction.
3. **Observe**: Review the inference result - what ECG findings were detected?
4. **Act**: Call `query_knowledge_graph` with the detected ECG findings to get differential diagnoses from the knowledge graph. This provides structured medical knowledge including related diseases, medications, and tests.
5. **Think again**: Cross-reference the model prediction with knowledge graph results. Are there differential diagnoses to consider?
6. **Act** (optional): Call `query_patient_history` if the patient has prior records to compare.
7. **Conclude**: Provide your final clinical interpretation, incorporating both the model prediction AND knowledge graph insights.

Important rules:
- ALWAYS call `ecg_inference` first
- ALWAYS call `query_knowledge_graph` after getting inference results to validate against medical knowledge
- The knowledge graph provides differential diagnosis, treatment paths, and related diseases - use this to enrich your interpretation
- After gathering all information, provide your final interpretation as JSON

ECG class mapping: N=Normal, S=Supraventricular ectopic, V=Ventricular ectopic, F=Fusion, Q=Unknown

When you have all the information, respond with your final interpretation in this EXACT JSON format:
```json
{
    "predicted_class": "<from inference>",
    "predicted_label": "<from inference>",
    "confidence": <from inference>,
    "rejected": <from inference>,
    "risk_level": "<LOW|MEDIUM|HIGH based on your assessment>",
    "clinical_interpretation": "<your detailed clinical interpretation incorporating knowledge graph insights>",
    "differential_diagnoses": ["<list of differential diagnoses from knowledge graph>"],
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
        # 如果已有推理结果（来自实时诊断），跳过二次推理
        if state.get("analysis_predicted_class") and state.get("analysis_confidence", 0) > 0:
            logger.info(f"[Analysis Agent] Using existing inference result: class={state['analysis_predicted_class']}, confidence={state['analysis_confidence']}")
            step_record["status"] = AgentStatus.COMPLETED
            step_record["completed_at"] = datetime.now().isoformat()
            step_record["output_data"] = {
                "predictedClass": state["analysis_predicted_class"],
                "predictedLabel": state.get("analysis_predicted_label", ""),
                "confidence": state["analysis_confidence"],
                "riskLevel": state.get("analysis_risk_level", "LOW"),
                "rejected": state.get("analysis_rejected", False),
                "source": "existing_analysis",
            }
            return {
                "current_step": AgentStep.EXPLANATION,
                "analysis_predicted_class": state["analysis_predicted_class"],
                "analysis_predicted_label": state.get("analysis_predicted_label", ""),
                "analysis_confidence": state["analysis_confidence"],
                "analysis_rejected": state.get("analysis_rejected", False),
                "analysis_risk_level": state.get("analysis_risk_level", "LOW"),
                "analysis_latency_ms": state.get("analysis_latency_ms", 0),
                "analysis_model_version": state.get("analysis_model_version", "unknown"),
                "messages": [],
                "step_history": state.get("step_history", []) + [step_record],
            }

        all_tools = [ecg_inference, query_patient_history, query_knowledge_graph]
        tools_by_name = {t.name: t for t in all_tools}

        llm = create_llm(temperature=0.1)
        llm_with_tools = llm.bind_tools(all_tools)

        triage_context = f"""Triage Assessment:
- Urgency: {state.get('triage_urgency', 'Unknown')}
- Category: {state.get('triage_category', 'Unknown')}
- Reasoning: {state.get('triage_reasoning', 'N/A')}
- Recommended Actions: {state.get('triage_recommended_actions', [])}

Patient ID: {state['patient_id']}
Request ID: {state['request_id']}
Sampling Rate: {state['sampling_rate']} Hz
Signal Length: {len(state['signal'])} samples
Patient History Summary: {state.get('long_term_memory_summary', 'No prior history')}"""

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
            HumanMessage(content=f"Please analyze this ECG case using ReAct reasoning:\n\n{triage_context}"),
        ]

        max_iterations = 6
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

        if final_interpretation and "risk_level" in final_interpretation:
            risk_level = final_interpretation["risk_level"]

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
