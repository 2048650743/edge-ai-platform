import logging
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, TriageResult

logger = logging.getLogger(__name__)

TRIAGE_SYSTEM_PROMPT = """你是一名心电图分诊智能体，负责评估心电图分析请求的紧急程度和分诊类别。

根据患者信息和信号元数据，你需要确定：
1. **紧急程度**：LOW（低）、MEDIUM（中）或 HIGH（高）
2. **分诊类别**：可能的心脏状况类型（如心律失常筛查、常规检查、紧急监测）
3. **分诊推理**：你的临床推理依据
4. **建议措施**：下一步应该做什么

分诊规则：
- 如果患者有室性心律失常病史，紧急程度应为HIGH
- 如果信号元数据表明是紧急监测，紧急程度应为HIGH
- 如果是常规筛查且无既往病史，紧急程度可以是LOW
- 如果提到任何症状（胸痛、心悸、头晕），紧急程度至少为MEDIUM

请以JSON格式返回结果：
{
    "urgency": "LOW|MEDIUM|HIGH",
    "category": "分诊类别描述",
    "reasoning": "分诊推理依据",
    "recommended_actions": ["建议措施1", "建议措施2"]
}"""


async def triage_node(state: DiagnosisState) -> dict:
    logger.info(f"[Triage Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.TRIAGE,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.1)

        patient_context = f"""患者ID：{state['patient_id']}
请求ID：{state['request_id']}
采样率：{state['sampling_rate']} Hz
信号长度：{len(state['signal'])} 个采样点
元数据：{state.get('metadata', {})}
短期记忆：{state.get('short_term_memory', [])}
长期记忆摘要：{state.get('long_term_memory_summary', '无既往病史记录')}"""

        messages = [
            SystemMessage(content=TRIAGE_SYSTEM_PROMPT),
            HumanMessage(content=f"请对该心电图分析请求进行分诊评估：\n\n{patient_context}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)

        # Parse JSON from LLM response
        import json as json_lib
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)

        # Validate result
        urgency = result_dict.get("urgency", "LOW").upper()
        if urgency not in ("LOW", "MEDIUM", "HIGH"):
            urgency = "LOW"

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

        logger.info(f"[Triage Agent] Triage result: urgency={urgency}, category={result_dict.get('category', '')}")

        return {
            "current_step": AgentStep.ANALYSIS,
            "triage_urgency": urgency,
            "triage_category": result_dict.get("category", "Routine Checkup"),
            "triage_reasoning": result_dict.get("reasoning", ""),
            "triage_recommended_actions": result_dict.get("recommended_actions", []),
            "messages": [HumanMessage(content=str(result_dict))],
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Triage Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "status": AgentStatus.FAILED,
            "error": f"Triage failed: {str(e)}",
            "step_history": state.get("step_history", []) + [step_record],
        }
