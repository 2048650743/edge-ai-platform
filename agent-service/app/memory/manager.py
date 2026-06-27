import logging
from typing import Any, Dict, List, Optional

from app.memory.short_term import ShortTermMemory
from app.memory.long_term import LongTermMemory
from app.memory.episodic import EpisodicMemory

logger = logging.getLogger(__name__)


class MemoryManager:
    def __init__(self):
        self.short_term = ShortTermMemory()
        self.long_term = LongTermMemory()
        self.episodic = EpisodicMemory()

    async def get_context_for_session(
        self,
        patient_id: str,
    ) -> Dict[str, Any]:
        conversation_history = await self.short_term.get_context_for_agent(patient_id)
        recent_diagnoses = await self.short_term.get_recent_diagnoses(patient_id)
        patient_summary = await self.long_term.get_patient_summary(patient_id)

        return {
            "short_term_memory": conversation_history,
            "recent_diagnoses": recent_diagnoses,
            "long_term_memory_summary": patient_summary,
        }

    async def store_diagnosis_result(
        self,
        patient_id: str,
        session_id: str,
        request_id: str,
        diagnosis_data: Dict[str, Any],
        summary: str,
    ) -> None:
        await self.short_term.add_diagnosis_record(
            patient_id=patient_id,
            request_id=request_id,
            predicted_class=diagnosis_data.get("predicted_class", "Unknown"),
            confidence=diagnosis_data.get("confidence", 0),
            risk_level=diagnosis_data.get("risk_level", "LOW"),
        )

        await self.episodic.store_episode(
            patient_id=patient_id,
            session_id=session_id,
            request_id=request_id,
            diagnosis_data=diagnosis_data,
            summary=summary,
        )

        logger.info(f"Stored diagnosis memory for patient {patient_id}, session {session_id}")

    async def store_conversation_turn(
        self,
        patient_id: str,
        role: str,
        content: str,
        metadata: Optional[Dict[str, Any]] = None,
    ) -> None:
        await self.short_term.add_message(
            patient_id=patient_id,
            role=role,
            content=content,
            metadata=metadata,
        )

    async def find_similar_cases(
        self,
        query: str,
        patient_id: Optional[str] = None,
        k: int = 5,
    ) -> List[Dict[str, Any]]:
        return await self.episodic.retrieve_similar_cases(
            query=query,
            patient_id=patient_id,
            k=k,
        )


memory_manager = MemoryManager()
