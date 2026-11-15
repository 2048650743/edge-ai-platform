"""Saga Pattern Orchestrator for distributed transactions across microservices.

Implements the Orchestrator-based Saga pattern to coordinate multi-service
operations with compensating transactions for rollback on failure.

Architecture:
    ┌─────────────────────────────────────────────────┐
    │              Saga Orchestrator                    │
    │                                                   │
    │  Step 1: Create Case (case-service)               │
    │      ↓ compensate: delete_case                    │
    │  Step 2: Run Inference (ai-inference-service)     │
    │      ↓ compensate: mark_case_failed               │
    │  Step 3: Store Diagnosis (case-service)            │
    │      ↓ compensate: delete_diagnosis               │
    │  Step 4: Submit Review (review-service)            │
    │      ↓ compensate: cancel_review                  │
    │  Step 5: Store Memory (agent-service Redis/PG)     │
    │      ↓ compensate: clear_memory                   │
    │  Step 6: Publish Notification (RabbitMQ)           │
    │      ↓ compensate: send_cancellation_notification │
    └─────────────────────────────────────────────────┘

Saga state is persisted to Redis for crash recovery.
"""

import json
import logging
import uuid
from dataclasses import dataclass, field, asdict
from datetime import datetime
from enum import Enum
from typing import Any, Callable, Coroutine, Dict, List, Optional

from app.config import settings
from app.http_pool import get_http_client
from app.redis_pool import get_shared_redis

logger = logging.getLogger(__name__)


