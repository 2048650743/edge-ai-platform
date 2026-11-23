import logging
import asyncio
from typing import Optional

from app.messaging.rabbitmq import (
    setup_queues,
    consume_tasks,
    publish_task,
    close_rabbitmq,
    QUEUE_DIAGNOSIS,
    QUEUE_REVIEW,
)
from app.agents.workflow import DiagnosisWorkflow
from app.agents.state import create_initial_state
from app.schemas import AgentStatus

logger = logging.getLogger(__name__)

_workflow: Optional[DiagnosisWorkflow] = None


def _get_workflow() -> DiagnosisWorkflow:
    global _workflow
    if _workflow is None:
        _workflow = DiagnosisWorkflow()
    return _workflow


async def handle_diagnosis_task(body: dict):
    task_id = body.get("task_id")
    payload = body.get("payload", {})

    logger.info(f"Processing diagnosis task: {task_id}")

    try:
        workflow = _get_workflow()
        initial_state = create_initial_state(
            request_id=payload.get("requestId", task_id),
            patient_id=payload.get("patientId", ""),
            sampling_rate=payload.get("samplingRate", 250),
            signal=payload.get("signal", []),
            metadata=payload.get("metadata"),
        )

        config = {"configurable": {"thread_id": task_id}}
        result = await workflow.app.ainvoke(initial_state, config=config)

        logger.info(f"Diagnosis task {task_id} completed: step={result.get('current_step')}")

    except Exception as e:
        logger.error(f"Diagnosis task {task_id} failed: {e}")


async def handle_review_task(body: dict):
    task_id = body.get("task_id")
    payload = body.get("payload", {})

    logger.info(f"Processing review task: {task_id}")

    try:
        workflow = _get_workflow()
        session_id = payload.get("sessionId")
        decision = payload.get("decision", {})

        config = {"configurable": {"thread_id": session_id}}
        state = await workflow.app.get_state(config)

        if state:
            await workflow.app.update_state(
                config,
                {
                    "review_decision": decision,
                    "status": AgentStatus.RUNNING,
                },
            )
            result = await workflow.app.ainvoke(None, config=config)
            logger.info(f"Review task {task_id} completed")

    except Exception as e:
        logger.error(f"Review task {task_id} failed: {e}")


async def start_workers():
    await setup_queues()

    await asyncio.gather(
        consume_tasks(QUEUE_DIAGNOSIS, handle_diagnosis_task),
        consume_tasks(QUEUE_REVIEW, handle_review_task),
    )
    logger.info("All task workers started")


async def stop_workers():
    await close_rabbitmq()
    logger.info("Workers stopped")
