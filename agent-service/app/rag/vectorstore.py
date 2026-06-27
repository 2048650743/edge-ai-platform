import logging
from typing import List, Optional

from langchain_core.documents import Document
from langchain_chroma import Chroma

from app.config import settings
from app.rag.embeddings import get_embedding_model

logger = logging.getLogger(__name__)

_vectorstore: Optional[Chroma] = None


def get_vectorstore() -> Chroma:
    global _vectorstore
    if _vectorstore is None:
        embedding = get_embedding_model()
        _vectorstore = Chroma(
            collection_name=settings.CHROMA_COLLECTION_NAME,
            embedding_function=embedding,
            persist_directory=settings.CHROMA_PERSIST_DIR,
        )
        logger.info(f"ChromaDB vectorstore initialized: collection={settings.CHROMA_COLLECTION_NAME}")
    return _vectorstore


async def add_documents(documents: List[Document]) -> List[str]:
    vs = get_vectorstore()
    ids = await vs.aadd_documents(documents)
    logger.info(f"Added {len(ids)} documents to vectorstore")
    return ids


async def similarity_search(query: str, k: int = 5) -> List[Document]:
    vs = get_vectorstore()
    results = await vs.asimilarity_search(query, k=k)
    return results


async def similarity_search_with_score(query: str, k: int = 5) -> List[tuple[Document, float]]:
    vs = get_vectorstore()
    results = await vs.asimilarity_search_with_relevance_scores(query, k=k)
    return results
