import pytest
from unittest.mock import AsyncMock, patch, MagicMock
from app.agents.state import DiagnosisState, create_initial_state
from app.schemas import AgentStep, AgentStatus


def test_create_initial_state():
    state = create_initial_state(
        session_id="test-session",
        request_id="req-001",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1], [0.2], [0.3]],
    )

    assert state["session_id"] == "test-session"
    assert state["request_id"] == "req-001"
    assert state["patient_id"] == "patient-001"
    assert state["sampling_rate"] == 360
    assert state["current_step"] == AgentStep.TRIAGE
    assert state["status"] == AgentStatus.RUNNING
    assert state["triage_urgency"] is None
    assert state["analysis_predicted_class"] is None
    assert state["short_term_memory"] == []
    assert state["long_term_memory_summary"] is None


def test_create_initial_state_with_memory():
    stm = [{"request_id": "prev-001", "predicted_class": "N"}]
    ltm = "Patient has history of normal ECG results"

    state = create_initial_state(
        session_id="test-session",
        request_id="req-002",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1]],
        short_term_memory=stm,
        long_term_memory_summary=ltm,
    )

    assert state["short_term_memory"] == stm
    assert state["long_term_memory_summary"] == ltm


@pytest.mark.asyncio
async def test_triage_node():
    from app.agents.triage import triage_node

    state = create_initial_state(
        session_id="test-session",
        request_id="req-001",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1] * 64],
    )

    mock_response = MagicMock()
    mock_response.content = '{"urgency": "MEDIUM", "category": "arrhythmia_screening", "reasoning": "Patient has palpitations", "recommended_actions": ["proceed_with_analysis"]}'

    with patch("app.agents.triage.create_llm") as mock_llm_factory:
        mock_llm = AsyncMock()
        mock_llm.ainvoke = AsyncMock(return_value=mock_response)
        mock_llm_factory.return_value = mock_llm

        result = await triage_node(state)

    assert result["triage_urgency"] == "MEDIUM"
    assert result["triage_category"] == "arrhythmia_screening"
    assert result["current_step"] == AgentStep.ANALYSIS


@pytest.mark.asyncio
async def test_analysis_node():
    from app.agents.analysis import analysis_node

    state = create_initial_state(
        session_id="test-session",
        request_id="req-001",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1] * 64],
    )
    state["triage_urgency"] = "MEDIUM"

    mock_inference_result = {
        "predictedClass": "N",
        "predictedLabel": "Normal",
        "confidence": 0.95,
        "rejected": False,
        "riskLevel": "LOW",
        "latencyMs": 45,
        "modelVersion": "mortis-main",
    }

    mock_llm_response = MagicMock()
    mock_llm_response.content = '{"predicted_class": "N", "predicted_label": "Normal", "confidence": 0.95, "rejected": false, "risk_level": "LOW", "clinical_interpretation": "Normal sinus rhythm"}'

    from langchain_core.messages import AIMessage
    ai_message = AIMessage(content=mock_llm_response.content)  # 无 tool_calls：直接走推理兜底路径

    with patch("app.agents.analysis.ecg_inference") as mock_inference, \
         patch("app.agents.analysis.create_llm") as mock_llm_factory:
        mock_inference.ainvoke = AsyncMock(return_value=mock_inference_result)
        mock_llm = AsyncMock()
        # bind_tools 是同步方法，必须返回同步对象；否则会拿到 coroutine
        mock_llm.bind_tools = MagicMock(return_value=mock_llm)
        mock_llm.ainvoke = AsyncMock(return_value=ai_message)
        mock_llm_factory.return_value = mock_llm

        result = await analysis_node(state)

    assert result["analysis_predicted_class"] == "N"
    assert result["analysis_confidence"] == 0.95
    assert result["analysis_risk_level"] == "LOW"
    assert result["current_step"] == AgentStep.EXPLANATION


@pytest.mark.asyncio
async def test_review_node_auto_approve():
    from app.agents.review import review_node

    state = create_initial_state(
        session_id="test-session",
        request_id="req-001",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1] * 64],
    )
    state["analysis_predicted_class"] = "N"
    state["analysis_confidence"] = 0.95
    state["analysis_risk_level"] = "LOW"

    mock_response = MagicMock()
    mock_response.content = '{"approved": true, "requires_human": false, "reviewer_comment": "High confidence normal result, auto-approved", "override_risk_level": null}'

    with patch("app.agents.review.create_llm") as mock_llm_factory:
        mock_llm = AsyncMock()
        mock_llm.ainvoke = AsyncMock(return_value=mock_response)
        mock_llm_factory.return_value = mock_llm

        result = await review_node(state)

    assert result["review_approved"] is True
    assert result["review_requires_human"] is False
    assert result["current_step"] == AgentStep.FOLLOWUP


@pytest.mark.asyncio
async def test_followup_node_normal():
    from app.agents.followup import followup_node

    state = create_initial_state(
        session_id="test-session",
        request_id="req-001",
        patient_id="patient-001",
        sampling_rate=360,
        signal=[[0.1] * 64],
    )
    state["analysis_predicted_class"] = "N"
    state["analysis_risk_level"] = "LOW"
    state["review_approved"] = True

    mock_response = MagicMock()
    mock_response.content = '{"followup_type": "NONE", "scheduled_date": null, "instructions": ["Continue routine monitoring"], "alert_conditions": ["Seek care if experiencing chest pain"]}'

    with patch("app.agents.followup.create_llm") as mock_llm_factory:
        mock_llm = AsyncMock()
        mock_llm.ainvoke = AsyncMock(return_value=mock_response)
        mock_llm_factory.return_value = mock_llm

        result = await followup_node(state)

    # 实现按规则强制分配随访类型：正常心电（N/LOW）→ LIFESTYLE
    assert result["followup_type"] == "LIFESTYLE"
    assert result["status"] == AgentStatus.COMPLETED
