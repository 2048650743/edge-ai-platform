"""Diagnosis Saga: defines steps and compensating actions for the diagnosis workflow.

Saga Steps (forward):
    1. create_case        → case-service: create a new case record
    2. run_inference      → ai-inference-service: run ECG model inference
    3. store_diagnosis    → case-service: store diagnosis result in the case
    4. submit_review      → review-service: create review record for doctor
    5. store_memory       → agent-service: persist diagnosis to memory systems
    6. notify_result      → RabbitMQ: publish diagnosis completion event

Compensating Actions (rollback, reverse order):
    6. cancel_notification → RabbitMQ: publish cancellation event
    5. clear_memory        → agent-service: remove stored memory
    4. cancel_review       → review-service: cancel pending review
    3. delete_diagnosis    → case-service: remove diagnosis from case
    2. mark_case_failed    → case-service: mark case as failed
    1. delete_case         → case-service: delete the case record
"""

import json
import logging
from typing import Any, Dict

from app.config import settings
from app.http_pool import get_http_client
from app.saga import SagaContext, saga_orchestrator

logger = logging.getLogger(__name__)

SAGA_NAME = "diagnosis"


# ─── Forward Actions ────────────────────────────────────────────

async def create_case(ctx: SagaContext) -> Dict[str, Any]:
    """Step 1: Create a case record in case-service."""
    client = await get_http_client()
    url = f"{settings.CASE_SERVICE_URL}/api/cases/analyses"
    payload = {
        "requestId": ctx.request_id,
        "patientId": ctx.patient_id,
        "samplingRate": ctx.data.get("sampling_rate", 500),
        "signal": ctx.data.get("signal", []),
    }
    response = await client.post(url, json=payload)
    response.raise_for_status()
    result = response.json()
    logger.info(f"[Saga] Case created: {result.get('requestId', 'unknown')}")
    return result


async def run_inference(ctx: SagaContext) -> Dict[str, Any]:
    """Step 2: Run ECG inference via ai-inference-service."""
    client = await get_http_client()
    url = f"{settings.AI_INFERENCE_URL}/v1/inference/ecg"
    payload = {
        "requestId": ctx.request_id,
        "patientId": ctx.patient_id,
        "samplingRate": ctx.data.get("sampling_rate", 500),
        "signal": ctx.data.get("signal", []),
    }
    response = await client.post(url, json=payload)
    response.raise_for_status()
    result = response.json()
    logger.info(f"[Saga] Inference completed: class={result.get('predictedClass')}")
    return result


async def store_diagnosis(ctx: SagaContext) -> Dict[str, Any]:
    """Step 3: Store diagnosis result in case-service."""
    client = await get_http_client()
    inference = ctx.data.get("run_inference", {})
    url = f"{settings.CASE_SERVICE_URL}/api/diagnosis"
    payload = {
        "requestId": ctx.request_id,
        "patientId": ctx.patient_id,
        "predictedClass": inference.get("predictedClass", "Unknown"),
        "predictedLabel": inference.get("predictedLabel", ""),
        "confidence": inference.get("confidence", 0),
        "riskLevel": inference.get("riskLevel", "LOW"),
        "diagnosisStage": "INITIAL",
    }
    response = await client.post(url, json=payload)
    response.raise_for_status()
    result = response.json()
    logger.info(f"[Saga] Diagnosis stored for request: {ctx.request_id}")
    return result


async def submit_review(ctx: SagaContext) -> Dict[str, Any]:
    """Step 4: Create review record in review-service."""
    client = await get_http_client()
    inference = ctx.data.get("run_inference", {})
    confidence = inference.get("confidence", 0)
    url = f"{settings.REVIEW_SERVICE_URL}/api/reviews/{ctx.request_id}"
    payload = {
        "reviewer": "MORTIS-Agent",
        "decision": "APPROVED" if confidence >= 0.85 else "NEEDS_REVIEW",
        "notes": f"Auto-reviewed by agent. Confidence: {confidence:.2f}, Risk: {inference.get('riskLevel', 'LOW')}",
    }
    response = await client.post(url, json=payload)
    response.raise_for_status()
    result = response.json()
    logger.info(f"[Saga] Review submitted: {ctx.request_id}")
    return result


async def store_memory(ctx: SagaContext) -> Dict[str, Any]:
    """Step 5: Persist diagnosis to memory systems (Redis + PostgreSQL)."""
    from app.memory.manager import memory_manager

    inference = ctx.data.get("run_inference", {})
    diagnosis_data = {
        "predicted_class": inference.get("predictedClass", "Unknown"),
        "predicted_label": inference.get("predictedLabel", ""),
        "confidence": inference.get("confidence", 0),
        "risk_level": inference.get("riskLevel", "LOW"),
    }
    summary = ctx.data.get("summary", "")

    await memory_manager.store_diagnosis_result(
        patient_id=ctx.patient_id,
        session_id=ctx.session_id,
        request_id=ctx.request_id,
        diagnosis_data=diagnosis_data,
        summary=summary,
    )
    logger.info(f"[Saga] Memory stored for patient: {ctx.patient_id}")
    return {"stored": True}


