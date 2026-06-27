import json
import logging
import time
from typing import Callable

from fastapi import Request, Response
from starlette.middleware.base import BaseHTTPMiddleware, RequestResponseEndpoint
from starlette.responses import JSONResponse

from app.middleware.rate_limiter import rate_limiter, sliding_limiter, circuit_breaker
from app.middleware.degradation import degradation, RateLimitExceededError, ServiceUnavailableError

logger = logging.getLogger(__name__)


class ConcurrencyControlMiddleware(BaseHTTPMiddleware):
    async def dispatch(self, request: Request, call_next: RequestResponseEndpoint) -> Response:
        if request.url.path in ("/health", "/docs", "/openapi.json", "/redoc"):
            return await call_next(request)

        client_id = self._resolve_client_id(request)

        if not await rate_limiter.is_allowed(f"token:{client_id}"):
            logger.warning(f"Token bucket rate limit exceeded: {client_id} path={request.url.path}")
            return JSONResponse(
                status_code=429,
                content={"detail": "Too many requests. Please try again later.", "retry_after": 5},
                headers={"Retry-After": "5", "X-RateLimit-Policy": "token-bucket"},
            )

        if not await sliding_limiter.is_allowed(f"sliding:{client_id}"):
            logger.warning(f"Sliding window rate limit exceeded: {client_id} path={request.url.path}")
            return JSONResponse(
                status_code=429,
                content={"detail": "Request frequency too high.", "retry_after": 60},
                headers={"Retry-After": "60", "X-RateLimit-Policy": "sliding-window"},
            )

        downstream = self._resolve_downstream(request.url.path)
        if downstream and not await circuit_breaker.is_available(downstream):
            logger.warning(f"Circuit breaker OPEN for {downstream}, path={request.url.path}")
            return JSONResponse(
                status_code=503,
                content={
                    "detail": f"Service {downstream} is temporarily unavailable. Please try again later.",
                    "circuit_state": "open",
                },
                headers={"X-Circuit-Breaker": f"{downstream}:open", "Retry-After": "30"},
            )

        start_time = time.time()
        try:
            response = await call_next(request)
            elapsed_ms = (time.time() - start_time) * 1000

            if downstream:
                if response.status_code >= 500:
                    await circuit_breaker.record_failure(downstream)
                else:
                    await circuit_breaker.record_success(downstream)

            response.headers["X-Response-Time-Ms"] = f"{elapsed_ms:.1f}"
            response.headers["X-RateLimit-Remaining"] = "ok"

            return response

        except Exception as e:
            elapsed_ms = (time.time() - start_time) * 1000
            if downstream:
                await circuit_breaker.record_failure(downstream)
            logger.error(f"Request failed after {elapsed_ms:.1f}ms: {e}")
            raise

    def _resolve_client_id(self, request: Request) -> str:
        auth_header = request.headers.get("Authorization", "")
        if auth_header.startswith("Bearer "):
            return f"user:{auth_header[7:20]}"
        x_forwarded = request.headers.get("X-Forwarded-For", "")
        if x_forwarded:
            return f"ip:{x_forwarded.split(',')[0].strip()}"
        client_host = request.client.host if request.client else "unknown"
        return f"ip:{client_host}"

    def _resolve_downstream(self, path: str) -> str | None:
        if path.startswith("/v1/diagnosis"):
            return "agent-workflow"
        if path.startswith("/v1/memory"):
            return "memory-service"
        if path.startswith("/v1/traces"):
            return "tracing-service"
        if path.startswith("/mcp"):
            return "mcp-server"
        return None


class GracefulShutdownMiddleware(BaseHTTPMiddleware):
    def __init__(self, app, **kwargs):
        super().__init__(app, **kwargs)
        self._shutting_down = False

    def mark_shutting_down(self):
        self._shutting_down = True

    async def dispatch(self, request: Request, call_next: RequestResponseEndpoint) -> Response:
        if self._shutting_down:
            return JSONResponse(
                status_code=503,
                content={"detail": "Server is shutting down. Please retry."},
                headers={"Connection": "close", "Retry-After": "5"},
            )
        return await call_next(request)
