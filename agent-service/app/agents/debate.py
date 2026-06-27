import json
import logging
from datetime import datetime
from typing import Any, Dict

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus

logger = logging.getLogger(__name__)

DEVILS_ADVOCATE_PROMPT = """你是一名心电图诊断多智能体辩论系统中的魔鬼辩护人智能体。

你的角色是**挑战**主要诊断，找出潜在弱点、替代解释和被忽视的证据。这个对抗过程可以增强诊断的可靠性。

你将获得：
1. 分析智能体的主要诊断
2. 支持该诊断的证据（推理结果、知识图谱发现）

你的任务：
1. **挑战诊断**：找出推理中的潜在弱点
2. **提出替代方案**：提出可以解释相同发现的鉴别诊断
3. **指出缺失证据**：说明需要哪些额外检查或信息
4. **评估置信度**：评估所述置信度水平是否合理

请以JSON格式输出你的挑战：
{
    "challenge_strength": "WEAK|MODERATE|STRONG",
    "primary_diagnosis_weaknesses": ["弱点列表"],
    "alternative_diagnoses": [
        {"disease": "疾病名称", "likelihood": "LOW|MEDIUM|HIGH", "reasoning": "为什么这可能是正确诊断"}
    ],
    "missing_evidence": ["需要哪些额外检查/信息"],
    "confidence_assessment": "OVERCONFIDENT|APPROPRIATE|UNDERCONFIDENT",
    "recommendation": "ACCEPT|MODIFY|REJECT"
}"""

DEFENSE_PROMPT = """你是一名心电图诊断多智能体辩论系统中的辩护智能体。

魔鬼辩护人挑战了你的诊断。你必须：
1. **辩护**：用证据回应每个挑战
2. **承认**：接受有效的批评
3. **完善**：如果挑战揭示了真实问题，修改你的诊断
4. **结论**：陈述你的最终立场

请以JSON格式输出你的辩护：
{
    "defended_points": [{"challenge": "挑战内容", "defense": "你的反驳", "conceded": true/false}],
    "diagnosis_modified": true/false,
    "modified_risk_level": "原始或更新的风险等级",
    "modified_confidence": 原始或更新的置信度（0-1）,
    "final_interpretation": "你完善的临床解释",
    "debate_outcome": "UPHELD|MODIFIED|OVERTURNED"
}"""


async def debate_node(state: DiagnosisState) -> dict:
    logger.info(f"[Debate Agent] Starting multi-agent debate for {state['request_id']}")

    step_record = {
        "step": AgentStep.DEBATE,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.3)

        primary_diagnosis = {
            "predicted_class": state.get("analysis_predicted_class", "Unknown"),
            "predicted_label": state.get("analysis_predicted_label", ""),
            "confidence": state.get("analysis_confidence", 0),
            "risk_level": state.get("analysis_risk_level", "LOW"),
        }

        messages = state.get("messages", [])
        evidence = ""
        for msg in messages[-6:]:
            if hasattr(msg, "content") and isinstance(msg.content, str):
                evidence += msg.content[:500] + "\n---\n"

        devil_msg = HumanMessage(content=f"""主要诊断：{json.dumps(primary_diagnosis, ensure_ascii=False)}

支持证据：
{evidence[:3000]}

请挑战该诊断。""")

        devil_response = await llm.ainvoke([
            SystemMessage(content=DEVILS_ADVOCATE_PROMPT),
            devil_msg,
        ])

        challenge_text = devil_response.content
        try:
            if "```json" in challenge_text:
                challenge_json = json.loads(challenge_text.split("```json")[1].split("```")[0].strip())
            elif "```" in challenge_text:
                challenge_json = json.loads(challenge_text.split("```")[1].split("```")[0].strip())
            else:
                challenge_json = json.loads(challenge_text)
        except (json.JSONDecodeError, IndexError):
            challenge_json = {
                "challenge_strength": "MODERATE",
                "primary_diagnosis_weaknesses": ["无法解析挑战内容"],
                "alternative_diagnoses": [],
                "missing_evidence": [],
                "confidence_assessment": "APPROPRIATE",
                "recommendation": "ACCEPT",
            }

        logger.info(f"[Debate Agent] Challenge strength: {challenge_json.get('challenge_strength', 'UNKNOWN')}")

        defense_msg = HumanMessage(content=f"""主要诊断：{json.dumps(primary_diagnosis, ensure_ascii=False)}

魔鬼辩护人的挑战：
{json.dumps(challenge_json, ensure_ascii=False, indent=2)}

请根据该挑战辩护或修改诊断。""")

        defense_response = await llm.ainvoke([
            SystemMessage(content=DEFENSE_PROMPT),
            defense_msg,
        ])

        defense_text = defense_response.content
        try:
            if "```json" in defense_text:
                defense_json = json.loads(defense_text.split("```json")[1].split("```")[0].strip())
            elif "```" in defense_text:
                defense_json = json.loads(defense_text.split("```")[1].split("```")[0].strip())
            else:
                defense_json = json.loads(defense_text)
        except (json.JSONDecodeError, IndexError):
            defense_json = {
                "defended_points": [],
                "diagnosis_modified": False,
                "debate_outcome": "UPHELD",
            }

        debate_outcome = defense_json.get("debate_outcome", "UPHELD")
        diagnosis_modified = defense_json.get("diagnosis_modified", False)

        # 置信度和风险等级以深度学习模型为准，debate 不允许覆盖
        updated_risk_level = state.get("analysis_risk_level", "LOW")
        updated_confidence = state.get("analysis_confidence", 0)

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = {
            "challenge": challenge_json,
            "defense": defense_json,
            "debate_outcome": debate_outcome,
            "diagnosis_modified": diagnosis_modified,
        }

        logger.info(
            f"[Debate Agent] Debate completed: outcome={debate_outcome}, "
            f"modified={diagnosis_modified}, "
            f"challenge_strength={challenge_json.get('challenge_strength', 'N/A')}"
        )

        result = {
            "current_step": AgentStep.EXPLANATION,
            "debate_challenge": challenge_json,
            "debate_defense": defense_json,
            "debate_outcome": debate_outcome,
            "step_history": state.get("step_history", []) + [step_record],
        }

        if diagnosis_modified:
            result["analysis_risk_level"] = updated_risk_level
            result["analysis_confidence"] = updated_confidence

        return result

    except Exception as e:
        logger.error(f"[Debate Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "current_step": AgentStep.EXPLANATION,
            "debate_outcome": "SKIPPED",
            "step_history": state.get("step_history", []) + [step_record],
        }
