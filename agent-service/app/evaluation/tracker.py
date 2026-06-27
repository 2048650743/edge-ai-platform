import json
import logging
import time
from collections import defaultdict
from dataclasses import dataclass, field, asdict
from typing import Any, Dict, List, Optional

import redis.asyncio as redis

from app.config import settings
from app.redis_pool import get_shared_redis

logger = logging.getLogger(__name__)


async def _get_redis() -> redis.Redis:
    return await get_shared_redis()


@dataclass
class DiagnosisMetrics:
    session_id: str
    request_id: str
    patient_id: str
    predicted_class: str
    predicted_label: str
    confidence: float
    risk_level: str
    final_outcome: Optional[str] = None
    doctor_approved: Optional[bool] = None
    doctor_override: Optional[str] = None
    debate_outcome: Optional[str] = None
    graph_rag_used: bool = False
    mcp_tools_called: int = 0


@dataclass
class PerformanceMetrics:
    session_id: str
    total_latency_ms: float
    triage_latency_ms: float = 0
    analysis_latency_ms: float = 0
    debate_latency_ms: float = 0
    explanation_latency_ms: float = 0
    review_latency_ms: float = 0
    followup_latency_ms: float = 0
    react_iterations: int = 0
    tool_calls_count: int = 0


@dataclass
class CostMetrics:
    session_id: str
    llm_calls: int = 0
    total_input_tokens: int = 0
    total_output_tokens: int = 0
    estimated_cost_usd: float = 0.0
    model_name: str = ""


class EvaluationTracker:
    MAX_IN_MEMORY = 1000

    def __init__(self):
        self._diagnoses: List[DiagnosisMetrics] = []
        self._performances: List[PerformanceMetrics] = []
        self._costs: List[CostMetrics] = []
        self._step_timings: Dict[str, Dict[str, float]] = defaultdict(dict)

    def _trim(self, lst: list):
        if len(lst) > self.MAX_IN_MEMORY:
            del lst[:len(lst) - self.MAX_IN_MEMORY]

    async def record_diagnosis(self, metrics: DiagnosisMetrics):
        self._diagnoses.append(metrics)
        self._trim(self._diagnoses)
        await self._persist_to_redis("diagnosis", asdict(metrics))
        logger.info(f"[Eval] Diagnosis recorded: {metrics.predicted_class} conf={metrics.confidence}")

    async def record_performance(self, metrics: PerformanceMetrics):
        self._performances.append(metrics)
        self._trim(self._performances)
        await self._persist_to_redis("performance", asdict(metrics))
        logger.info(f"[Eval] Performance recorded: total={metrics.total_latency_ms:.0f}ms")

    async def record_cost(self, metrics: CostMetrics):
        self._costs.append(metrics)
        self._trim(self._costs)
        await self._persist_to_redis("cost", asdict(metrics))
        logger.info(f"[Eval] Cost recorded: ${metrics.estimated_cost_usd:.4f}")

    def start_step_timer(self, session_id: str, step_name: str):
        if session_id not in self._step_timings:
            self._step_timings[session_id] = {}
        self._step_timings[session_id][step_name] = time.time()

    def get_step_duration_ms(self, session_id: str, step_name: str) -> float:
        timings = self._step_timings.get(session_id, {})
        start = timings.get(step_name, 0)
        if start == 0:
            return 0
        return (time.time() - start) * 1000

    async def get_dashboard_stats(self) -> Dict[str, Any]:
        total = len(self._diagnoses)
        if total == 0:
            return {"total_diagnoses": 0}

        class_dist = defaultdict(int)
        risk_dist = defaultdict(int)
        approved_count = 0
        reviewed_count = 0
        debate_modified = 0
        graph_rag_used_count = 0

        for d in self._diagnoses:
            class_dist[d.predicted_class] += 1
            risk_dist[d.risk_level] += 1
            if d.doctor_approved is True:
                approved_count += 1
            if d.doctor_approved is not None:
                reviewed_count += 1
            if d.debate_outcome == "MODIFIED":
                debate_modified += 1
            if d.graph_rag_used:
                graph_rag_used_count += 1

        avg_confidence = sum(d.confidence for d in self._diagnoses) / total

        latencies = [p.total_latency_ms for p in self._performances]
        avg_latency = sum(latencies) / len(latencies) if latencies else 0
        p50 = sorted(latencies)[len(latencies) // 2] if latencies else 0
        p99 = sorted(latencies)[int(len(latencies) * 0.99)] if len(latencies) > 1 else p50

        total_tokens_in = sum(c.total_input_tokens for c in self._costs)
        total_tokens_out = sum(c.total_output_tokens for c in self._costs)
        total_cost = sum(c.estimated_cost_usd for c in self._costs)
        avg_tool_calls = sum(p.tool_calls_count for p in self._performances) / len(self._performances) if self._performances else 0

        return {
            "total_diagnoses": total,
            "class_distribution": dict(class_dist),
            "risk_distribution": dict(risk_dist),
            "avg_confidence": round(avg_confidence, 3),
            "approval_rate": round(approved_count / reviewed_count, 3) if reviewed_count > 0 else 0,
            "debate_modified_rate": round(debate_modified / total, 3),
            "graph_rag_usage_rate": round(graph_rag_used_count / total, 3),
            "latency": {
                "avg_ms": round(avg_latency, 1),
                "p50_ms": round(p50, 1),
                "p99_ms": round(p99, 1),
            },
            "cost": {
                "total_input_tokens": total_tokens_in,
                "total_output_tokens": total_tokens_out,
                "total_cost_usd": round(total_cost, 4),
                "avg_cost_per_diagnosis": round(total_cost / total, 4) if total > 0 else 0,
            },
            "tools": {
                "avg_tool_calls_per_diagnosis": round(avg_tool_calls, 1),
            },
        }

    async def get_recent_diagnoses(self, limit: int = 20) -> List[Dict]:
        recent = self._diagnoses[-limit:]
        return [asdict(d) for d in recent]

    async def get_latency_trend(self, hours: int = 24) -> List[Dict]:
        return [{"session_id": p.session_id, "total_ms": p.total_latency_ms} for p in self._performances[-50:]]

    async def _persist_to_redis(self, metric_type: str, data: Dict):
        try:
            r = await _get_redis()
            key = f"eval:{metric_type}:{data.get('session_id', 'unknown')}"
            await r.setex(key, 86400 * 7, json.dumps(data, default=str))
            await r.lpush(f"eval:{metric_type}:recent", json.dumps(data, default=str))
            await r.ltrim(f"eval:{metric_type}:recent", 0, 999)
        except Exception as e:
            logger.debug(f"Redis persistence failed for {metric_type}: {e}")


evaluation_tracker = EvaluationTracker()
