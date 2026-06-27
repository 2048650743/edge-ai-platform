from __future__ import annotations

from datetime import datetime
from typing import Annotated, Any, Dict, List, Optional, TypedDict

from langgraph.graph.message import add_messages

from app.schemas import AgentStep, AgentStatus, RiskLevel


class DiagnosisState(TypedDict, total=False):
    session_id: str
    request_id: str
    patient_id: str
    sampling_rate: int
    signal: List[List[float]]
    metadata: Optional[Dict[str, Any]]

    messages: Annotated[list, add_messages]

    current_step: AgentStep
    status: AgentStatus

    triage_urgency: Optional[str]
    triage_category: Optional[str]
    triage_reasoning: Optional[str]
    triage_recommended_actions: Optional[List[str]]

    analysis_predicted_class: Optional[str]
    analysis_predicted_label: Optional[str]
    analysis_confidence: Optional[float]
    analysis_rejected: Optional[bool]
    analysis_risk_level: Optional[str]
    analysis_latency_ms: Optional[int]
    analysis_model_version: Optional[str]

    explanation_summary: Optional[str]
    explanation_detailed_findings: Optional[str]
    explanation_knowledge_references: Optional[List[str]]
    explanation_clinical_significance: Optional[str]
    explanation_recommendations: Optional[List[str]]

    debate_challenge: Optional[Dict[str, Any]]
    debate_defense: Optional[Dict[str, Any]]
    debate_outcome: Optional[str]

    reflection_passed: Optional[bool]
    reflection_feedback: Optional[str]
    reflection_issues: Optional[List[str]]
    reflection_retry_count: Optional[int]
    reflection_verdict: Optional[float]

    review_approved: Optional[bool]
    review_reviewer_comment: Optional[str]
    review_override_risk_level: Optional[str]
    review_requires_human: Optional[bool]

    followup_type: Optional[str]
    followup_scheduled_date: Optional[str]
    followup_instructions: Optional[List[str]]
    followup_alert_conditions: Optional[List[str]]

    token_usage: Optional[Dict[str, Any]]

    step_history: List[Dict[str, Any]]

    short_term_memory: List[Dict[str, Any]]
    long_term_memory_summary: Optional[str]

    error: Optional[str]


def create_initial_state(
    session_id: str,
    request_id: str,
    patient_id: str,
    sampling_rate: int,
    signal: List[List[float]],
    metadata: Optional[Dict[str, Any]] = None,
    short_term_memory: Optional[List[Dict[str, Any]]] = None,
    long_term_memory_summary: Optional[str] = None,
    existing_analysis: Optional[Dict[str, Any]] = None,
) -> DiagnosisState:
    state = DiagnosisState(
        session_id=session_id,
        request_id=request_id,
        patient_id=patient_id,
        sampling_rate=sampling_rate,
        signal=signal,
        metadata=metadata or {},
        messages=[],
        current_step=AgentStep.TRIAGE,
        status=AgentStatus.RUNNING,
        triage_urgency=None,
        triage_category=None,
        triage_reasoning=None,
        triage_recommended_actions=None,
        analysis_predicted_class=None,
        analysis_predicted_label=None,
        analysis_confidence=None,
        analysis_rejected=None,
        analysis_risk_level=None,
        analysis_latency_ms=None,
        analysis_model_version=None,
        explanation_summary=None,
        explanation_detailed_findings=None,
        explanation_knowledge_references=None,
        explanation_clinical_significance=None,
        explanation_recommendations=None,
        debate_challenge=None,
        debate_defense=None,
        debate_outcome=None,
        reflection_passed=None,
        reflection_feedback=None,
        reflection_issues=None,
        reflection_retry_count=0,
        reflection_verdict=None,
        review_approved=None,
        review_reviewer_comment=None,
        review_override_risk_level=None,
        review_requires_human=None,
        followup_type=None,
        followup_scheduled_date=None,
        followup_instructions=None,
        followup_alert_conditions=None,
        token_usage=None,
        step_history=[],
        short_term_memory=short_term_memory or [],
        long_term_memory_summary=long_term_memory_summary,
        error=None,
    )

    # 如果传入了已有的推理结果，预填分析字段，跳过二次推理
    if existing_analysis:
        state["analysis_predicted_class"] = existing_analysis.get("predictedClass")
        state["analysis_predicted_label"] = existing_analysis.get("predictedLabel")
        state["analysis_confidence"] = existing_analysis.get("confidence")
        state["analysis_rejected"] = existing_analysis.get("rejected", False)
        state["analysis_risk_level"] = existing_analysis.get("riskLevel")
        state["analysis_latency_ms"] = existing_analysis.get("latencyMs")
        state["analysis_model_version"] = existing_analysis.get("modelVersion")

    return state
