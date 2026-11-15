import asyncio
import logging
from typing import Any, Literal

from langgraph.graph import END, StateGraph
from langgraph.checkpoint.memory import MemorySaver

from app.agents.state import DiagnosisState, create_initial_state
from app.agents.triage import triage_node
from app.agents.analysis import analysis_node
from app.agents.reflection import reflection_node
from app.agents.debate import debate_node
from app.agents.explanation import explanation_node
from app.agents.review import review_node
from app.agents.followup import followup_node
from app.agents.redis_checkpointer import RedisCheckpointer
from app.tracing.tracer import tracer
from app.schemas import AgentStatus, AgentStep
from app.config import settings

logger = logging.getLogger(__name__)

# Per-step timeout configuration (seconds)
_STEP_TIMEOUTS = {
    "triage": settings.STEP_TIMEOUT_SECONDS,
    "analysis": settings.ANALYSIS_STEP_TIMEOUT_SECONDS,
    "reflection": settings.STEP_TIMEOUT_SECONDS,
    "debate": settings.STEP_TIMEOUT_SECONDS,
    "explanation": settings.STEP_TIMEOUT_SECONDS,
    "review": settings.STEP_TIMEOUT_SECONDS,
    "followup": settings.STEP_TIMEOUT_SECONDS,
}


def _with_timeout(node_func, step_name: str):
    """Wrap an agent node with per-step timeout protection and OpenTelemetry tracing."""
    timeout = _STEP_TIMEOUTS.get(step_name, settings.STEP_TIMEOUT_SECONDS)

    async def wrapped(state: DiagnosisState) -> dict:
        from app.telemetry import get_tracer
        _tracer = get_tracer()

        with _tracer.start_as_current_span(f"agent.{step_name}", attributes={
            "agent.step": step_name,
            "patient.id": state.get("patient_id", ""),
            "request.id": state.get("request_id", ""),
        }) as span:
            try:
                result = await asyncio.wait_for(node_func(state), timeout=timeout)
                span.set_attribute("agent.status", result.get("status", "unknown"))
                return result
            except asyncio.TimeoutError:
                logger.error(f"[Workflow] Step '{step_name}' timed out after {timeout}s for request {state.get('request_id')}")
                span.set_attribute("error", True)
                span.set_attribute("error.message", f"Step '{step_name}' timed out after {timeout}s")
                return {
                    "status": AgentStatus.FAILED,
                    "error": f"Step '{step_name}' timed out after {timeout}s",
                }

    wrapped.__name__ = step_name
    return wrapped


def should_continue_after_triage(state: DiagnosisState) -> Literal["analysis", "__end__"]:
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    return "analysis"


def should_continue_after_analysis(state: DiagnosisState) -> Literal["reflection", "__end__"]:
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    return "reflection"


def should_continue_after_reflection(state: DiagnosisState) -> Literal["debate", "analysis", "__end__"]:
    """Route based on reflection verdict: retry analysis or proceed to debate."""
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    if state.get("reflection_passed") is False:
        return "analysis"  # Retry analysis with feedback
    return "debate"


def should_continue_after_debate(state: DiagnosisState) -> Literal["explanation", "__end__"]:
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    return "explanation"


def should_continue_after_explanation(state: DiagnosisState) -> Literal["review", "__end__"]:
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    return "review"


def should_continue_after_review(state: DiagnosisState) -> Literal["followup", "__end__", "wait_human"]:
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    if state.get("status") == AgentStatus.WAITING_HUMAN:
        # 低置信度案例：路由到 wait_human，由 interrupt_before=["wait_human"] 挂起等待医生裁决
        return "wait_human"
    # 无论是否等待人工审核，都必须生成随访计划（挂起案例在医生裁决后同样生成）
    return "followup"


def should_continue_after_wait_human(state: DiagnosisState) -> Literal["followup", "__end__"]:
    """After human review, always proceed to follow-up."""
    if state.get("status") == AgentStatus.FAILED:
        return "__end__"
    return "followup"


def wait_human_node(state: DiagnosisState) -> dict:
    logger.info(f"[Workflow] Human review completed for request {state['request_id']}, approved={state.get('review_approved')}")
    return {
        "status": AgentStatus.RUNNING if state.get("review_approved") else AgentStatus.COMPLETED,
        "current_step": AgentStep.FOLLOWUP if state.get("review_approved") else AgentStep.REVIEW,
    }


