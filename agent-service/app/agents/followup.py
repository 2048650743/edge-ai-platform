import logging
import json as json_lib
from datetime import datetime, timedelta
from typing import Any

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, FollowupPlan

logger = logging.getLogger(__name__)

FOLLOWUP_SYSTEM_PROMPT = """你是一名医疗随访规划智能体，负责根据诊断结果和患者上下文创建合适的随访计划。

根据诊断结果，你需要确定：
1. **随访类型**：需要什么样的随访
   - RECHECK：患者应复查心电图
   - MONITORING：需要持续或定期监测
   - CONSULTATION：患者应看心内科医生
   - LIFESTYLE：建议生活方式调整
   - EMERGENCY：需要立即就医

⚠️ 严格规则（必须遵循）：
- 绝对不允许返回 "NONE"、"N/A" 或空值作为随访类型
- 必须从 RECHECK/MONITORING/CONSULTATION/LIFESTYLE/EMERGENCY 中选择一个
- 正常（N）结果且高置信度：LIFESTYLE
- 室上性（S）结果：RECHECK
- 室性（V）结果：EMERGENCY 或 CONSULTATION
- 房颤/房扑（F）：MONITORING 或 CONSULTATION
- 其他异常（Q）：CONSULTATION
- 低置信度：RECHECK
- 中风险：RECHECK 或 MONITORING
- 高风险：EMERGENCY

2. **计划日期**：随访应何时进行（ISO格式）
3. **具体指导**：给患者的具体指导
4. **预警条件**：应立即就医的预警条件

请以JSON格式返回结果：
{
    "followup_type": "RECHECK|MONITORING|CONSULTATION|LIFESTYLE|EMERGENCY",
    "scheduled_date": "ISO日期字符串或null",
    "instructions": ["指导1", "指导2"],
    "alert_conditions": ["预警条件1", "预警条件2"]
}"""


async def followup_node(state: DiagnosisState) -> dict:
    logger.info(f"[Follow-up Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.FOLLOWUP,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.1)

        context_block = f"""患者ID：{state['patient_id']}
预测类别：{state.get('analysis_predicted_class', '未知')}
预测标签：{state.get('analysis_predicted_label', '未知')}
置信度：{state.get('analysis_confidence', 0)}
风险等级：{state.get('analysis_risk_level', '未知')}
是否拒绝：{state.get('analysis_rejected', False)}
审核是否通过：{state.get('review_approved', False)}
审核意见：{state.get('review_reviewer_comment', '无')}
诊断解释摘要：{state.get('explanation_summary', '无')}
建议列表：{state.get('explanation_recommendations', [])}
患者历史：{state.get('long_term_memory_summary', '无既往病史记录')}"""

        messages = [
            SystemMessage(content=FOLLOWUP_SYSTEM_PROMPT),
            HumanMessage(content=f"请为该患者创建随访计划：\n\n{context_block}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)

        # Enforce follow-up for abnormal rhythms / non-low risk
        predicted_class = state.get("analysis_predicted_class", "")
        risk_level = state.get("analysis_risk_level", "")
        followup_type = (result_dict.get("followup_type") or "").strip().upper()

        # 直接用规则决定随访类型，不信任 LLM 的判断
        valid_types = ("RECHECK", "MONITORING", "CONSULTATION", "LIFESTYLE", "EMERGENCY")
        if followup_type not in valid_types:
            # 按规则强制分配
            if risk_level == "HIGH" or predicted_class == "V":
                followup_type = "EMERGENCY"
            elif predicted_class == "S":
                followup_type = "RECHECK"
            elif predicted_class == "Q":
                followup_type = "CONSULTATION"
            elif predicted_class == "F":
                followup_type = "MONITORING"
            elif risk_level == "MEDIUM":
                followup_type = "RECHECK"
            elif predicted_class and predicted_class != "N":
                followup_type = "MONITORING"
            else:
                followup_type = "LIFESTYLE"
            result_dict["followup_type"] = followup_type
            logger.warning(f"[Follow-up Agent] Overriding to {followup_type} for class={predicted_class}, risk={risk_level}")

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

        # 最终保险：确保 followup_type 永远不是 NONE 或 N/A
        if not followup_type or followup_type in ("NONE", "N/A", "NA"):
            followup_type = "RECHECK"
            logger.warning(f"[Follow-up Agent] Final fallback: followup_type forced to RECHECK")

        logger.info(f"[Follow-up Agent] Follow-up plan: type={followup_type}")

        return {
            "current_step": AgentStep.FOLLOWUP,
            "status": AgentStatus.COMPLETED,
            "followup_type": followup_type,
            "followup_scheduled_date": result_dict.get("scheduled_date"),
            "followup_instructions": result_dict.get("instructions", []),
            "followup_alert_conditions": result_dict.get("alert_conditions", []),
            "messages": [HumanMessage(content=str(result_dict))],
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Follow-up Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        # Fallback follow-up for abnormal rhythms even on error
        predicted_class = state.get("analysis_predicted_class", "")
        risk_level = state.get("analysis_risk_level", "")
        if risk_level == "HIGH" or predicted_class == "V":
            fallback_type = "EMERGENCY"
        elif predicted_class == "S":
            fallback_type = "RECHECK"
        elif predicted_class and predicted_class != "N":
            fallback_type = "MONITORING"
        else:
            fallback_type = "NONE"
        return {
            "status": AgentStatus.COMPLETED,
            "current_step": AgentStep.FOLLOWUP,
            "followup_type": fallback_type,
            "followup_instructions": ["请根据诊断结果安排后续检查或咨询专科医生。"],
            "followup_alert_conditions": ["出现胸痛、呼吸困难、晕厥等症状时请立即就医。"],
            "step_history": state.get("step_history", []) + [step_record],
        }
