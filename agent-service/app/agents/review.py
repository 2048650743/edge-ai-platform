import logging
import json as json_lib
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.config import settings
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, ReviewDecision

logger = logging.getLogger(__name__)

REVIEW_SYSTEM_PROMPT = """You are a medical review agent responsible for determining whether a diagnosis requires human doctor review.

Your job is to:
1. Evaluate the AI diagnosis result and explanation
2. Decide if the case needs human review (Human-in-the-Loop)
3. If human review is not needed, auto-approve the diagnosis
4. If human review is needed, flag the case and explain why

Cases that REQUIRE human review:
- The AI model rejected the prediction (low confidence)
- The predicted class is V (Ventricular) - potentially life-threatening
- The risk level is HIGH
- The confidence is below the review threshold
- There are conflicting indicators in the patient history

Cases that can be AUTO-APPROVED:
- Normal (N) predictions with high confidence
- Low risk cases with consistent patient history
- Routine screening results

You MUST respond with valid JSON in this exact format:
{
    "approved": true/false,
    "requires_human": true/false,
    "reviewer_comment": "string or null",
    "override_risk_level": "LOW|MEDIUM|HIGH or null"
}
Return ONLY the JSON, no other text."""


async def review_node(state: DiagnosisState) -> dict:
    logger.info(f"[Review Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.REVIEW,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.0)

        context_block = f"""Predicted Class: {state.get('analysis_predicted_class', 'Unknown')}
Predicted Label: {state.get('analysis_predicted_label', 'Unknown')}
Confidence: {state.get('analysis_confidence', 0)}
Risk Level: {state.get('analysis_risk_level', 'Unknown')}
Rejected: {state.get('analysis_rejected', False)}
Triage Urgency: {state.get('triage_urgency', 'Unknown')}
Explanation Summary: {state.get('explanation_summary', 'N/A')}
Clinical Significance: {state.get('explanation_clinical_significance', 'N/A')}
Confidence Threshold for Review: {settings.CONFIDENCE_THRESHOLD_FOR_REVIEW}
Human-in-the-Loop Enabled: {settings.HUMAN_IN_THE_LOOP_ENABLED}"""

        messages = [
            SystemMessage(content=REVIEW_SYSTEM_PROMPT),
            HumanMessage(content=f"Please review this diagnosis and determine if human review is needed:\n\n{context_block}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)

        requires_human = result_dict.get("requires_human", False)
        approved = result_dict.get("approved", False)

        if requires_human and settings.HUMAN_IN_THE_LOOP_ENABLED:
            new_status = AgentStatus.WAITING_HUMAN
            next_step = AgentStep.REVIEW
            logger.info(f"[Review Agent] Case {state['request_id']} requires human review")
        else:
            new_status = AgentStatus.RUNNING
            next_step = AgentStep.FOLLOWUP
            if requires_human and not settings.HUMAN_IN_THE_LOOP_ENABLED:
                logger.warning(f"[Review Agent] Case {state['request_id']} requires human review but HITL is disabled, auto-approving as fallback")
            approved = True
            logger.info(f"[Review Agent] Case {state['request_id']} auto-approved")

        override_risk = result_dict.get("override_risk_level")
        if override_risk:
            override_risk = override_risk.upper()

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

        return {
            "current_step": next_step,
            "status": new_status,
            "review_approved": approved,
            "review_reviewer_comment": result_dict.get("reviewer_comment", ""),
            "review_override_risk_level": override_risk,
            "review_requires_human": requires_human,
            "messages": [HumanMessage(content=str(result_dict))],
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Review Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        # Fail-open: auto-approve on review error
        return {
            "status": AgentStatus.RUNNING,
            "current_step": AgentStep.FOLLOWUP,
            "review_approved": True,
            "review_requires_human": False,
            "review_reviewer_comment": f"Auto-approved (review failed: {e})",
            "step_history": state.get("step_history", []) + [step_record],
        }
