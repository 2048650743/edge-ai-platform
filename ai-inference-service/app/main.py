from contextlib import asynccontextmanager
from fastapi import FastAPI

from app.schemas import HealthResponse, InferenceRequest, InferenceResponse
from app.service import InferenceService
from app.nacos_client import NacosClient
from app.telemetry import setup_telemetry, instrument_app, shutdown_telemetry
import os

nacos_client = NacosClient()


@asynccontextmanager
async def lifespan(app: FastAPI):
    nacos_client.register()
    yield
    nacos_client.deregister()
    shutdown_telemetry()


app = FastAPI(
    title="FHGNet Edge Inference Service",
    version="1.0.0",
    lifespan=lifespan,
)

# Instrument after app creation, before startup
if os.getenv("OTEL_ENABLED", "true").lower() == "true":
    setup_telemetry()
    instrument_app(app)
service = InferenceService()


@app.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    return HealthResponse(
        status="ok",
        model_loaded=service.model_loaded,
        model_version=service.model_version,
    )


@app.post("/v1/inference/ecg", response_model=InferenceResponse)
def ecg_inference(request: InferenceRequest) -> InferenceResponse:
    return service.run(request)
