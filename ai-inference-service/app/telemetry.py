"""OpenTelemetry configuration for ai-inference-service."""

import logging
import os
from typing import Optional

from opentelemetry import trace
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor
from opentelemetry.sdk.resources import Resource, SERVICE_NAME, SERVICE_VERSION
from opentelemetry.exporter.otlp.proto.grpc.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.sdk.trace.sampling import TraceIdRatioBased

logger = logging.getLogger(__name__)

_tracer_provider: Optional[TracerProvider] = None


def setup_telemetry(service_name: str = "ai-inference-service") -> TracerProvider:
    global _tracer_provider
    if _tracer_provider is not None:
        return _tracer_provider

    endpoint = os.getenv("OTEL_EXPORTER_OTLP_ENDPOINT", "http://otel-collector:4317")
    sampling_rate = float(os.getenv("OTEL_SAMPLING_RATE", "1.0"))

    resource = Resource.create({
        SERVICE_NAME: service_name,
        SERVICE_VERSION: "1.0.0",
        "service.namespace": "edge-ai-platform",
    })

    _tracer_provider = TracerProvider(
        resource=resource,
        sampler=TraceIdRatioBased(rate=sampling_rate),
    )

    _tracer_provider.add_span_processor(
        BatchSpanProcessor(OTLPSpanExporter(endpoint=endpoint, insecure=True))
    )

    trace.set_tracer_provider(_tracer_provider)
    logger.info(f"OpenTelemetry initialized: service={service_name}, endpoint={endpoint}")
    return _tracer_provider


def instrument_app(app) -> None:
    FastAPIInstrumentor.instrument_app(app)
    logger.info("Auto-instrumentation enabled: FastAPI")


def shutdown_telemetry() -> None:
    global _tracer_provider
    if _tracer_provider:
        _tracer_provider.shutdown()
        _tracer_provider = None