async def notify_result(ctx: SagaContext) -> Dict[str, Any]:
    """Step 6: Publish diagnosis completion event to RabbitMQ."""
    from app.messaging.rabbitmq import publish_task

    inference = ctx.data.get("run_inference", {})
    task_id = await publish_task(
        task_type="diagnosis_completed",
        payload={
            "saga_id": ctx.saga_id,
            "request_id": ctx.request_id,
            "patient_id": ctx.patient_id,
            "session_id": ctx.session_id,
            "predicted_class": inference.get("predictedClass", "Unknown"),
            "risk_level": inference.get("riskLevel", "LOW"),
            "confidence": inference.get("confidence", 0),
        },
    )
    logger.info(f"[Saga] Notification published: {task_id}")
    return {"task_id": task_id}


# ─── Compensating Actions ───────────────────────────────────────

async def cancel_notification(ctx: SagaContext) -> None:
    """Compensate step 6: publish cancellation event."""
    try:
        from app.messaging.rabbitmq import publish_task
        await publish_task(
            task_type="diagnosis_cancelled",
            payload={
                "saga_id": ctx.saga_id,
                "request_id": ctx.request_id,
                "patient_id": ctx.patient_id,
                "reason": "saga_compensation",
            },
        )
        logger.info(f"[Saga] Cancellation notification sent: {ctx.request_id}")
    except Exception as e:
        logger.error(f"[Saga] cancel_notification failed: {e}")


async def clear_memory(ctx: SagaContext) -> None:
    """Compensate step 5: remove stored memory for this session."""
    try:
        from app.redis_pool import get_shared_redis
        r = await get_shared_redis()
        # 与 app/memory/short_term.py 的键格式保持一致：memory:short:patient:{id}[:diagnoses]
        keys = await r.keys(f"memory:short:patient:{ctx.patient_id}*")
        if keys:
            await r.delete(*keys)
        logger.info(f"[Saga] Memory cleared for patient: {ctx.patient_id}")
    except Exception as e:
        logger.error(f"[Saga] clear_memory failed: {e}")


async def cancel_review(ctx: SagaContext) -> None:
    """Compensate step 4: cancel the review record."""
    try:
        client = await get_http_client()
        # Upsert review with REJECTED decision to cancel
        url = f"{settings.REVIEW_SERVICE_URL}/api/reviews/{ctx.request_id}"
        await client.post(url, json={
            "reviewer": "MORTIS-Agent",
            "decision": "REJECTED",
            "notes": "Saga compensation: review cancelled",
        })
        logger.info(f"[Saga] Review cancelled: {ctx.request_id}")
    except Exception as e:
        logger.error(f"[Saga] cancel_review failed: {e}")


async def delete_diagnosis(ctx: SagaContext) -> None:
    """Compensate step 3: mark diagnosis as invalid via review."""
    try:
        client = await get_http_client()
        url = f"{settings.CASE_SERVICE_URL}/api/diagnosis/{ctx.request_id}/review"
        await client.post(url, json={
            "requestId": ctx.request_id,
            "doctorComment": "Saga compensation: diagnosis invalidated",
            "recommendedAction": "RETEST",
        })
        logger.info(f"[Saga] Diagnosis invalidated: {ctx.request_id}")
    except Exception as e:
        logger.error(f"[Saga] delete_diagnosis failed: {e}")


async def mark_case_failed(ctx: SagaContext) -> None:
    """Compensate step 2: mark case as failed via doctor comment."""
    try:
        client = await get_http_client()
        url = f"{settings.CASE_SERVICE_URL}/api/patients/{ctx.patient_id}/diagnosis/{ctx.request_id}/comment"
        await client.put(url, json={
            "doctorComment": "Saga compensation: inference step failed, case marked as failed",
            "recommendedAction": "RETEST",
        })
        logger.info(f"[Saga] Case marked failed: {ctx.request_id}")
    except Exception as e:
        logger.error(f"[Saga] mark_case_failed failed: {e}")


async def delete_case(ctx: SagaContext) -> None:
    """Compensate step 1: mark case record as cancelled."""
    try:
        client = await get_http_client()
        url = f"{settings.CASE_SERVICE_URL}/api/patients/{ctx.patient_id}/diagnosis/{ctx.request_id}/comment"
        await client.put(url, json={
            "doctorComment": "Saga compensation: case creation rolled back",
            "recommendedAction": "RETEST",
        })
        logger.info(f"[Saga] Case cancelled: {ctx.request_id}")
    except Exception as e:
        logger.error(f"[Saga] delete_case failed: {e}")


# ─── Register Saga Steps ────────────────────────────────────────

def register_diagnosis_saga():
    """Register all diagnosis saga steps with the orchestrator."""
    saga_orchestrator.register_step(SAGA_NAME, "create_case", create_case, delete_case)
    saga_orchestrator.register_step(SAGA_NAME, "run_inference", run_inference, mark_case_failed)
    saga_orchestrator.register_step(SAGA_NAME, "store_diagnosis", store_diagnosis, delete_diagnosis)
    saga_orchestrator.register_step(SAGA_NAME, "submit_review", submit_review, cancel_review)
    saga_orchestrator.register_step(SAGA_NAME, "store_memory", store_memory, clear_memory)
    saga_orchestrator.register_step(SAGA_NAME, "notify_result", notify_result, cancel_notification)
    logger.info(f"[Saga] Registered {SAGA_NAME} saga with 6 steps")
