from contextlib import asynccontextmanager
from fastapi import FastAPI
from starlette.responses import JSONResponse

from app.schemas import HealthResponse, InferenceRequest, InferenceResponse
from app.service import InferenceService
from app.nacos_client import NacosClient
from app.telemetry import setup_telemetry, instrument_app, shutdown_telemetry
import logging
import os
import secrets

logger = logging.getLogger(__name__)

# 服务间内部令牌：入站请求校验（与网关/agent-service 注入值一致，见 docker-compose INTERNAL_TOKEN）
_INTERNAL_TOKEN = os.getenv("INTERNAL_TOKEN", "dev-internal-token-2026").encode("utf-8")

# 无需鉴权的路径：健康检查、API 文档、指标
_EXEMPT_PATHS = frozenset({
    "/health",
    "/health/live",
    "/health/ready",
    "/docs",
    "/redoc",
    "/openapi.json",
    "/metrics",
})


class InternalTokenMiddleware:
    """入站内部令牌校验（纯 ASGI）：校验 X-Internal-Token 与 INTERNAL_TOKEN 匹配。

    外部请求经 Java 网关时已剥离伪造的 X-Internal-Token 头；可信调用方
    （case-service Feign、agent-service）会携带注入的令牌。不匹配返回 401。
    纯 ASGI 实现同时覆盖 HTTP 与 WebSocket scope（本服务当前仅有 HTTP 路由）。
    """

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] not in ("http", "websocket"):
            await self.app(scope, receive, send)
            return

        path = scope.get("path", "")
        if path in _EXEMPT_PATHS:
            await self.app(scope, receive, send)
            return

        token = None
        for key, value in scope.get("headers") or []:
            if key.lower() == b"x-internal-token":
                token = value
                break

        if token is not None and secrets.compare_digest(token, _INTERNAL_TOKEN):
            await self.app(scope, receive, send)
            return

        logger.warning(
            "Rejected %s request with missing/invalid X-Internal-Token: path=%s",
            scope["type"], path,
        )
        if scope["type"] == "websocket":
            await send({
                "type": "websocket.close",
                "code": 1008,
                "reason": "Missing or invalid X-Internal-Token",
            })
        else:
            response = JSONResponse(
                status_code=401,
                content={"detail": "Unauthorized: missing or invalid X-Internal-Token"},
            )
            await response(scope, receive, send)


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

app.add_middleware(InternalTokenMiddleware)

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
