import json
import logging
import os
from typing import List

from langchain_core.documents import Document

from app.config import settings
from app.rag.vectorstore import get_vectorstore, add_documents, count_documents

logger = logging.getLogger(__name__)


async def load_knowledge_from_jsonl(file_path: str) -> List[Document]:
    documents = []
    with open(file_path, "r", encoding="utf-8") as f:
        for line_num, line in enumerate(f, 1):
            line = line.strip()
            if not line:
                continue
            try:
                entry = json.loads(line)
                doc = Document(
                    page_content=entry.get("content", ""),
                    metadata={
                        "source": entry.get("source", f"jsonl:{file_path}:line{line_num}"),
                        "category": entry.get("category", "general"),
                        "title": entry.get("title", ""),
                    },
                )
                documents.append(doc)
            except json.JSONDecodeError as e:
                logger.warning(f"Skipping invalid JSON at line {line_num}: {e}")
    return documents


async def load_knowledge_from_directory(dir_path: str) -> List[Document]:
    all_documents = []
    if not os.path.exists(dir_path):
        logger.warning(f"Knowledge directory not found: {dir_path}")
        return all_documents

    for filename in os.listdir(dir_path):
        file_path = os.path.join(dir_path, filename)
        if filename.endswith(".jsonl"):
            docs = await load_knowledge_from_jsonl(file_path)
            all_documents.extend(docs)
            logger.info(f"Loaded {len(docs)} documents from {filename}")

    return all_documents


async def initialize_knowledge_base():
    knowledge_path = settings.KNOWLEDGE_DATA_PATH

    vs = get_vectorstore()
    existing_count = await count_documents()

    if existing_count > 0:
        logger.info(f"Knowledge base already contains {existing_count} documents, skipping initialization")
        return

    logger.info("Initializing knowledge base...")
    documents = await load_knowledge_from_directory(knowledge_path)

    if documents:
        batch_size = 100
        for i in range(0, len(documents), batch_size):
            batch = documents[i : i + batch_size]
            await add_documents(batch)
            logger.info(f"Indexed batch {i // batch_size + 1}/{(len(documents) - 1) // batch_size + 1}")

        logger.info(f"Knowledge base initialized with {len(documents)} documents")
    else:
        logger.warning("No knowledge documents found. Knowledge base will be empty.")
