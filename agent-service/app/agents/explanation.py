import logging
import json as json_lib
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, ExplanationResult

logger = logging.getLogger(__name__)

EXPLANATION_SYSTEM_PROMPT = """You are an ECG explanation agent specializing in generating patient-friendly and clinically accurate explanations of ECG analysis results.

Your job is to:
1. Generate a clear summary of the diagnosis
2. Provide detailed clinical findings with reference to medical knowledge
3. Explain the clinical significance of the findings
4. Provide actionable recommendations

You have access to a RAG (Retrieval-Augmented Generation) medical knowledge base that provides evidence-based references. Use the retrieved knowledge to support your explanations.

When explaining ECG findings:
- Use precise medical terminology but also provide layperson explanations
- Reference specific ECG features (e.g., ST segment, QRS complex, T wave) when relevant
- Always cite the knowledge base references you used
- Consider the patient's history when making recommendations
- CRITICAL: Use EXACTLY the Confidence and Risk Level values provided above. Do NOT invent, round, or change these numbers. If Confidence is 0.977, state 97.7%, not 60% or any other value. If Risk Level is MEDIUM, state it as MEDIUM / 中风险.

The "summary" field MUST be a comprehensive paragraph (at least 80 Chinese characters or 150 English characters) that includes:
1. The exact diagnosis name and predicted class
2. The exact confidence expressed as a percentage
3. The exact risk level
4. A brief description of what the condition means
5. One concrete next-step recommendation

The "clinical_significance" field MUST explain why this finding matters for the patient.
The "recommendations" field MUST contain 2-5 actionable, specific recommendations.

You MUST respond with valid JSON in this exact format:
{
    "summary": "string",
    "detailed_findings": "string",
    "knowledge_references": ["string"],
    "clinical_significance": "string",
    "recommendations": ["string"]
}
Return ONLY the JSON, no other text."""


async def explanation_node(state: DiagnosisState) -> dict:
    logger.info(f"[Explanation Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.EXPLANATION,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        from app.rag.retriever import MedicalRetriever
        retriever = MedicalRetriever()

        query = f"ECG {state.get('analysis_predicted_class', '')} {state.get('analysis_predicted_label', '')} diagnosis clinical significance"
        knowledge_context = await retriever.aretrieve(query)

        llm = create_llm(temperature=0.2)

        debate_outcome = state.get("debate_outcome", "N/A")
        debate_note = ""
        if debate_outcome == "SKIPPED":
            debate_note = "\nNote: Multi-agent debate was skipped due to an error. Exercise extra caution in your explanation."
        elif debate_outcome == "MODIFIED":
            debate_note = f"\nNote: Multi-agent debate modified the diagnosis. Updated risk level: {state.get('analysis_risk_level', 'Unknown')}, Updated confidence: {state.get('analysis_confidence', 0)}"

        context_block = f"""Patient ID: {state['patient_id']}
Predicted Class: {state.get('analysis_predicted_class', 'Unknown')}
Predicted Label: {state.get('analysis_predicted_label', 'Unknown')}
Confidence: {state.get('analysis_confidence', 0)}
Risk Level: {state.get('analysis_risk_level', 'Unknown')}
Rejected (low confidence): {state.get('analysis_rejected', False)}
Triage Urgency: {state.get('triage_urgency', 'Unknown')}
Triage Category: {state.get('triage_category', 'Unknown')}
Debate Outcome: {debate_outcome}{debate_note}
Patient History Summary: {state.get('long_term_memory_summary', 'No prior history')}

Retrieved Medical Knowledge:
{knowledge_context}"""

        messages = [
            SystemMessage(content=EXPLANATION_SYSTEM_PROMPT),
            HumanMessage(content=f"Please generate a comprehensive explanation for this ECG diagnosis:\n\n{context_block}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

        refs = result_dict.get("knowledge_references", [])
        logger.info(f"[Explanation Agent] Generated explanation with {len(refs)} references")

        return {
            "current_step": AgentStep.REVIEW,
            "explanation_summary": result_dict.get("summary", ""),
            "explanation_detailed_findings": result_dict.get("detailed_findings", ""),
            "explanation_knowledge_references": refs,
            "explanation_clinical_significance": result_dict.get("clinical_significance", ""),
            "explanation_recommendations": result_dict.get("recommendations", []),
            "messages": [HumanMessage(content=str(result_dict))],
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Explanation Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "current_step": AgentStep.REVIEW,
            "explanation_summary": f"Explanation generation failed: {str(e)}",
            "explanation_detailed_findings": "",
            "explanation_knowledge_references": [],
            "explanation_clinical_significance": "",
            "explanation_recommendations": [],
            "step_history": state.get("step_history", []) + [step_record],
        }
