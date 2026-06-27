import logging

from langchain_core.tools import tool

from app.config import settings
from app.http_pool import get_http_client

logger = logging.getLogger(__name__)


@tool
async def ecg_inference(
    request_id: str,
    patient_id: str,
    sampling_rate: int,
    signal: list[list[float]],
) -> dict:
    """Call the AI inference service to analyze ECG signal data.

    Returns prediction result including predicted class, confidence, risk level, etc.
    """
    url = f"{settings.AI_INFERENCE_URL}/v1/inference/ecg"
    payload = {
        "requestId": request_id,
        "patientId": patient_id,
        "samplingRate": sampling_rate,
        "signal": signal,
    }
    client = await get_http_client()
    response = await client.post(url, json=payload)
    response.raise_for_status()
    return response.json()


@tool
async def query_case_result(request_id: str) -> dict:
    """Query the case service for an existing analysis result by requestId."""
    url = f"{settings.CASE_SERVICE_URL}/api/cases/{request_id}"
    client = await get_http_client()
    response = await client.get(url)
    if response.status_code == 404:
        return {"error": "Case result not found", "request_id": request_id}
    response.raise_for_status()
    return response.json()


@tool
async def query_patient_history(patient_id: str, page: int = 1, size: int = 10) -> dict:
    """Query the case service for a patient's historical diagnosis records."""
    url = f"{settings.CASE_SERVICE_URL}/api/cases/patient/{patient_id}"
    params = {"page": page, "size": size}
    client = await get_http_client()
    response = await client.get(url, params=params)
    response.raise_for_status()
    return response.json()


@tool
async def get_ecg_signal(case_id: str) -> dict:
    """Retrieve the raw ECG signal data for a specific case."""
    url = f"{settings.CASE_SERVICE_URL}/api/cases/{case_id}/signal"
    client = await get_http_client()
    response = await client.get(url)
    if response.status_code == 404:
        return {"error": "Signal not found", "case_id": case_id}
    response.raise_for_status()
    return response.json()


@tool
async def submit_review(
    request_id: str,
    verdict: str,
    comment: str,
    override_risk_level: str | None = None,
) -> dict:
    """Submit a doctor's review for a diagnosis case.

    Args:
        request_id: The diagnosis request ID
        verdict: One of APPROVED, REJECTED, NEEDS_REVIEW
        comment: Doctor's review comment
        override_risk_level: Optional override risk level (LOW, MEDIUM, HIGH)
    """
    url = f"{settings.REVIEW_SERVICE_URL}/api/reviews/{request_id}"
    payload = {
        "reviewer": "MORTIS-Agent",
        "decision": verdict,
        "notes": comment,
    }
    if override_risk_level:
        payload["overrideRiskLevel"] = override_risk_level
    client = await get_http_client()
    response = await client.post(url, json=payload)
    response.raise_for_status()
    return response.json()


@tool
async def get_review_status(request_id: str) -> dict:
    """Check if a case has been reviewed by a doctor."""
    url = f"{settings.REVIEW_SERVICE_URL}/api/reviews/{request_id}"
    client = await get_http_client()
    response = await client.get(url)
    if response.status_code == 404:
        return {"reviewed": False, "request_id": request_id}
    response.raise_for_status()
    return response.json()


@tool
async def create_advice(
    patient_id: str,
    case_id: str,
    advice_type: str,
    priority: str,
    content: str,
    valid_until: str | None = None,
) -> dict:
    """Create a medical advice for a patient.

    Args:
        patient_id: Patient identifier
        case_id: Associated case ID
        advice_type: One of RETEST, CONSULTATION, MEDICATION, LIFESTYLE
        priority: One of LOW, MEDIUM, HIGH
        content: Advice content text
        valid_until: Optional expiry date (ISO format)
    """
    url = f"{settings.CASE_SERVICE_URL}/api/cases/advice"
    payload = {
        "patientId": patient_id,
        "caseId": case_id,
        "type": advice_type,
        "priority": priority,
        "content": content,
    }
    if valid_until:
        payload["validUntil"] = valid_until
    client = await get_http_client()
    response = await client.post(url, json=payload)
    response.raise_for_status()
    return response.json()


@tool
async def create_followup(
    patient_id: str,
    case_id: str,
    followup_type: str,
    instructions: list[str],
    scheduled_date: str | None = None,
) -> dict:
    """Create a follow-up plan for a patient.

    Args:
        patient_id: Patient identifier
        case_id: Associated case ID
        followup_type: Type of follow-up (e.g., RECHECK, MONITORING, CONSULTATION)
        instructions: List of follow-up instructions
        scheduled_date: Optional scheduled date (ISO format)
    """
    url = f"{settings.CASE_SERVICE_URL}/api/cases/followup"
    payload = {
        "patientId": patient_id,
        "caseId": case_id,
        "type": followup_type,
        "instructions": instructions,
    }
    if scheduled_date:
        payload["scheduledDate"] = scheduled_date
    client = await get_http_client()
    response = await client.post(url, json=payload)
    response.raise_for_status()
    return response.json()


ALL_TOOLS = [
    ecg_inference,
    query_case_result,
    query_patient_history,
    get_ecg_signal,
    submit_review,
    get_review_status,
    create_advice,
    create_followup,
]
