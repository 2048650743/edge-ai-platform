"""Self-Reflection Agent: reviews analysis results and decides whether to retry.

This implements the Self-Reflection pattern where an Agent evaluates its own
output quality and can trigger a retry with corrective feedback if the result
is unsatisfactory.

Flow:
    analysis → reflection → (PASS → debate) or (RETRY → analysis with feedback)
    Maximum 2 retries to prevent infinite loops.
"""

import json
import logging
from datetime import datetime
from typing import Any, Dict, Optional

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus

logger = logging.getLogger(__name__)


class ReflectionVerdict(BaseModel):
    """Structured output for reflection decision."""
    passed: bool = Field(description="Whether the analysis result passes quality check")
    confidence_score: float = Field(ge=0, le=1, description="Reflection confidence in its verdict")
    issues: list[str] = Field(default_factory=list, description="List of identified issues")
    feedback: str = Field(default="", description="Corrective feedback for retry")
    retry_recommended: bool = Field(default=False, description="Whether a retry is recommended")


REFLECTION_SYSTEM_PROMPT = """You are a Self-Reflection Agent that evaluates the quality of ECG diagnosis analysis.

Your job is to critically review the analysis result and determine if it is reliable enough to proceed.

Check for these issues:
1. **Low Confidence**: Model confidence < 0.6 suggests unreliable prediction
2. **Missing Clinical Context**: No clinical interpretation or differential diagnoses provided
3. **Inconsistency**: Risk level doesn't match the predicted class (e.g., ventricular ectopic classified as LOW risk)
4. **Incomplete Reasoning**: The analysis didn't use available tools (inference, knowledge graph, patient history)
5. **Contradictory Findings**: Model prediction contradicts knowledge graph results

Risk level consistency rules:
- N (Normal) → LOW risk is expected
- S (Supraventricular ectopic) → MEDIUM or HIGH risk expected
- V (Ventricular ectopic) → HIGH risk expected
- F (Fusion) → HIGH risk expected
- Q (Unknown) → HIGH risk expected (unknown is dangerous)

Respond with your evaluation in EXACT JSON format:
```json
{
    "passed": true/false,
    "confidence_score": 0.0-1.0,
    "issues": ["list of issues found, empty if passed"],
    "feedback": "specific corrective guidance for retry, empty if passed",
    "retry_recommended": true/false
}
```

Be strict but fair. A single minor issue should not trigger a retry. Only recommend retry when there are
significant quality concerns that could affect patient safety."""


async def reflection_node(state: DiagnosisState) -> dict:
    """Review analysis results and decide whether to retry or proceed."""
    logger.info(f"[Reflection Agent] Reviewing analysis for request {state['request_id']}")

    retry_count = state.get("reflection_retry_count", 0)
    max_retries = 2

    step_record = {
        "step": AgentStep.REFLECTION,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.0)
        structured_llm = llm.with_structured_output(ReflectionVerdict)

        # Build reflection context
        analysis_context = f"""Analysis Result:
- Predicted Class: {state.get('analysis_predicted_class', 'Unknown')}
- Predicted Label: {state.get('analysis_predicted_label', 'Unknown')}
- Confidence: {state.get('analysis_confidence', 0)}
- Risk Level: {state.get('analysis_risk_level', 'Unknown')}
- Model Rejected: {state.get('analysis_rejected', False)}
- Model Version: {state.get('analysis_model_version', 'Unknown')}

Previous Retry Count: {retry_count}/{max_retries}

Step History Summary:"""

        for step in state.get("step_history", []):
            step_name = step.get("step", "unknown")
            step_status = step.get("status", "unknown")
            output = step.get("output_data", {})
            tool_calls = output.get("tool_calls", []) if isinstance(output, dict) else []
            analysis_context += f"\n- {step_name}: {step_status}, tool_calls={len(tool_calls)}"

        messages = [
            SystemMessage(content=REFLECTION_SYSTEM_PROMPT),
            HumanMessage(content=f"Please evaluate this ECG analysis:\n\n{analysis_context}"),
        ]

        verdict: ReflectionVerdict = await structured_llm.ainvoke(messages)

        logger.info(
            f"[Reflection Agent] Verdict: passed={verdict.passed}, "
            f"confidence={verdict.confidence_score}, "
            f"issues={verdict.issues}, "
            f"retry_recommended={verdict.retry_recommended}, "
            f"retry_count={retry_count}"
        )

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = {
            "passed": verdict.passed,
            "confidence_score": verdict.confidence_score,
            "issues": verdict.issues,
            "feedback": verdict.feedback,
            "retry_recommended": verdict.retry_recommended,
            "retry_count": retry_count,
        }

        # Decision: retry or proceed
        should_retry = (
            not verdict.passed
            and verdict.retry_recommended
            and retry_count < max_retries
        )

        if should_retry:
            logger.info(
                f"[Reflection Agent] Retrying analysis (attempt {retry_count + 1}/{max_retries}). "
                f"Feedback: {verdict.feedback}"
            )
            return {
                "current_step": AgentStep.ANALYSIS,  # Route back to analysis
                "reflection_passed": False,
                "reflection_feedback": verdict.feedback,
                "reflection_issues": verdict.issues,
                "reflection_retry_count": retry_count + 1,
                "reflection_verdict": verdict.confidence_score,
                "step_history": state.get("step_history", []) + [step_record],
            }
        else:
            if not verdict.passed and retry_count >= max_retries:
                logger.warning(
                    f"[Reflection Agent] Max retries ({max_retries}) reached, proceeding with current result. "
                    f"Remaining issues: {verdict.issues}"
                )

            return {
                "current_step": AgentStep.DEBATE,  # Proceed to debate
                "reflection_passed": True,
                "reflection_feedback": verdict.feedback if not verdict.passed else "",
                "reflection_issues": verdict.issues,
                "reflection_retry_count": retry_count,
                "reflection_verdict": verdict.confidence_score,
                "step_history": state.get("step_history", []) + [step_record],
            }

    except Exception as e:
        logger.error(f"[Reflection Agent] Error: {e}")
        # On reflection failure, proceed anyway (fail-open)
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "current_step": AgentStep.DEBATE,
            "reflection_passed": True,  # Fail-open: proceed on reflection error
            "reflection_feedback": f"Reflection failed: {e}",
            "reflection_retry_count": retry_count,
            "step_history": state.get("step_history", []) + [step_record],
        }
