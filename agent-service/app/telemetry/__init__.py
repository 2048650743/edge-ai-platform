"""OpenTelemetry configuration for distributed tracing across microservices.

Exports traces to OTLP collector (Jaeger) via gRPC.
Integrates with the existing AgentTracer for unified observability.
"""

import logging
from typing import Optional

from opentelemetry import trace, context, baggage
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor
from opentelemetry.sdk.resources import Resource, SERVICE_NAME, SERVICE_VERSION, DEPLOYMENT_ENVIRONMENT
from opentelemetry.exporter.otlp.proto.grpc.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.instrumentation.httpx import HTTPXClientInstrumentor
from opentelemetry.instrumentation.redis import RedisInstrumentor
from opentelemetry.instrumentation.asyncio import AsyncioInstrumentor
from opentelemetry.sdk.trace.sampling import TraceIdRatioBased
from opentelemetry.propagate import inject, extract

from app.config import settings

logger = logging.getLogger(__name__)

_tracer_provider: Optional[TracerProvider] = None


def setup_telemetry(service_name: str = "agent-service") -> TracerProvider:
    """Initialize OpenTelemetry tracing pipeline.

    Architecture:
        FastAPI/HTTPX/Redis auto-instrumentation
                │
                ▼
        TracerProvider (with TraceIdRatio sampler)
                │
                ▼
        BatchSpanProcessor (async batching for performance)
                │
                ▼
        OTLPSpanExporter (gRPC → OTel Collector → Jaeger)
    """
    global _tracer_provider
    if _tracer_provider is not None:
        return _tracer_provider

    resource = Resource.create({
        SERVICE_NAME: service_name,
        SERVICE_VERSION: "1.0.0",
        DEPLOYMENT_ENVIRONMENT: settings.ENVIRONMENT if hasattr(settings, "ENVIRONMENT") else "development",
        "service.namespace": "edge-ai-platform",
        "service.instance.id": f"{settings.SERVICE_NAME}-{settings.SERVICE_PORT}",
    })

    # Sample 100% in dev, configurable in production
    sampler = TraceIdRatioBased(rate=settings.OTEL_SAMPLING_RATE)

    _tracer_provider = TracerProvider(resource=resource, sampler=sampler)

    # Export to OTel Collector via gRPC
    otlp_exporter = OTLPSpanExporter(
        endpoint=settings.OTEL_EXPORTER_OTLP_ENDPOINT,
        insecure=True,
    )
    _tracer_provider.add_span_processor(BatchSpanProcessor(otlp_exporter))

    trace.set_tracer_provider(_tracer_provider)

    logger.info(
        f"OpenTelemetry initialized: service={service_name}, "
        f"endpoint={settings.OTEL_EXPORTER_OTLP_ENDPOINT}, "
        f"sampling_rate={settings.OTEL_SAMPLING_RATE}"
    )

    return _tracer_provider


def instrument_app(app) -> None:
    """Auto-instrument FastAPI app and dependencies."""
    FastAPIInstrumentor.instrument_app(app)
    HTTPXClientInstrumentor().instrument()
    RedisInstrumentor().instrument()
    AsyncioInstrumentor().instrument()
    logger.info("Auto-instrumentation enabled: FastAPI, HTTPX, Redis, Asyncio")


def shutdown_telemetry() -> None:
    """Gracefully shutdown tracer provider, flushing pending spans."""
    global _tracer_provider
    if _tracer_provider:
        _tracer_provider.shutdown()
        _tracer_provider = None
        logger.info("OpenTelemetry shutdown complete")


def get_tracer(name: str = "agent-service"):
    """Get a tracer for manual span creation."""
    return trace.get_tracer(name, "1.0.0")


def inject_trace_context(headers: dict) -> dict:
    """Inject current trace context into HTTP headers for cross-service propagation.

    Usage:
        headers = inject_trace_context({"Content-Type": "application/json"})
        async with httpx.AsyncClient() as client:
            await client.post(url, headers=headers, ...)
    """
    inject(headers)
    return headers


def extract_trace_context(headers: dict) -> Optional[context.Context]:
    """Extract trace context from incoming HTTP headers."""
    return extract(headers)
