import asyncio
import logging
from typing import List

from langchain_core.documents import Document

from app.config import settings
from app.rag.vectorstore import similarity_search, similarity_search_with_score
from app.rag.reranker import rerank_documents

logger = logging.getLogger(__name__)


class MedicalRetriever:
    _instance = None

    def __new__(cls, *args, **kwargs):
        if cls._instance is None:
            cls._instance = super().__new__(cls)
        return cls._instance

    def __init__(self):
        if hasattr(self, '_initialized'):
            return
        self._initialized = True
        self.top_k = settings.RAG_TOP_K
        self.rerank_top_k = settings.RERANK_TOP_K

    async def aretrieve(self, query: str) -> str:
        try:
            raw_results = await similarity_search_with_score(query, k=self.top_k)

            if not raw_results:
                return "No relevant medical knowledge found."

            documents = [doc for doc, _ in raw_results]

            # CrossEncoder 推理是同步 CPU 计算，必须放到线程池，避免阻塞事件循环
            reranked = await asyncio.to_thread(
                rerank_documents, query, documents, self.rerank_top_k
            )

            context_parts = []
            for i, doc in enumerate(reranked, 1):
                source = doc.metadata.get("source", "Unknown")
                category = doc.metadata.get("category", "")
                context_parts.append(f"[Reference {i}] (Source: {source}, Category: {category})\n{doc.page_content}")

            return "\n\n---\n\n".join(context_parts)

        except Exception as e:
            logger.error(f"RAG retrieval failed: {e}")
            try:
                fallback_results = await similarity_search(query, k=self.rerank_top_k)
                if fallback_results:
                    return "\n\n---\n\n".join(
                        f"[Reference {i+1}]\n{doc.page_content}"
                        for i, doc in enumerate(fallback_results)
                    )
            except Exception as fallback_err:
                logger.error(f"Fallback retrieval also failed: {fallback_err}")

            return "Medical knowledge base is currently unavailable."

    async def aretrieve_documents(self, query: str) -> List[Document]:
        try:
            raw_results = await similarity_search_with_score(query, k=self.top_k)
            documents = [doc for doc, _ in raw_results]
            return await asyncio.to_thread(
                rerank_documents, query, documents, self.rerank_top_k
            )
        except Exception as e:
            logger.error(f"RAG document retrieval failed: {e}")
            return []
