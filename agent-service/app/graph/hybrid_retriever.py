import logging
from typing import Any, Dict, List

from langchain_core.documents import Document

from app.graph.neo4j_store import knowledge_graph
from app.rag.retriever import MedicalRetriever
from app.rag.vectorstore import similarity_search_with_score

logger = logging.getLogger(__name__)


class GraphRAGRetriever:
    def __init__(self):
        self.vector_retriever = MedicalRetriever()

    async def hybrid_retrieve(
        self,
        query: str,
        ecg_findings: List[str] | None = None,
        symptoms: List[str] | None = None,
        top_k: int = 5,
    ) -> Dict[str, Any]:
        vector_context = await self._retrieve_vector(query, top_k)
        graph_context = await self._retrieve_graph(ecg_findings or [], symptoms or [])

        fused_context = self._fuse_results(vector_context, graph_context)

        return {
            "context": fused_context,
            "vector_results": vector_context,
            "graph_results": graph_context,
            "retrieval_method": "hybrid",
        }

    async def _retrieve_vector(self, query: str, top_k: int) -> str:
        try:
            return await self.vector_retriever.aretrieve(query)
        except Exception as e:
            logger.error(f"Vector retrieval failed: {e}")
            return ""

    async def _retrieve_graph(
        self,
        ecg_findings: List[str],
        symptoms: List[str],
    ) -> Dict[str, Any]:
        graph_results = {
            "differential_diagnoses": [],
            "treatment_paths": {},
            "related_diseases": [],
        }

        try:
            if ecg_findings:
                for finding in ecg_findings[:3]:
                    traversal = await knowledge_graph.traverse_from_ecg_finding(finding)
                    if traversal.get("diseases"):
                        graph_results["differential_diagnoses"].extend(traversal["diseases"])

            if symptoms or ecg_findings:
                dd = await knowledge_graph.find_differential_diagnosis(
                    symptoms=symptoms or [],
                    ecg_findings=ecg_findings or [],
                    limit=5,
                )
                graph_results["differential_diagnoses"] = dd

                for diag in dd[:3]:
                    disease_name = diag.get("disease")
                    if disease_name:
                        path = await knowledge_graph.get_treatment_path(disease_name)
                        if path:
                            graph_results["treatment_paths"][disease_name] = path

        except Exception as e:
            logger.error(f"Graph retrieval failed: {e}")

        return graph_results

    def _fuse_results(self, vector_context: str, graph_context: Dict[str, Any]) -> str:
        parts = []

        if vector_context:
            parts.append(f"=== Vector RAG Context ===\n{vector_context}")

        if graph_context.get("differential_diagnoses"):
            dd_section = "=== Knowledge Graph: Differential Diagnoses ===\n"
            for i, dd in enumerate(graph_context["differential_diagnoses"][:5], 1):
                dd_section += f"\n[{i}] {dd.get('disease', 'Unknown')}"
                dd_section += f"\n  Description: {dd.get('description', 'N/A')}"
                dd_section += f"\n  Severity: {dd.get('severity', 'N/A')}"
                dd_section += f"\n  Relevance Score: {dd.get('relevance_score', 'N/A')}"
                if dd.get("all_symptoms"):
                    dd_section += f"\n  Associated Symptoms: {', '.join(dd['all_symptoms'][:5])}"
                if dd.get("all_ecg_findings"):
                    dd_section += f"\n  ECG Findings: {', '.join(dd['all_ecg_findings'][:5])}"
                dd_section += "\n"
            parts.append(dd_section)

        if graph_context.get("treatment_paths"):
            tp_section = "=== Knowledge Graph: Treatment Paths ===\n"
            for disease, path in graph_context["treatment_paths"].items():
                tp_section += f"\n{disease}:"
                if path.get("medications"):
                    tp_section += f"\n  Medications: {', '.join(path['medications'][:5])}"
                if path.get("tests"):
                    tp_section += f"\n  Diagnostic Tests: {', '.join(path['tests'][:5])}"
                if path.get("related_diseases"):
                    tp_section += f"\n  Related Diseases: {', '.join(path['related_diseases'][:3])}"
                tp_section += "\n"
            parts.append(tp_section)

        return "\n\n".join(parts) if parts else "No relevant medical knowledge found."


graph_rag_retriever = GraphRAGRetriever()
