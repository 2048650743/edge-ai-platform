import logging
from typing import Optional

import httpx

from app.config import settings

logger = logging.getLogger(__name__)

_shared_client: Optional[httpx.AsyncClient] = None


async def get_http_client() -> httpx.AsyncClient:
    global _shared_client
    if _shared_client is None or _shared_client.is_closed:
        _shared_client = httpx.AsyncClient(
            timeout=httpx.Timeout(
                connect=5.0,
                read=60.0,
                write=10.0,
                pool=5.0,
            ),
            limits=httpx.Limits(
                max_connections=200,
                max_keepalive_connections=50,
                keepalive_expiry=30,
            ),
            # 所有经共享 client 的出站调用（saga、tools 等）默认携带服务间内部令牌
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        )
        logger.info("Shared httpx client created: max_connections=200, keepalive=50")
    return _shared_client


async def close_http_client():
    global _shared_client
    if _shared_client and not _shared_client.is_closed:
        await _shared_client.aclose()
        _shared_client = None
        logger.info("Shared httpx client closed")
