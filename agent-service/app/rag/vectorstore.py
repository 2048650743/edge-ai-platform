"""向量存储 - pgvector (PostgreSQL) 实现

取代原来的 ChromaDB（本地文件持久化）：
  - 复用 edge-ai-platform 基础设施里的 PostgreSQL（docker-compose.infra.yml）
  - 镜像 pgvector/pgvector:pg16，扩展在首次初始化时自动 CREATE EXTENSION
  - 两个 collection：
      * ecg_medical_knowledge —— 医学知识库（knowledge_loader 初始化）
      * episodic_memory       —— 诊疗情景记忆（app/memory/episodic.py）

对外接口与原 Chroma 版保持一致（add_documents / similarity_search /
similarity_search_with_score / count_documents），调用方无感知。
"""

import logging
import threading
from typing import List, Optional, Tuple

import psycopg
from langchain_core.documents import Document
from langchain_postgres import PGVector

from app.config import settings
from app.rag.embeddings import get_embedding_model

logger = logging.getLogger(__name__)

# langchain-postgres 的固定表名（所有 collection 共用，按 collection_id 区分）
_COLLECTION_TABLE = "langchain_pg_collection"
_EMBEDDING_TABLE = "langchain_pg_embedding"

_vectorstores: dict[str, PGVector] = {}
_lock = threading.Lock()


def _ensure_pgvector_extension() -> None:
    """确保 pgvector 扩展已启用（pgvector/pgvector 镜像自带，但需手动 CREATE）"""
    try:
        with psycopg.connect(settings.POSTGRES_URL, autocommit=True) as conn:
            conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
        logger.info("pgvector extension ensured")
    except psycopg.OperationalError as e:
        logger.error(f"pgvector: 无法连接 PostgreSQL ({settings.POSTGRES_URL}): {e}")
        raise


def _async_url(url: str) -> str:
    """把同步驱动连接串转成 asyncpg 驱动（langchain-postgres 异步路径要求）"""
    if url.startswith("postgresql+"):
        return url
    return url.replace("postgresql://", "postgresql+asyncpg://", 1)


def get_vectorstore(collection_name: Optional[str] = None) -> PGVector:
    """获取指定 collection 的 pgvector 向量库（按名字缓存实例）"""
    name = collection_name or settings.PGVECTOR_COLLECTION_NAME
    with _lock:
        if name not in _vectorstores:
            _ensure_pgvector_extension()
            embedding = get_embedding_model()
            _vectorstores[name] = PGVector(
                connection=_async_url(settings.POSTGRES_URL),
                embeddings=embedding,
                collection_name=name,
                async_mode=True,
                use_jsonb=True,
                # 扩展由 _ensure_pgvector_extension() 用 psycopg 预先建好；
                # langchain-postgres 的 async 建扩展会把两条 SQL 拼一条发，
                # asyncpg 不允许（cannot insert multiple commands into a prepared statement）
                create_extension=False,
                pre_delete_collection=False,
            )
            logger.info(f"pgvector vectorstore initialized: collection={name}")
    return _vectorstores[name]


async def add_documents(
    documents: List[Document], collection_name: Optional[str] = None
) -> List[str]:
    vs = get_vectorstore(collection_name)
    ids = await vs.aadd_documents(documents)
    logger.info(f"Added {len(ids)} documents to vectorstore (collection={vs.collection_name})")
    return ids


async def similarity_search(
    query: str,
    k: int = 5,
    filter: Optional[dict] = None,
    collection_name: Optional[str] = None,
) -> List[Document]:
    vs = get_vectorstore(collection_name)
    # langchain-postgres 的 filter 就是平铺的 metadata 字段（{"source": "x"}），
    # 与 Chroma 的平铺风格一致，直接透传
    return await vs.asimilarity_search(query, k=k, filter=filter)


async def similarity_search_with_score(
    query: str,
    k: int = 5,
    filter: Optional[dict] = None,
    collection_name: Optional[str] = None,
) -> List[Tuple[Document, float]]:
    vs = get_vectorstore(collection_name)
    return await vs.asimilarity_search_with_relevance_scores(query, k=k, filter=filter)


async def count_documents(collection_name: Optional[str] = None) -> int:
    """统计某 collection 的文档数（表不存在时返回 0）"""
    name = collection_name or settings.PGVECTOR_COLLECTION_NAME
    try:
        with psycopg.connect(settings.POSTGRES_URL) as conn:
            row = conn.execute(
                f"SELECT count(*) FROM {_EMBEDDING_TABLE} e "
                f"JOIN {_COLLECTION_TABLE} c ON e.collection_id = c.uuid "
                f"WHERE c.name = %s",
                (name,),
            ).fetchone()
            return int(row[0]) if row else 0
    except psycopg.errors.UndefinedTable:
        return 0
