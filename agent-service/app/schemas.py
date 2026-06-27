from datetime import datetime
from enum import Enum
from typing import Any, Dict, List, Optional

from pydantic import BaseModel, Field, field_validator


class RiskLevel(str, Enum):
    low = "LOW"
    medium = "MEDIUM"
    high = "HIGH"


class AgentStep(str, Enum):
    TRIAGE = "triage"
    ANALYSIS = "analysis"
    REFLECTION = "reflection"
    DEBATE = "debate"
    EXPLANATION = "explanation"
    REVIEW = "review"
    FOLLOWUP = "followup"


class AgentStatus(str, Enum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    WAITING_HUMAN = "WAITING_HUMAN"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"


class ECGUploadRequest(BaseModel):
    request_id: str = Field(alias="requestId")
    patient_id: str = Field(alias="patientId")
    sampling_rate: int = Field(alias="samplingRate", ge=1, le=5000)
    signal: List[List[float]] = Field(min_length=64, max_length=500000)
    metadata: Optional[Dict[str, Any]] = None

    class Config:
        populate_by_name = True


class TriageResult(BaseModel):
    urgency: RiskLevel
    category: str
    reasoning: str
    recommended_actions: List[str] = Field(alias="recommendedActions")

    class Config:
        populate_by_name = True


class AnalysisResult(BaseModel):
    predicted_class: str = Field(alias="predictedClass")
    predicted_label: str = Field(alias="predictedLabel")
    confidence: float
    rejected: bool
    risk_level: RiskLevel = Field(alias="riskLevel")
    latency_ms: int = Field(alias="latencyMs")
    model_version: str = Field(alias="modelVersion")

    class Config:
        populate_by_name = True


class ExplanationResult(BaseModel):
    summary: str
    detailed_findings: str = Field(alias="detailedFindings")
    knowledge_references: List[str] = Field(alias="knowledgeReferences")
    clinical_significance: str = Field(alias="clinicalSignificance")
    recommendations: List[str]

    class Config:
        populate_by_name = True


class ReviewDecision(BaseModel):
    approved: bool
    requires_human: bool = Field(False, alias="requiresHuman")
    reviewer_comment: Optional[str] = Field(None, alias="reviewerComment")
    override_risk_level: Optional[RiskLevel] = Field(None, alias="overrideRiskLevel")

    class Config:
        populate_by_name = True


class FollowupPlan(BaseModel):
    followup_type: str = Field(alias="followupType")
    scheduled_date: Optional[str] = Field(None, alias="scheduledDate")
    instructions: List[str]
    alert_conditions: List[str] = Field(alias="alertConditions")

    class Config:
        populate_by_name = True


class AgentStepRecord(BaseModel):
    step: AgentStep
    status: AgentStatus
    started_at: datetime = Field(alias="startedAt")
    completed_at: Optional[datetime] = Field(None, alias="completedAt")
    input_data: Optional[Dict[str, Any]] = Field(None, alias="inputData")
    output_data: Optional[Dict[str, Any]] = Field(None, alias="outputData")
    reasoning: Optional[str] = None
    tool_calls: Optional[List[Dict[str, Any]]] = Field(None, alias="toolCalls")
    error: Optional[str] = None

    class Config:
        populate_by_name = True


class DiagnosisRequest(BaseModel):
    request_id: str = Field(alias="requestId")
    patient_id: str = Field(alias="patientId")
    sampling_rate: int = Field(alias="samplingRate", ge=1, le=5000)
    signal: List[List[float]] = Field(min_length=64, max_length=500000)
    metadata: Optional[Dict[str, Any]] = None
    # 可选：传入已有的推理结果，避免重复调用 AI 推理服务
    existing_analysis: Optional[Dict[str, Any]] = Field(None, alias="existingAnalysis")

    class Config:
        populate_by_name = True


class DebateResult(BaseModel):
    debate_outcome: str = Field(alias="debateOutcome")
    challenge_strength: Optional[float] = Field(None, alias="challengeStrength")
    challenge_reasoning: Optional[str] = Field(None, alias="challengeReasoning")
    defense_reasoning: Optional[str] = Field(None, alias="defenseReasoning")

    class Config:
        populate_by_name = True


class ReflectionResult(BaseModel):
    passed: bool
    issues: List[str] = Field(default_factory=list)
    retry_count: int = Field(0, alias="retryCount")
    feedback: Optional[str] = None

    class Config:
        populate_by_name = True


class DiagnosisSession(BaseModel):
    session_id: str = Field(alias="sessionId")
    request_id: str = Field(alias="requestId")
    patient_id: str = Field(alias="patientId")
    status: AgentStatus = AgentStatus.PENDING
    current_step: AgentStep = Field(AgentStep.TRIAGE, alias="currentStep")
    triage_result: Optional[TriageResult] = Field(None, alias="triageResult")
    analysis_result: Optional[AnalysisResult] = Field(None, alias="analysisResult")
    debate_result: Optional[DebateResult] = Field(None, alias="debateResult")
    reflection_result: Optional[ReflectionResult] = Field(None, alias="reflectionResult")
    explanation_result: Optional[ExplanationResult] = Field(None, alias="explanationResult")
    review_decision: Optional[ReviewDecision] = Field(None, alias="reviewDecision")
    followup_plan: Optional[FollowupPlan] = Field(None, alias="followupPlan")
    step_history: List[AgentStepRecord] = Field(default_factory=list, alias="stepHistory")
    created_at: datetime = Field(default_factory=lambda: datetime.now(), alias="createdAt")
    updated_at: datetime = Field(default_factory=lambda: datetime.now(), alias="updatedAt")

    class Config:
        populate_by_name = True


class DiagnosisResponse(BaseModel):
    session_id: str = Field(alias="sessionId")
    request_id: str = Field(alias="requestId")
    patient_id: str = Field(alias="patientId")
    status: AgentStatus
    current_step: AgentStep = Field(alias="currentStep")
    triage_result: Optional[TriageResult] = Field(None, alias="triageResult")
    analysis_result: Optional[AnalysisResult] = Field(None, alias="analysisResult")
    debate_result: Optional[DebateResult] = Field(None, alias="debateResult")
    reflection_result: Optional[ReflectionResult] = Field(None, alias="reflectionResult")
    explanation_result: Optional[ExplanationResult] = Field(None, alias="explanationResult")
    review_decision: Optional[ReviewDecision] = Field(None, alias="reviewDecision")
    followup_plan: Optional[FollowupPlan] = Field(None, alias="followupPlan")
    step_history: List[AgentStepRecord] = Field(default_factory=list, alias="stepHistory")
    saga_status: Optional[str] = Field(None, alias="sagaStatus")

    class Config:
        populate_by_name = True


class SSEEvent(BaseModel):
    event: str
    step: AgentStep
    data: Dict[str, Any]
    timestamp: datetime = Field(default_factory=lambda: datetime.now())


class HealthResponse(BaseModel):
    status: str
    llm_connected: bool
    rag_ready: bool
    memory_ready: bool


# ============ Simplified Diagnosis (Patient-facing) ============

class SimpleDiagnosisRequest(BaseModel):
    patient_id: str = Field(alias="patientId")
    sampling_rate: int = Field(alias="samplingRate", ge=1, le=5000)
    signal: List[List[float]] = Field(min_length=1, max_length=500000)
    patient_info: Optional[Dict[str, Any]] = Field(None, alias="patientInfo")

    class Config:
        populate_by_name = True

    @field_validator("signal")
    @classmethod
    def validate_signal_channels(cls, v: List[List[float]]) -> List[List[float]]:
        if not v:
            raise ValueError("signal must not be empty")
        for i, ch in enumerate(v):
            if len(ch) < 64:
                raise ValueError(f"channel {i} has {len(ch)} samples, minimum 64 required")
        return v

    class Config:
        populate_by_name = True


class SimpleDiagnosisResponse(BaseModel):
    session_id: str = Field(alias="sessionId")
    diagnosis: str
    confidence: float = Field(ge=0, le=1)
    risk_level: str = Field(alias="riskLevel")
    explanation: str
    suggestions: List[str]
    details: Optional[str] = None

    class Config:
        populate_by_name = True


# ============ AI Chat ============

class ChatMessage(BaseModel):
    role: str  # "user" | "assistant"
    content: str


class ChatRequest(BaseModel):
    patient_id: str = Field(alias="patientId")
    message: str
    diagnosis_context: Optional[Dict[str, Any]] = Field(None, alias="diagnosisContext")
    history: List[ChatMessage] = Field(default_factory=list)

    class Config:
        populate_by_name = True


class ChatResponse(BaseModel):
    reply: str
    suggestions: List[str] = Field(default_factory=list)

    class Config:
        populate_by_name = True
