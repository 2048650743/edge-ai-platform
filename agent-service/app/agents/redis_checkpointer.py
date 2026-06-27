import json
import logging
from typing import Any, Optional

import redis.asyncio as redis

from langgraph.checkpoint.base import BaseCheckpointSaver, ChannelVersions, Checkpoint, CheckpointMetadata, PendingWrite
from langgraph.checkpoint.serde.jsonplus import JsonPlusSerializer

from app.config import settings
from app.redis_pool import get_shared_redis

logger = logging.getLogger(__name__)

serde = JsonPlusSerializer()


class RedisCheckpointer(BaseCheckpointSaver):
    def __init__(self, redis_url: str | None = None):
        super().__init__(serde=serde)
        self._redis_url = redis_url or settings.REDIS_URL
        self._redis: Optional[redis.Redis] = None

    async def _get_redis(self) -> redis.Redis:
        if self._redis is None:
            self._redis = await get_shared_redis()
            logger.info("Redis checkpointer initialized using shared pool")
        return self._redis

    def _make_key(self, thread_id: str, checkpoint_ns: str = "", checkpoint_id: str = "") -> str:
        if checkpoint_id:
            return f"lg:ckpt:{thread_id}:{checkpoint_ns}:{checkpoint_id}"
        return f"lg:ckpt:{thread_id}:{checkpoint_ns}:latest"

    def _make_writes_key(self, thread_id: str, checkpoint_ns: str, checkpoint_id: str, task_id: str) -> str:
        return f"lg:write:{thread_id}:{checkpoint_ns}:{checkpoint_id}:{task_id}"

    @staticmethod
    def _strip_large_fields(data: dict) -> dict:
        """Remove large fields like signal data from checkpoint to avoid Redis memory bloat."""
        if not isinstance(data, dict):
            return data
        stripped = {}
        for k, v in data.items():
            if k == "signal" and isinstance(v, list) and len(v) > 100:
                stripped[k] = f"<stripped: {len(v)} samples>"
            elif k == "messages" and isinstance(v, list) and len(v) > 20:
                stripped[k] = v[-20:]
            else:
                stripped[k] = v
        return stripped

    async def aget_tuple(self, config: dict) -> Optional[Any]:
        from langgraph.checkpoint.base import CheckpointTuple

        r = await self._get_redis()
        thread_id = config["configurable"]["thread_id"]
        checkpoint_ns = config["configurable"].get("checkpoint_ns", "")
        checkpoint_id = config["configurable"].get("checkpoint_id")

        if checkpoint_id:
            key = self._make_key(thread_id, checkpoint_ns, checkpoint_id)
        else:
            key = self._make_key(thread_id, checkpoint_ns)

        data = await r.get(key)
        if data is None:
            return None

        try:
            stored = json.loads(data)
        except (json.JSONDecodeError, TypeError):
            return None

        checkpoint_data = stored.get("checkpoint")
        metadata_data = stored.get("metadata", {})
        parent_checkpoint_id = stored.get("parent_checkpoint_id")

        checkpoint = None
        if checkpoint_data:
            checkpoint = Checkpoint(**checkpoint_data)

        metadata = CheckpointMetadata(**metadata_data) if metadata_data else CheckpointMetadata()

        pending_writes = []
        if checkpoint_id:
            writes_key_prefix = f"lg:write:{thread_id}:{checkpoint_ns}:{checkpoint_id}:"
            writes_key = f"lg:write:idx:{thread_id}:{checkpoint_ns}:{checkpoint_id}"
            task_ids_raw = await r.get(writes_key)
            if task_ids_raw:
                try:
                    task_ids = json.loads(task_ids_raw)
                    for tid in task_ids:
                        wkey = f"{writes_key_prefix}{tid}"
                        wdata = await r.get(wkey)
                        if wdata:
                            try:
                                writes_entry = json.loads(wdata)
                                pending_writes.append((
                                    writes_entry["task_id"],
                                    writes_entry["channel"],
                                    writes_entry["value"],
                                ))
                            except (json.JSONDecodeError, TypeError):
                                pass
                except (json.JSONDecodeError, TypeError):
                    pass

        config["configurable"]["checkpoint_id"] = checkpoint_id or stored.get("checkpoint_id")

        return CheckpointTuple(
            config=config,
            checkpoint=checkpoint,
            metadata=metadata,
            parent_config={
                "configurable": {
                    "thread_id": thread_id,
                    "checkpoint_ns": checkpoint_ns,
                    "checkpoint_id": parent_checkpoint_id,
                }
            } if parent_checkpoint_id else None,
            pending_writes=pending_writes,
        )

    async def aput(
        self,
        config: dict,
        checkpoint: Checkpoint,
        metadata: CheckpointMetadata,
        new_versions: ChannelVersions,
    ) -> dict:
        r = await self._get_redis()
        thread_id = config["configurable"]["thread_id"]
        checkpoint_ns = config["configurable"].get("checkpoint_ns", "")

        checkpoint_id = checkpoint.get("id", "") if isinstance(checkpoint, dict) else getattr(checkpoint, "id", str(id(checkpoint)))

        parent_checkpoint_id = config["configurable"].get("checkpoint_id")

        stored = {
            "checkpoint_id": checkpoint_id,
            "checkpoint": self._strip_large_fields(checkpoint if isinstance(checkpoint, dict) else vars(checkpoint)),
            "metadata": metadata if isinstance(metadata, dict) else vars(metadata),
            "parent_checkpoint_id": parent_checkpoint_id,
            "new_versions": new_versions,
        }

        key = self._make_key(thread_id, checkpoint_ns, checkpoint_id)
        latest_key = self._make_key(thread_id, checkpoint_ns)

        pipe = r.pipeline()
        pipe.set(key, json.dumps(stored, default=str, ensure_ascii=False))
        pipe.set(latest_key, json.dumps(stored, default=str, ensure_ascii=False))
        pipe.expire(key, 86400)
        pipe.expire(latest_key, 86400)
        await pipe.execute()

        return {
            "configurable": {
                "thread_id": thread_id,
                "checkpoint_ns": checkpoint_ns,
                "checkpoint_id": checkpoint_id,
            }
        }

    async def aput_writes(
        self,
        config: dict,
        writes: list[tuple[str, Any]],
        task_id: str,
    ) -> None:
        r = await self._get_redis()
        thread_id = config["configurable"]["thread_id"]
        checkpoint_ns = config["configurable"].get("checkpoint_ns", "")
        checkpoint_id = config["configurable"].get("checkpoint_id", "")

        idx_key = f"lg:write:idx:{thread_id}:{checkpoint_ns}:{checkpoint_id}"
        existing_task_ids = []
        existing_raw = await r.get(idx_key)
        if existing_raw:
            try:
                existing_task_ids = json.loads(existing_raw)
            except (json.JSONDecodeError, TypeError):
                pass
        if task_id not in existing_task_ids:
            existing_task_ids.append(task_id)

        pipe = r.pipeline()
        for channel, value in writes:
            key = self._make_writes_key(thread_id, checkpoint_ns, checkpoint_id, task_id)
            stored = {
                "task_id": task_id,
                "channel": channel,
                "value": value,
            }
            pipe.set(key, json.dumps(stored, default=str, ensure_ascii=False), ex=86400)
        pipe.set(idx_key, json.dumps(existing_task_ids), ex=86400)
        await pipe.execute()
