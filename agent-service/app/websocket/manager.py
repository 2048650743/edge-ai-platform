import logging
import json
import asyncio
from typing import Dict, Set, Any
from collections import defaultdict
import hashlib

from fastapi import WebSocket

logger = logging.getLogger(__name__)

_LOCK_STRIPES = 64


def _stripe_key(key: str) -> int:
    h = hashlib.sha256(key.encode()).hexdigest()
    return int(h, 16) % _LOCK_STRIPES


class ConnectionManager:
    def __init__(self):
        self._connections: Dict[str, Set[WebSocket]] = defaultdict(set)
        self._session_connections: Dict[str, Set[WebSocket]] = defaultdict(set)
        self._stripes: list[asyncio.Lock] = [asyncio.Lock() for _ in range(_LOCK_STRIPES)]

    def _get_lock(self, key: str) -> asyncio.Lock:
        return self._stripes[_stripe_key(key)]

    async def connect(self, websocket: WebSocket, user_id: str):
        await websocket.accept()
        async with self._get_lock(f"user:{user_id}"):
            self._connections[user_id].add(websocket)
        logger.info(f"WebSocket connected: user={user_id}, total={len(self._connections[user_id])}")

    async def disconnect(self, websocket: WebSocket, user_id: str):
        async with self._get_lock(f"user:{user_id}"):
            self._connections[user_id].discard(websocket)
            if not self._connections[user_id]:
                del self._connections[user_id]
        logger.info(f"WebSocket disconnected: user={user_id}")

    async def subscribe_session(self, websocket: WebSocket, session_id: str):
        async with self._get_lock(f"session:{session_id}"):
            self._session_connections[session_id].add(websocket)
        logger.info(f"WebSocket subscribed to session: {session_id}")

    async def unsubscribe_session(self, websocket: WebSocket, session_id: str):
        async with self._get_lock(f"session:{session_id}"):
            self._session_connections[session_id].discard(websocket)
            if not self._session_connections[session_id]:
                del self._session_connections[session_id]

    async def broadcast_to_session(self, session_id: str, event_type: str, data: Any):
        message = json.dumps({
            "type": event_type,
            "sessionId": session_id,
            "data": data,
        }, ensure_ascii=False, default=str)

        async with self._get_lock(f"session:{session_id}"):
            connections = list(self._session_connections.get(session_id, set()))

        disconnected = []
        for ws in connections:
            try:
                await ws.send_text(message)
            except Exception:
                disconnected.append(ws)

        if disconnected:
            async with self._get_lock(f"session:{session_id}"):
                for ws in disconnected:
                    self._session_connections[session_id].discard(ws)

    async def send_to_user(self, user_id: str, event_type: str, data: Any):
        message = json.dumps({
            "type": event_type,
            "data": data,
        }, ensure_ascii=False, default=str)

        async with self._get_lock(f"user:{user_id}"):
            connections = list(self._connections.get(user_id, set()))

        disconnected = []
        for ws in connections:
            try:
                await ws.send_text(message)
            except Exception:
                disconnected.append(ws)

        if disconnected:
            async with self._get_lock(f"user:{user_id}"):
                for ws in disconnected:
                    self._connections[user_id].discard(ws)

    async def broadcast_agent_step(
        self,
        session_id: str,
        step: str,
        status: str,
        data: Any = None,
        error: str | None = None,
    ):
        event = {
            "step": step,
            "status": status,
            "sessionId": session_id,
            "data": data,
            "error": error,
        }
        await self.broadcast_to_session(session_id, "agent_step", event)

    async def broadcast_review_required(self, session_id: str, review_data: Any):
        await self.broadcast_to_session(session_id, "review_required", review_data)

    @property
    def total_connections(self) -> int:
        return sum(len(conns) for conns in self._connections.values())

    @property
    def total_sessions(self) -> int:
        return len(self._session_connections)


ws_manager = ConnectionManager()
