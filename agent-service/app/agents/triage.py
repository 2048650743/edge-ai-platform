import logging
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, TriageResult

logger = logging.getLogger(__name__)

TRIAGE_SYSTEM_PROMPT = """You are a medical ECG triage agent. Your job is to assess the urgency and category of an incoming ECG signal analysis request.

Based on the patient information and signal metadata, you must determine:
1. **Urgency level**: LOW, MEDIUM, or HIGH
2. **Category**: What type of cardiac condition this might be (e.g., arrhythmia screening, routine checkup, emergency monitoring)
3. **Reasoning**: Your clinical reasoning for the triage decision
4. **Recommended actions**: What should happen next

Triage rules:
- If the patient has a history of ventricular arrhythmias, urgency should be HIGH
- If the signal metadata indicates emergency monitoring, urgency should be HIGH
- If this is a routine screening with no prior history, urgency can be LOW
- If there's any mention of symptoms (chest pain, palpitations, dizziness), urgency should be at least MEDIUM

You MUST respond with valid JSON in this exact format:
{
    "urgency": "LOW|MEDIUM|HIGH",
    "category": "string",
    "reasoning": "string",
    "recommended_actions": ["string"]
}
Return ONLY the JSON, no other text."""


async def triage_node(state: DiagnosisState) -> dict:
    logger.info(f"[Triage Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.TRIAGE,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.1)

        patient_context = f"""Patient ID: {state['patient_id']}
Request ID: {state['request_id']}
Sampling Rate: {state['sampling_rate']} Hz
Signal Length: {len(state['signal'])} samples
Metadata: {state.get('metadata', {})}
Short-term Memory: {state.get('short_term_memory', [])}
Long-term Memory Summary: {state.get('long_term_memory_summary', 'No prior history')}"""

        messages = [
            SystemMessage(content=TRIAGE_SYSTEM_PROMPT),
            HumanMessage(content=f"Please triage this ECG analysis request:\n\n{patient_context}"),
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
