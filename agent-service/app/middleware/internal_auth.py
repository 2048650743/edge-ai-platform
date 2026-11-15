"""入站内部令牌校验中间件（纯 ASGI）。

安全背景：外部请求经 Java 网关时，网关会剥离伪造的 X-Internal-Token /
X-Tenant-Id 头，并对 agent-service 路由注入可信的 X-Internal-Token
（见 api-gateway application.yml 的 default-filters 与 agent-service-route）。
本服务收到请求时校验该头与 settings.INTERNAL_TOKEN 匹配，不匹配返回 401。

实现为纯 ASGI middleware（而非 BaseHTTPMiddleware），原因：
- WebSocket 握手（/ws/agent/**）也会经过此处：HTTP 请求以 401 JSON 响应拒绝，
  WebSocket 连接在 accept 之前发送 websocket.close（握手被拒绝，连接端收到 403）。
  BaseHTTPMiddleware 的 "return response" 写法对 WebSocket scope 不适用。
- 性能开销最小。

注意：网关的 agent-service-ws-route（lb:ws://agent-service，/ws/agent/**）目前
未配置 SetRequestHeader=X-Internal-Token 过滤器，经网关代理的 WS 连接会被本
中间件拒绝，需在网关侧为该路由补上与 HTTP 路由相同的注入过滤器。
"""

import logging
import secrets

from starlette.responses import JSONResponse

from app.config import settings

logger = logging.getLogger(__name__)

# 无需鉴权的路径：健康检查、API 文档、指标、MCP SSE 端点（/mcp/sse、/mcp/messages 挂载在本 app）
EXEMPT_PATHS = frozenset({
    "/health",
    "/health/live",
    "/health/ready",
    "/docs",
    "/redoc",
    "/openapi.json",
    "/metrics",
})
EXEMPT_PREFIXES = ("/mcp/",)


class InternalTokenMiddleware:
    """校验入站请求头 X-Internal-Token 与 settings.INTERNAL_TOKEN 匹配。"""

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] not in ("http", "websocket"):
            await self.app(scope, receive, send)
            return

        path = scope.get("path", "")
        if path in EXEMPT_PATHS or path.startswith(EXEMPT_PREFIXES):
            await self.app(scope, receive, send)
            return

        token = _get_header(scope, b"x-internal-token")
        if token is not None and secrets.compare_digest(
            token, settings.INTERNAL_TOKEN.encode("utf-8")
        ):
            await self.app(scope, receive, send)
            return

        logger.warning(
            "Rejected %s request with missing/invalid X-Internal-Token: path=%s",
            scope["type"], path,
        )
        if scope["type"] == "websocket":
            # 握手阶段直接关闭（服务端表现为拒绝连接/403），不能在此返回 HTTP 响应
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


def _get_header(scope, name: bytes):
    for key, value in scope.get("headers") or []:
        if key.lower() == name:
            return value
    return None
