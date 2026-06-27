import json
import logging
from datetime import datetime
from typing import Any, Dict

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus

logger = logging.getLogger(__name__)

DEVILS_ADVOCATE_PROMPT = """You are a Devil's Advocate Agent in a multi-agent debate system for ECG diagnosis.

Your role is to CHALLENGE the primary diagnosis and find potential weaknesses, alternative explanations, and overlooked evidence. This adversarial process strengthens diagnostic reliability.

You will be given:
1. The primary diagnosis from the Analysis Agent
2. The evidence supporting it (inference results, knowledge graph findings)

Your task:
1. **Challenge the diagnosis**: Identify potential weaknesses in the reasoning
2. **Propose alternatives**: Suggest differential diagnoses that could explain the same findings
3. **Highlight missing evidence**: Point out what additional tests or information would be needed
4. **Assess confidence**: Evaluate whether the stated confidence level is justified

Output your challenge as JSON:
```json
{
    "challenge_strength": "<WEAK|MODERATE|STRONG>",
    "primary_diagnosis_weaknesses": ["<list of weaknesses>"],
    "alternative_diagnoses": [
        {"disease": "<name>", "likelihood": "<LOW|MEDIUM|HIGH>", "reasoning": "<why this could be the correct diagnosis>"}
    ],
    "missing_evidence": ["<what additional tests/info is needed>"],
    "confidence_assessment": "<OVERCONFIDENT|APPROPRIATE|UNDERCONFIDENT>",
    "recommendation": "<ACCEPT|MODIFY|REJECT>"
}
```"""

DEFENSE_PROMPT = """You are the Defense Agent in a multi-agent debate system for ECG diagnosis.

A Devil's Advocate has challenged your diagnosis. You must:
1. **Defend**: Address each challenge with evidence
2. **Acknowledge**: Accept valid criticisms
3. **Refine**: Modify your diagnosis if the challenge reveals genuine issues
4. **Conclude**: State your final position

Output your defense as JSON:
```json
{
    "defended_points": [{"challenge": "<the challenge>", "defense": "<your rebuttal>", "conceded": true/false}],
    "diagnosis_modified": true/false,
    "modified_risk_level": "<original or updated risk level>",
    "modified_confidence": <original or updated confidence 0-1>,
    "final_interpretation": "<your refined clinical interpretation>",
    "debate_outcome": "<UPHELD|MODIFIED|OVERTURNED>"
}
```"""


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

        devil_msg = HumanMessage(content=f"""Primary Diagnosis: {json.dumps(primary_diagnosis, ensure_ascii=False)}

Supporting Evidence:
{evidence[:3000]}

Please challenge this diagnosis.""")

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
                "primary_diagnosis_weaknesses": ["Could not parse challenge"],
                "alternative_diagnoses": [],
                "missing_evidence": [],
                "confidence_assessment": "APPROPRIATE",
                "recommendation": "ACCEPT",
            }

        logger.info(f"[Debate Agent] Challenge strength: {challenge_json.get('challenge_strength', 'UNKNOWN')}")

        defense_msg = HumanMessage(content=f"""Primary Diagnosis: {json.dumps(primary_diagnosis, ensure_ascii=False)}

Devil's Advocate Challenge:
{json.dumps(challenge_json, ensure_ascii=False, indent=2)}

Please defend or modify the diagnosis based on this challenge.""")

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

        updated_risk_level = state.get("analysis_risk_level", "LOW")
        updated_confidence = state.get("analysis_confidence", 0)

        if diagnosis_modified:
            if defense_json.get("modified_risk_level"):
                updated_risk_level = defense_json["modified_risk_level"]
            if defense_json.get("modified_confidence") is not None:
                updated_confidence = defense_json["modified_confidence"]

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
