import logging
import os
import time
import uuid
from contextlib import asynccontextmanager
from typing import Any, Dict, Optional

from app.config import settings

logger = logging.getLogger(__name__)


class TraceSpan:
    def __init__(self, trace_id: str, span_id: str, name: str, kind: str = "INTERNAL"):
        self.trace_id = trace_id
        self.span_id = span_id
        self.name = name
        self.kind = kind
        self.parent_id: Optional[str] = None
        self.start_time: float = 0
        self.end_time: float = 0
        self.status: str = "OK"
        self.attributes: Dict[str, Any] = {}
        self.events: list[Dict[str, Any]] = []

    @property
    def duration_ms(self) -> float:
        return (self.end_time - self.start_time) * 1000

    def set_attribute(self, key: str, value: Any):
        self.attributes[key] = value

    def add_event(self, name: str, attributes: Optional[Dict[str, Any]] = None):
        self.events.append({
            "name": name,
            "timestamp": time.time(),
            "attributes": attributes or {},
        })

    def to_dict(self) -> Dict[str, Any]:
        return {
            "traceId": self.trace_id,
            "spanId": self.span_id,
            "parentSpanId": self.parent_id,
            "name": self.name,
            "kind": self.kind,
            "startTime": self.start_time,
            "endTime": self.end_time,
            "durationMs": round(self.duration_ms, 2),
            "status": self.status,
            "attributes": self.attributes,
            "events": self.events,
        }


class AgentTracer:
    MAX_TRACES = 500

    def __init__(self):
        self._traces: Dict[str, list[TraceSpan]] = {}
        self._active_spans: Dict[str, TraceSpan] = {}
        self._langsmith_enabled = bool(os.getenv("LANGCHAIN_API_KEY"))

    def _trim_traces(self):
        if len(self._traces) > self.MAX_TRACES:
            oldest_keys = list(self._traces.keys())[:len(self._traces) - self.MAX_TRACES]
            for k in oldest_keys:
                del self._traces[k]

    def create_trace(self, trace_id: Optional[str] = None) -> str:
        tid = trace_id or f"trace-{uuid.uuid4().hex[:16]}"
        self._traces[tid] = []
        self._trim_traces()
        return tid

    def start_span(
        self,
        trace_id: str,
        name: str,
        kind: str = "INTERNAL",
        parent_span_id: Optional[str] = None,
    ) -> TraceSpan:
        span = TraceSpan(
            trace_id=trace_id,
            span_id=f"span-{uuid.uuid4().hex[:12]}",
            name=name,
            kind=kind,
        )
        span.parent_id = parent_span_id
        span.start_time = time.time()

        self._active_spans[span.span_id] = span
        if trace_id in self._traces:
            self._traces[trace_id].append(span)

        logger.debug(f"[Trace] Started span: {name} (trace={trace_id})")
        return span

    def end_span(self, span: TraceSpan, status: str = "OK"):
        span.end_time = time.time()
        span.status = status
        self._active_spans.pop(span.span_id, None)
        logger.debug(
            f"[Trace] Ended span: {span.name} "
            f"duration={span.duration_ms:.1f}ms status={status}"
        )

    def get_trace(self, trace_id: str) -> list[Dict[str, Any]]:
        spans = self._traces.get(trace_id, [])
        return [s.to_dict() for s in spans]

    def get_trace_summary(self, trace_id: str) -> Dict[str, Any]:
        spans = self._traces.get(trace_id, [])
        if not spans:
            return {"traceId": trace_id, "spans": 0}

        total_duration = max((s.end_time for s in spans if s.end_time), default=0) - \
                         min((s.start_time for s in spans), default=0)

        agent_steps = []
        for s in spans:
            if s.kind == "AGENT":
                agent_steps.append({
                    "name": s.name,
                    "durationMs": round(s.duration_ms, 2),
                    "status": s.status,
                    "toolCalls": s.attributes.get("tool_calls", 0),
                })

        return {
            "traceId": trace_id,
            "totalDurationMs": round(total_duration * 1000, 2),
            "totalSpans": len(spans),
            "agentSteps": agent_steps,
            "tokenUsage": {
                "total": sum(s.attributes.get("token_usage", 0) for s in spans),
                "prompt": sum(s.attributes.get("prompt_tokens", 0) for s in spans),
                "completion": sum(s.attributes.get("completion_tokens", 0) for s in spans),
            },
        }

    @asynccontextmanager
    async def trace_agent_step(self, trace_id: str, step_name: str, request_id: str = ""):
        span = self.start_span(trace_id, step_name, kind="AGENT")
        span.set_attribute("request_id", request_id)
        span.set_attribute("agent.step", step_name)
        try:
            yield span
            self.end_span(span, "OK")
        except Exception as e:
            span.set_attribute("error", str(e))
            span.add_event("exception", {"exception.message": str(e)})
            self.end_span(span, "ERROR")
            raise

    @asynccontextmanager
    async def trace_tool_call(self, trace_id: str, tool_name: str, parent_span_id: Optional[str] = None):
        span = self.start_span(trace_id, f"tool:{tool_name}", kind="CLIENT", parent_span_id=parent_span_id)
        span.set_attribute("tool.name", tool_name)
        try:
            yield span
            self.end_span(span, "OK")
        except Exception as e:
            span.set_attribute("error", str(e))
            self.end_span(span, "ERROR")
            raise


tracer = AgentTracer()
