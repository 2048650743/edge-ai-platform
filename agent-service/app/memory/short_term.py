import json
import logging
from typing import Any, Dict, List, Optional

import redis.asyncio as redis

from app.config import settings
from app.redis_pool import get_shared_redis

logger = logging.getLogger(__name__)


async def get_redis() -> redis.Redis:
    return await get_shared_redis()


class ShortTermMemory:
    def __init__(self, window_size: int = None):
        self.window_size = window_size or settings.MEMORY_SHORT_TERM_WINDOW

    async def get_conversation_history(self, patient_id: str) -> List[Dict[str, Any]]:
        r = await get_redis()
        key = f"memory:short:patient:{patient_id}"
        data = await r.lrange(key, 0, -1)
        messages = []
        for item in data:
            try:
                messages.append(json.loads(item))
            except json.JSONDecodeError:
                continue
        return messages[-self.window_size:]

    async def add_message(
        self,
        patient_id: str,
        role: str,
        content: str,
        metadata: Optional[Dict[str, Any]] = None,
    ) -> None:
        r = await get_redis()
        key = f"memory:short:patient:{patient_id}"
        message = {
            "role": role,
            "content": content,
            "metadata": metadata or {},
        }
        await r.rpush(key, json.dumps(message, ensure_ascii=False))
        await r.ltrim(key, -self.window_size, -1)
        await r.expire(key, settings.MEMORY_LONG_TERM_TTL)

    async def add_diagnosis_record(
        self,
        patient_id: str,
        request_id: str,
        predicted_class: str,
        confidence: float,
        risk_level: str,
    ) -> None:
        r = await get_redis()
        key = f"memory:short:patient:{patient_id}:diagnoses"
        record = {
            "request_id": request_id,
            "predicted_class": predicted_class,
            "confidence": confidence,
            "risk_level": risk_level,
        }
        await r.rpush(key, json.dumps(record, ensure_ascii=False))
        await r.ltrim(key, -self.window_size, -1)
        await r.expire(key, settings.MEMORY_LONG_TERM_TTL)

    async def get_recent_diagnoses(self, patient_id: str) -> List[Dict[str, Any]]:
        r = await get_redis()
        key = f"memory:short:patient:{patient_id}:diagnoses"
        data = await r.lrange(key, 0, -1)
        records = []
        for item in data:
            try:
                records.append(json.loads(item))
            except json.JSONDecodeError:
                continue
        return records[-self.window_size:]

    async def get_context_for_agent(self, patient_id: str) -> List[Dict[str, Any]]:
        history = await self.get_conversation_history(patient_id)
        return history

    async def clear(self, patient_id: str) -> None:
        r = await get_redis()
        keys = await r.keys(f"memory:short:patient:{patient_id}*")
        if keys:
            await r.delete(*keys)
