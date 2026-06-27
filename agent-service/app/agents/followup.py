import logging
import json as json_lib
from datetime import datetime, timedelta
from typing import Any

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, FollowupPlan

logger = logging.getLogger(__name__)

FOLLOWUP_SYSTEM_PROMPT = """You are a medical follow-up planning agent. Your job is to create an appropriate follow-up plan based on the diagnosis results and patient context.

Based on the diagnosis, you must determine:
1. **Follow-up type**: What kind of follow-up is needed
   - RECHECK: Patient should come back for another ECG
   - MONITORING: Continuous or periodic monitoring needed
   - CONSULTATION: Patient should see a cardiologist
   - LIFESTYLE: Lifestyle modifications recommended
   - EMERGENCY: Immediate medical attention needed
   - NONE: No follow-up needed ONLY for Normal (N) results with high confidence

2. **Scheduled date**: When the follow-up should happen (ISO format)
3. **Instructions**: Specific instructions for the patient
4. **Alert conditions**: Conditions that should trigger immediate medical attention

STRICT follow-up rules (you MUST follow these, do not return NONE for abnormal rhythms):
- Normal (N) results with high confidence: LIFESTYLE follow-up in 6-12 months (use NONE only if explicitly justified)
- Supraventricular (S) results: RECHECK or MONITORING in 1-3 months
- Atrial Fibrillation / Atrial Flutter / Supraventricular Tachycardia: RECHECK or MONITORING in 1-4 weeks
- Ventricular (V) results: CONSULTATION or EMERGENCY, urgent timeline (within 24-72 hours)
- Ventricular Fibrillation / Ventricular Tachycardia: EMERGENCY, immediate attention
- Low confidence/rejected: RECHECK within 1-2 weeks
- HIGH risk: EMERGENCY or CONSULTATION, within days
- MEDIUM risk: RECHECK or MONITORING within 2-4 weeks
- Myocardial Infarction / Ischemia: EMERGENCY or CONSULTATION within hours to days
- Bradycardia / Heart Block / Bundle Branch Block: CONSULTATION or MONITORING based on severity

CRITICAL: If the predicted class is NOT Normal (N) or the risk level is MEDIUM/HIGH, you MUST NOT return followup_type "NONE". Choose the most appropriate type from RECHECK/MONITORING/CONSULTATION/EMERGENCY.

You MUST respond with valid JSON in this exact format:
{
    "followup_type": "RECHECK|MONITORING|CONSULTATION|LIFESTYLE|EMERGENCY|NONE",
    "scheduled_date": "ISO date string or null",
    "instructions": ["string"],
    "alert_conditions": ["string"]
}
Return ONLY the JSON, no other text."""


async def followup_node(state: DiagnosisState) -> dict:
    logger.info(f"[Follow-up Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.FOLLOWUP,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.1)

        context_block = f"""Patient ID: {state['patient_id']}
Predicted Class: {state.get('analysis_predicted_class', 'Unknown')}
Predicted Label: {state.get('analysis_predicted_label', 'Unknown')}
Confidence: {state.get('analysis_confidence', 0)}
Risk Level: {state.get('analysis_risk_level', 'Unknown')}
Rejected: {state.get('analysis_rejected', False)}
Review Approved: {state.get('review_approved', False)}
Review Comment: {state.get('review_reviewer_comment', 'N/A')}
Explanation Summary: {state.get('explanation_summary', 'N/A')}
Recommendations: {state.get('explanation_recommendations', [])}
Patient History: {state.get('long_term_memory_summary', 'No prior history')}"""

        messages = [
            SystemMessage(content=FOLLOWUP_SYSTEM_PROMPT),
            HumanMessage(content=f"Please create a follow-up plan for this patient:\n\n{context_block}"),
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
        followup_type = result_dict.get("followup_type", "NONE")
        if followup_type in ("NONE", "N/A", "none", "n/a", "") and (predicted_class != "N" or risk_level in ("MEDIUM", "HIGH")):
            if risk_level == "HIGH" or predicted_class == "V":
                followup_type = "EMERGENCY"
            elif predicted_class == "S":
                followup_type = "RECHECK"
            else:
                followup_type = "MONITORING"
            result_dict["followup_type"] = followup_type
            logger.warning(f"[Follow-up Agent] Overriding NONE to {followup_type} for class={predicted_class}, risk={risk_level}")

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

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
