import json
import logging
from typing import Any, Dict, List, Optional

from langchain_core.documents import Document

from app.memory.long_term import LongTermMemory
from app.rag.vectorstore import get_vectorstore

logger = logging.getLogger(__name__)

EPISODIC_COLLECTION = "episodic_memory"


class EpisodicMemory:
    def __init__(self):
        self._long_term = LongTermMemory()

    async def store_episode(
        self,
        patient_id: str,
        session_id: str,
        request_id: str,
        diagnosis_data: Dict[str, Any],
        summary: str,
    ) -> str:
        memory_id = await self._long_term.store_diagnosis(
            patient_id=patient_id,
            session_id=session_id,
            request_id=request_id,
            diagnosis_data=diagnosis_data,
            summary=summary,
        )

        vs = get_vectorstore()
        doc = Document(
            page_content=summary,
            metadata={
                "patient_id": patient_id,
                "session_id": session_id,
                "request_id": request_id,
                "memory_type": "episodic",
                "memory_id": str(memory_id),
                "predicted_class": diagnosis_data.get("predicted_class", ""),
                "risk_level": diagnosis_data.get("risk_level", ""),
            },
        )
        ids = await vs.aadd_documents([doc], collection_name=EPISODIC_COLLECTION)

        if ids:
            await self._long_term.update_embedding_id(memory_id, ids[0])

        logger.info(f"Stored episodic memory for patient {patient_id}, memory_id={memory_id}")
        return str(memory_id)

    async def retrieve_similar_cases(
        self,
        query: str,
        patient_id: Optional[str] = None,
        k: int = 5,
    ) -> List[Dict[str, Any]]:
        vs = get_vectorstore()
        filter_dict = {}
        if patient_id:
            filter_dict["patient_id"] = patient_id

        results = await vs.asimilarity_search(
            query,
            k=k,
            filter=filter_dict if filter_dict else None,
            collection_name=EPISODIC_COLLECTION,
        )

        episodes = []
        for doc in results:
            episodes.append({
                "content": doc.page_content,
                "patient_id": doc.metadata.get("patient_id"),
                "session_id": doc.metadata.get("session_id"),
                "request_id": doc.metadata.get("request_id"),
                "predicted_class": doc.metadata.get("predicted_class"),
                "risk_level": doc.metadata.get("risk_level"),
            })

        return episodes

    async def get_patient_episodes(
        self,
        patient_id: str,
        limit: int = 10,
    ) -> List[Dict[str, Any]]:
        return await self._long_term.get_patient_history(patient_id, limit=limit)