def build_diagnosis_graph() -> StateGraph:
    graph = StateGraph(DiagnosisState)

    graph.add_node("triage", _with_timeout(triage_node, "triage"))
    graph.add_node("analysis", _with_timeout(analysis_node, "analysis"))
    graph.add_node("reflection", _with_timeout(reflection_node, "reflection"))
    graph.add_node("debate", _with_timeout(debate_node, "debate"))
    graph.add_node("explanation", _with_timeout(explanation_node, "explanation"))
    graph.add_node("review", _with_timeout(review_node, "review"))
    graph.add_node("followup", _with_timeout(followup_node, "followup"))
    graph.add_node("wait_human", wait_human_node)

    graph.set_entry_point("triage")

    graph.add_conditional_edges("triage", should_continue_after_triage)
    graph.add_conditional_edges("analysis", should_continue_after_analysis)
    graph.add_conditional_edges("reflection", should_continue_after_reflection)
    graph.add_conditional_edges("debate", should_continue_after_debate)
    graph.add_conditional_edges("explanation", should_continue_after_explanation)
    graph.add_conditional_edges("review", should_continue_after_review)

    graph.add_edge("followup", END)
    graph.add_conditional_edges("wait_human", should_continue_after_wait_human)

    return graph


class DiagnosisWorkflow:
    def __init__(self):
        self.graph = build_diagnosis_graph()
        try:
            self.checkpointer = RedisCheckpointer()
            logger.info("Using Redis checkpointer for horizontal scaling")
        except Exception:
            self.checkpointer = MemorySaver()
            logger.warning("Redis unavailable, falling back to MemorySaver (single-instance only)")

        self.app = self.graph.compile(
            checkpointer=self.checkpointer,
            interrupt_before=["wait_human"],
        )

    async def run(
        self,
        session_id: str,
        request_id: str,
        patient_id: str,
        sampling_rate: int,
        signal: list[list[float]],
        metadata: dict[str, Any] | None = None,
        short_term_memory: list[dict[str, Any]] | None = None,
        long_term_memory_summary: str | None = None,
        existing_analysis: dict[str, Any] | None = None,
    ) -> DiagnosisState:
        trace_id = tracer.create_trace(session_id)

        initial_state = create_initial_state(
            session_id=session_id,
            request_id=request_id,
            patient_id=patient_id,
            sampling_rate=sampling_rate,
            signal=signal,
            metadata=metadata,
            short_term_memory=short_term_memory,
            long_term_memory_summary=long_term_memory_summary,
            existing_analysis=existing_analysis,
        )

        config = {"configurable": {"thread_id": session_id}}

        async with tracer.trace_agent_step(trace_id, "diagnosis_workflow", request_id):
            result = await self.app.ainvoke(initial_state, config=config)
            result["trace_id"] = trace_id

        await self._record_evaluation(result)

        return result

    async def run_stream(
        self,
        session_id: str,
        request_id: str,
        patient_id: str,
        sampling_rate: int,
        signal: list[list[float]],
        metadata: dict[str, Any] | None = None,
        short_term_memory: list[dict[str, Any]] | None = None,
        long_term_memory_summary: str | None = None,
        existing_analysis: dict[str, Any] | None = None,
    ):
        trace_id = tracer.create_trace(session_id)

        initial_state = create_initial_state(
            session_id=session_id,
            request_id=request_id,
            patient_id=patient_id,
            sampling_rate=sampling_rate,
            signal=signal,
            metadata=metadata,
            short_term_memory=short_term_memory,
            long_term_memory_summary=long_term_memory_summary,
            existing_analysis=existing_analysis,
        )

        config = {"configurable": {"thread_id": session_id}}

        async with tracer.trace_agent_step(trace_id, "diagnosis_workflow_stream", request_id):
            async for event in self.app.astream(initial_state, config=config, stream_mode="updates"):
                yield event

    async def resume_after_human_review(
        self,
        session_id: str,
        approved: bool,
        reviewer_comment: str = "",
        override_risk_level: str | None = None,
    ) -> DiagnosisState:
        config = {"configurable": {"thread_id": session_id}}

        current_state = await self.app.aget_state(config)

        if current_state.values.get("status") != AgentStatus.WAITING_HUMAN:
            raise ValueError(f"Session {session_id} is not waiting for human review")

        update = {
            "review_approved": approved,
            "review_reviewer_comment": reviewer_comment,
            "review_override_risk_level": override_risk_level,
            "review_requires_human": False,
            "status": AgentStatus.RUNNING if approved else AgentStatus.COMPLETED,
            "current_step": AgentStep.FOLLOWUP if approved else AgentStep.REVIEW,
        }

        await self.app.aupdate_state(config, update, as_node="wait_human")

        result = await self.app.ainvoke(None, config=config)
        return result

    async def get_session_state(self, session_id: str) -> DiagnosisState | None:
        config = {"configurable": {"thread_id": session_id}}
        current_state = await self.app.aget_state(config)
        if current_state.values:
            return current_state.values
        return None

    async def _record_evaluation(self, result: DiagnosisState):
        try:
            from app.evaluation.tracker import (
                evaluation_tracker,
                DiagnosisMetrics,
                PerformanceMetrics,
                CostMetrics,
            )

            await evaluation_tracker.record_diagnosis(DiagnosisMetrics(
                session_id=result.get("session_id", ""),
                request_id=result.get("request_id", ""),
                patient_id=result.get("patient_id", ""),
                predicted_class=result.get("analysis_predicted_class", "Unknown"),
                predicted_label=result.get("analysis_predicted_label", ""),
                confidence=result.get("analysis_confidence", 0),
                risk_level=result.get("analysis_risk_level", "LOW"),
                debate_outcome=result.get("debate_outcome"),
                graph_rag_used=result.get("debate_challenge") is not None,
            ))

            step_history = result.get("step_history", [])
            total_latency = 0
            step_latencies = {}
            tool_calls = 0
            react_iterations = 0

            for step in step_history:
                started = step.get("started_at", "")
                completed = step.get("completed_at", "")
                if started and completed:
                    from datetime import datetime
                    try:
                        start_dt = datetime.fromisoformat(started)
                        end_dt = datetime.fromisoformat(completed)
                        step_ms = (end_dt - start_dt).total_seconds() * 1000
                        step_name = step.get("step", "unknown")
                        step_latencies[step_name] = step_ms
                        total_latency += step_ms
                    except (ValueError, TypeError):
                        pass

                output = step.get("output_data", {})
                if isinstance(output, dict):
                    tool_calls += len(output.get("tool_calls", []))
                    react_iterations = max(react_iterations, output.get("react_iterations", 0))

            await evaluation_tracker.record_performance(PerformanceMetrics(
                session_id=result.get("session_id", ""),
                total_latency_ms=total_latency,
                triage_latency_ms=step_latencies.get("triage", 0),
                analysis_latency_ms=step_latencies.get("analysis", 0),
                debate_latency_ms=step_latencies.get("debate", 0),
                explanation_latency_ms=step_latencies.get("explanation", 0),
                review_latency_ms=step_latencies.get("review", 0),
                followup_latency_ms=step_latencies.get("followup", 0),
                react_iterations=react_iterations,
                tool_calls_count=tool_calls,
            ))

            await evaluation_tracker.record_cost(CostMetrics(
                session_id=result.get("session_id", ""),
                llm_calls=react_iterations + (2 if result.get("debate_outcome") else 0),
                total_input_tokens=result.get("token_usage", {}).get("input_tokens", 0),
                total_output_tokens=result.get("token_usage", {}).get("output_tokens", 0),
                estimated_cost_usd=self._estimate_cost(result.get("token_usage", {})),
                model_name=settings.LLM_MODEL,
            ))

        except Exception as e:
            logger.debug(f"Evaluation recording failed: {e}")

    @staticmethod
    def _estimate_cost(token_usage: dict) -> float:
        """Estimate cost based on real token usage (GPT-4o pricing)."""
        input_tokens = token_usage.get("input_tokens", 0)
        output_tokens = token_usage.get("output_tokens", 0)
        # GPT-4o pricing: $2.5/1M input, $10/1M output
        return (input_tokens * 2.5 / 1_000_000) + (output_tokens * 10 / 1_000_000)


workflow = DiagnosisWorkflow()
