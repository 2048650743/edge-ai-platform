import json
import logging
from datetime import datetime
from typing import Any, Dict, List, Optional

import asyncpg

from app.config import settings

logger = logging.getLogger(__name__)

_pg_pool: Optional[asyncpg.Pool] = None


async def get_pg_pool() -> asyncpg.Pool:
    global _pg_pool
    if _pg_pool is None:
        _pg_pool = await asyncpg.create_pool(settings.POSTGRES_URL, min_size=2, max_size=10)
        await _init_schema(_pg_pool)
        logger.info("PostgreSQL pool initialized for long-term memory")
    return _pg_pool


async def _init_schema(pool: asyncpg.Pool):
    async with pool.acquire() as conn:
        await conn.execute("""
            CREATE TABLE IF NOT EXISTS agent_memory (
                id SERIAL PRIMARY KEY,
                patient_id VARCHAR(64) NOT NULL,
                session_id VARCHAR(128),
                request_id VARCHAR(128),
                memory_type VARCHAR(32) NOT NULL DEFAULT 'diagnosis',
                content JSONB NOT NULL,
                summary TEXT,
                embedding_id VARCHAR(256),
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            );
            CREATE INDEX IF NOT EXISTS idx_agent_memory_patient ON agent_memory(patient_id);
            CREATE INDEX IF NOT EXISTS idx_agent_memory_type ON agent_memory(memory_type);
            CREATE INDEX IF NOT EXISTS idx_agent_memory_created ON agent_memory(created_at DESC);
        """)


class LongTermMemory:
    async def store_diagnosis(
        self,
        patient_id: str,
        session_id: str,
        request_id: str,
        diagnosis_data: Dict[str, Any],
        summary: str,
    ) -> int:
        pool = await get_pg_pool()
        async with pool.acquire() as conn:
            row = await conn.fetchrow(
                """
                INSERT INTO agent_memory (patient_id, session_id, request_id, memory_type, content, summary)
                VALUES ($1, $2, $3, $4, $5, $6)
                RETURNING id
                """,
                patient_id,
                session_id,
                request_id,
                "diagnosis",
                json.dumps(diagnosis_data, ensure_ascii=False),
                summary,
            )
            logger.info(f"Stored long-term memory for patient {patient_id}, id={row['id']}")
            return row["id"]

    async def store_interaction(
        self,
        patient_id: str,
        session_id: str,
        interaction_type: str,
        content: Dict[str, Any],
        summary: str,
    ) -> int:
        pool = await get_pg_pool()
        async with pool.acquire() as conn:
            row = await conn.fetchrow(
                """
                INSERT INTO agent_memory (patient_id, session_id, memory_type, content, summary)
                VALUES ($1, $2, $3, $4, $5)
                RETURNING id
                """,
                patient_id,
                session_id,
                interaction_type,
                json.dumps(content, ensure_ascii=False),
                summary,
            )
            return row["id"]

    async def get_patient_summary(self, patient_id: str, limit: int = 20) -> str:
        pool = await get_pg_pool()
        async with pool.acquire() as conn:
            rows = await conn.fetch(
                """
                SELECT summary, content, created_at FROM agent_memory
                WHERE patient_id = $1
                ORDER BY created_at DESC
                LIMIT $2
                """,
                patient_id,
                limit,
            )
            if not rows:
                return "No prior medical history found."

            parts = []
            for row in rows:
                created = row["created_at"].isoformat() if row["created_at"] else "Unknown date"
                parts.append(f"[{created}] {row['summary']}")

            return "\n".join(parts)

    async def get_patient_history(self, patient_id: str, limit: int = 50) -> List[Dict[str, Any]]:
        pool = await get_pg_pool()
        async with pool.acquire() as conn:
            rows = await conn.fetch(
                """
                SELECT id, session_id, request_id, memory_type, content, summary, created_at
                FROM agent_memory
                WHERE patient_id = $1
                ORDER BY created_at DESC
                LIMIT $2
                """,
                patient_id,
                limit,
            )
            return [
                {
                    "id": row["id"],
                    "session_id": row["session_id"],
                    "request_id": row["request_id"],
                    "memory_type": row["memory_type"],
                    "content": json.loads(row["content"]) if row["content"] else {},
                    "summary": row["summary"],
                    "created_at": row["created_at"].isoformat() if row["created_at"] else None,
                }
                for row in rows
            ]

    async def update_embedding_id(self, memory_id: int, embedding_id: str) -> None:
        pool = await get_pg_pool()
        async with pool.acquire() as conn:
            await conn.execute(
                "UPDATE agent_memory SET embedding_id = $1, updated_at = NOW() WHERE id = $2",
                embedding_id,
                memory_id,
            )
