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
    """调用AI推理服务分析心电图信号数据。

    返回预测结果，包括预测类别、置信度、风险等级等。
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
    """根据requestId查询病例服务中的现有分析结果。"""
    url = f"{settings.CASE_SERVICE_URL}/api/cases/{request_id}"
    client = await get_http_client()
    response = await client.get(url)
    if response.status_code == 404:
        return {"error": "Case result not found", "request_id": request_id}
    response.raise_for_status()
    return response.json()


@tool
async def query_patient_history(patient_id: str, page: int = 1, size: int = 10) -> dict:
    """查询病例服务中患者的历史诊断记录。"""
    url = f"{settings.CASE_SERVICE_URL}/api/cases/patient/{patient_id}"
    params = {"page": page, "size": size}
    client = await get_http_client()
    response = await client.get(url, params=params)
    response.raise_for_status()
    return response.json()


@tool
async def query_patient_info(patient_id: str) -> dict:
    """查询患者的基本信息，包括年龄、性别、病史等。如果患者不存在会自动创建默认记录。"""
    url = f"{settings.CASE_SERVICE_URL}/api/patients/{patient_id}"
    client = await get_http_client()
    response = await client.get(url)
    if response.status_code == 404:
        return {"error": "Patient info not found", "patient_id": patient_id}
    response.raise_for_status()
    return response.json()


@tool
async def get_ecg_signal(case_id: str) -> dict:
    """获取特定病例的原始心电图信号数据。"""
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
    """提交医生对诊断病例的审核结果。

    Args:
        request_id: 诊断请求ID
        verdict: 审核结果：APPROVED（通过）、REJECTED（驳回）、NEEDS_REVIEW（需要审核）
        comment: 医生审核意见
        override_risk_level: 可选的风险等级覆盖（LOW、MEDIUM、HIGH）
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
    """检查病例是否已被医生审核。"""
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
    """为患者创建医疗建议。

    Args:
        patient_id: 患者ID
        case_id: 关联的病例ID
        advice_type: 建议类型：RETEST（复查）、CONSULTATION（会诊）、MEDICATION（用药）、LIFESTYLE（生活方式）
        priority: 优先级：LOW（低）、MEDIUM（中）、HIGH（高）
        content: 建议内容文本
        valid_until: 可选的有效期（ISO格式）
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
    """为患者创建随访计划。

    Args:
        patient_id: 患者ID
        case_id: 关联的病例ID
        followup_type: 随访类型（如RECHECK复查、MONITORING监测、CONSULTATION会诊）
        instructions: 随访指导列表
        scheduled_date: 可选的计划日期（ISO格式）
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