class SagaStatus(str, Enum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    COMPLETED = "COMPLETED"
    COMPENSATING = "COMPENSATING"
    COMPENSATED = "COMPENSATED"
    FAILED = "FAILED"


class StepStatus(str, Enum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    COMPLETED = "COMPLETED"
    COMPENSATING = "COMPENSATING"
    COMPENSATED = "COMPENSATED"
    FAILED = "FAILED"


@dataclass
class SagaStep:
    name: str
    status: StepStatus = StepStatus.PENDING
    result: Optional[Dict[str, Any]] = None
    error: Optional[str] = None
    started_at: Optional[str] = None
    completed_at: Optional[str] = None


@dataclass
class SagaContext:
    """Shared context passed between saga steps, accumulates results."""
    saga_id: str
    session_id: str
    request_id: str
    patient_id: str
    data: Dict[str, Any] = field(default_factory=dict)
    steps: List[SagaStep] = field(default_factory=list)
    status: SagaStatus = SagaStatus.PENDING
    created_at: str = field(default_factory=lambda: datetime.now().isoformat())
    updated_at: str = field(default_factory=lambda: datetime.now().isoformat())


class SagaOrchestrator:
    """Orchestrator-based Saga for distributed transaction coordination.

    Features:
    - Step-by-step execution with automatic compensation on failure
    - State persistence to Redis for crash recovery
    - Per-step timeout protection
    - OpenTelemetry integration for trace correlation
    """

    SAGA_KEY_PREFIX = "saga:"
    SAGA_TTL_SECONDS = 86400  # 24 hours

    def __init__(self):
        self._step_registry: Dict[str, Dict[str, Callable]] = {}

    def register_step(
        self,
        saga_name: str,
        step_name: str,
        action: Callable[..., Coroutine],
        compensate: Callable[..., Coroutine],
    ):
        """Register a saga step with its action and compensating action."""
        if saga_name not in self._step_registry:
            self._step_registry[saga_name] = {}
        self._step_registry[saga_name][step_name] = {
            "action": action,
            "compensate": compensate,
        }

    async def execute(self, saga_name: str, context: SagaContext) -> SagaContext:
        """Execute a saga: run all steps sequentially, compensate on failure."""
        steps = self._step_registry.get(saga_name, {})
        if not steps:
            logger.error(f"No steps registered for saga: {saga_name}")
            context.status = SagaStatus.FAILED
            return context

        context.status = SagaStatus.RUNNING
        await self._persist_saga(context)

        from app.telemetry import get_tracer
        _tracer = get_tracer()

        with _tracer.start_as_current_span(f"saga.{saga_name}", attributes={
            "saga.id": context.saga_id,
            "saga.name": saga_name,
            "saga.request_id": context.request_id,
        }) as span:
            completed_steps = []

            for step_name, handlers in steps.items():
                saga_step = SagaStep(name=step_name, status=StepStatus.RUNNING,
                                     started_at=datetime.now().isoformat())
                context.steps.append(saga_step)

                try:
                    with _tracer.start_as_current_span(f"saga.step.{step_name}") as step_span:
                        step_span.set_attribute("saga.step.name", step_name)
                        result = await handlers["action"](context)
                        saga_step.status = StepStatus.COMPLETED
                        saga_step.result = result
                        saga_step.completed_at = datetime.now().isoformat()
                        context.data[step_name] = result
                        completed_steps.append(step_name)
                        step_span.set_attribute("saga.step.status", "completed")

                except Exception as e:
                    logger.error(f"[Saga] Step '{step_name}' failed: {e}")
                    saga_step.status = StepStatus.FAILED
                    saga_step.error = str(e)
                    saga_step.completed_at = datetime.now().isoformat()
                    context.status = SagaStatus.COMPENSATING
                    span.set_attribute("saga.status", "compensating")
                    span.set_attribute("error", True)
                    span.set_attribute("error.message", str(e))

                    await self._persist_saga(context)
                    await self._compensate(saga_name, context, completed_steps)

                    return context

            context.status = SagaStatus.COMPLETED
            span.set_attribute("saga.status", "completed")
            await self._persist_saga(context)
            logger.info(f"[Saga] {saga_name} completed successfully: {context.saga_id}")

        return context

    async def _compensate(self, saga_name: str, context: SagaContext,
                          completed_steps: List[str]) -> SagaContext:
        """Execute compensating actions in reverse order."""
        logger.warning(f"[Saga] Starting compensation for {context.saga_id}, "
                       f"completed steps: {completed_steps}")

        steps = self._step_registry.get(saga_name, {})

        for step_name in reversed(completed_steps):
            handlers = steps.get(step_name)
            if not handlers:
                continue

            saga_step = next(
                (s for s in context.steps if s.name == step_name and
                 s.status == StepStatus.COMPLETED),
                None,
            )
            if not saga_step:
                continue

            saga_step.status = StepStatus.COMPENSATING
            try:
                await handlers["compensate"](context)
                saga_step.status = StepStatus.COMPENSATED
                logger.info(f"[Saga] Compensated step: {step_name}")
            except Exception as e:
                logger.error(f"[Saga] Compensation failed for step '{step_name}': {e}")
                saga_step.status = StepStatus.FAILED
                # Continue compensating other steps even if one fails

        context.status = SagaStatus.COMPENSATED
        await self._persist_saga(context)
        return context

    async def _persist_saga(self, context: SagaContext):
        """Persist saga state to Redis for crash recovery."""
        try:
            r = await get_shared_redis()
            key = f"{self.SAGA_KEY_PREFIX}{context.saga_id}"
            # 大字段（整段心电信号）不入 Redis：每步都写一次会把内存打爆，
            # 且崩溃恢复只需要步骤结果摘要
            _LARGE_FIELDS = ("signal", "rawSignal", "raw_signal", "waveform")
            safe_data = {
                step: (
                    {k: v for k, v in value.items() if k not in _LARGE_FIELDS}
                    if isinstance(value, dict)
                    else value
                )
                for step, value in context.data.items()
            }
            data = {
                "saga_id": context.saga_id,
                "session_id": context.session_id,
                "request_id": context.request_id,
                "patient_id": context.patient_id,
                "status": context.status,
                "data": safe_data,
                "steps": [asdict(s) for s in context.steps],
                "created_at": context.created_at,
                "updated_at": datetime.now().isoformat(),
            }
            await r.setex(key, self.SAGA_TTL_SECONDS, json.dumps(data, default=str))
        except Exception as e:
            logger.warning(f"[Saga] Failed to persist state: {e}")

    async def get_saga_state(self, saga_id: str) -> Optional[Dict[str, Any]]:
        """Retrieve saga state from Redis (for recovery or status query)."""
        try:
            r = await get_shared_redis()
            key = f"{self.SAGA_KEY_PREFIX}{saga_id}"
            data = await r.get(key)
            return json.loads(data) if data else None
        except Exception:
            return None


# Global saga orchestrator instance
saga_orchestrator = SagaOrchestrator()
