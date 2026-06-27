import logging
from typing import List, Optional

from langchain_core.documents import Document

from app.config import settings

logger = logging.getLogger(__name__)

_reranker = None


def get_reranker():
    global _reranker
    if _reranker is None:
        try:
            from langchain_cohere import CohereRerank
            _reranker = CohereRerank(top_n=settings.RERANK_TOP_K)
            logger.info("Cohere reranker initialized")
        except ImportError:
            try:
                from sentence_transformers import CrossEncoder
                _reranker = CrossEncoder(settings.RERANKER_MODEL)
                logger.info(f"CrossEncoder reranker initialized: {settings.RERANKER_MODEL}")
            except ImportError:
                logger.warning("No reranker available, skipping reranking step")
                _reranker = None
    return _reranker


def rerank_documents(query: str, documents: List[Document], top_k: Optional[int] = None) -> List[Document]:
    reranker = get_reranker()
    if reranker is None:
        return documents[:top_k or settings.RERANK_TOP_K]

    if hasattr(reranker, 'compress_documents'):
        from langchain_core.callbacks import CallbackManagerForRetrieverRun
        return reranker.compress_documents(documents, query)

    if hasattr(reranker, 'predict'):
        pairs = [[query, doc.page_content] for doc in documents]
        scores = reranker.predict(pairs)
        scored_docs = list(zip(documents, scores))
        scored_docs.sort(key=lambda x: x[1], reverse=True)
        k = top_k or settings.RERANK_TOP_K
        return [doc for doc, _ in scored_docs[:k]]

    return documents[:top_k or settings.RERANK_TOP_K]
