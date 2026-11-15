import json
import logging
from typing import Any

from mcp.server import Server
from mcp.server.sse import SseServerTransport
from mcp.types import TextContent, Tool

from app.config import settings

logger = logging.getLogger(__name__)


class EdgeAIMCPServer:
    def __init__(self):
        self.server = Server("edge-ai-medical-tools")
        self._register_tools()
        self._register_handlers()

    def _register_tools(self):
        self.tools = [
            Tool(
                name="ecg_inference",
                description="Run deep learning ECG classification model (Transformer + GAT + FAN). Returns predicted class, confidence, and risk level.",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "request_id": {"type": "string", "description": "Unique request identifier"},
                        "patient_id": {"type": "string", "description": "Patient identifier"},
                        "sampling_rate": {"type": "integer", "description": "ECG sampling rate in Hz"},
                        "signal": {
                            "type": "array",
                            "items": {"type": "array", "items": {"type": "number"}},
                            "description": "Multi-lead ECG signal data",
                        },
                    },
                    "required": ["request_id", "patient_id", "sampling_rate", "signal"],
                },
            ),
            Tool(
                name="query_patient_history",
                description="Query patient's historical diagnosis records from the case service.",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "patient_id": {"type": "string", "description": "Patient identifier"},
                        "limit": {"type": "integer", "description": "Maximum records to return", "default": 10},
                    },
                    "required": ["patient_id"],
                },
            ),
            Tool(
                name="query_knowledge_graph",
                description="Query the medical knowledge graph (Neo4j) for differential diagnosis. Traverses disease-symptom-medication relationships.",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "ecg_findings": {
                            "type": "array",
                            "items": {"type": "string"},
                            "description": "List of ECG finding names (e.g. ['ST Elevation', 'T Wave Inversion'])",
                        },
                        "symptoms": {
                            "type": "array",
                            "items": {"type": "string"},
                            "description": "Optional list of symptom names",
                        },
                    },
                    "required": ["ecg_findings"],
                },
            ),
            Tool(
                name="rag_search",
                description="Search the medical knowledge vector database (pgvector + BGE embeddings + Reranker) for relevant medical literature.",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "query": {"type": "string", "description": "Search query in natural language"},
                    },
                    "required": ["query"],
                },
            ),
            Tool(
                name="query_patient_memory",
                description="Query patient memory system including short-term (Redis) and long-term (PostgreSQL) memory, plus episodic similar case retrieval.",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "patient_id": {"type": "string", "description": "Patient identifier"},
                        "memory_type": {
                            "type": "string",
                            "enum": ["short_term", "long_term", "episodic", "all"],
                            "description": "Type of memory to query",
                            "default": "all",
                        },
                    },
                    "required": ["patient_id"],
                },
            ),
            Tool(
                name="submit_review",
                description="Submit a doctor's review decision for a diagnosis (Human-in-the-Loop).",
                inputSchema={
                    "type": "object",
                    "properties": {
                        "session_id": {"type": "string", "description": "Diagnosis session ID"},
                        "approved": {"type": "boolean", "description": "Whether the diagnosis is approved"},
                        "reviewer_comment": {"type": "string", "description": "Doctor's review comment"},
                        "override_risk_level": {
                            "type": "string",
                            "enum": ["LOW", "MEDIUM", "HIGH"],
                            "description": "Optional risk level override",
                        },
                    },
                    "required": ["session_id", "approved"],
                },
            ),
        ]

    def _register_handlers(self):
        @self.server.list_tools()
        async def list_tools():
            return self.tools

        @self.server.call_tool()
        async def call_tool(name: str, arguments: dict[str, Any]) -> list[TextContent]:
            logger.info(f"[MCP Server] Tool called: {name} with args: {json.dumps(arguments, default=str)[:200]}")

            try:
                if name == "ecg_inference":
                    from app.tools.service_tools import ecg_inference
                    result = await ecg_inference.ainvoke(arguments)

                elif name == "query_patient_history":
                    from app.tools.service_tools import query_patient_history
                    result = await query_patient_history.ainvoke(arguments)

                elif name == "query_knowledge_graph":
                    from app.agents.analysis import query_knowledge_graph
                    result = await query_knowledge_graph.ainvoke(arguments)

                elif name == "rag_search":
                    from app.rag.retriever import MedicalRetriever
                    retriever = MedicalRetriever()
                    context = await retriever.aretrieve(arguments["query"])
                    result = {"query": arguments["query"], "context": context}

                elif name == "query_patient_memory":
                    from app.memory.manager import memory_manager
                    patient_id = arguments["patient_id"]
                    memory_type = arguments.get("memory_type", "all")

                    if memory_type == "long_term":
                        history = await memory_manager.long_term.get_patient_history(patient_id)
                        result = {"patient_id": patient_id, "long_term_history": history}
                    elif memory_type == "episodic":
                        episodes = await memory_manager.episodic.get_patient_episodes(patient_id)
                        result = {"patient_id": patient_id, "episodes": episodes}
                    else:
                        context = await memory_manager.get_context_for_session(patient_id)
                        result = {"patient_id": patient_id, **context}

                elif name == "submit_review":
                    from app.agents.workflow import workflow
                    result = await workflow.resume_after_human_review(
                        session_id=arguments["session_id"],
                        approved=arguments["approved"],
                        reviewer_comment=arguments.get("reviewer_comment", ""),
                        override_risk_level=arguments.get("override_risk_level"),
                    )

                else:
                    result = {"error": f"Unknown tool: {name}"}

                return [TextContent(type="text", text=json.dumps(result, default=str, ensure_ascii=False))]

            except Exception as e:
                logger.error(f"[MCP Server] Tool {name} failed: {e}")
                return [TextContent(type="text", text=json.dumps({"error": str(e)}))]

    def get_sse_transport(self) -> SseServerTransport:
        return SseServerTransport("/mcp/messages")

    def get_server(self) -> Server:
        return self.server


mcp_server = EdgeAIMCPServer()
