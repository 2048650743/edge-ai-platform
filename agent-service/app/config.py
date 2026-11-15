import os
from dataclasses import dataclass, field


@dataclass
class Settings:
    LLM_PROVIDER: str = "openai"
    LLM_MODEL: str = "deepseek-chat"
    LLM_FALLBACK_MODEL: str = "deepseek-chat"
    LLM_TEMPERATURE: float = 0.1
    LLM_MAX_TOKENS: int = 4096
    LLM_API_KEY: str = "sk-56988a649e954d7f996b166bf623a3a9"
    LLM_BASE_URL: str = "https://api.deepseek.com/v1"

    AI_INFERENCE_URL: str = "http://localhost:8000"
    CASE_SERVICE_URL: str = "http://localhost:8081"
    REVIEW_SERVICE_URL: str = "http://localhost:8083"
    AUTH_SERVICE_URL: str = "http://localhost:8082"

    PGVECTOR_COLLECTION_NAME: str = "ecg_medical_knowledge"
    EMBEDDING_MODEL: str = "BAAI/bge-small-zh-v1.5"
    RERANKER_MODEL: str = "BAAI/bge-reranker-base"
    RAG_TOP_K: int = 5
    RERANK_TOP_K: int = 3

    REDIS_URL: str = "redis://localhost:16379/0"
    MEMORY_SHORT_TERM_WINDOW: int = 10
    MEMORY_LONG_TERM_TTL: int = 86400

    RABBITMQ_URL: str = "amqp://guest:guest@localhost:5672/"
    RABBITMQ_PREFETCH: int = 10

    RATE_LIMIT_CAPACITY: int = 200
    RATE_LIMIT_REFILL_RATE: float = 20.0
    SLIDING_WINDOW_MAX: int = 50
    SLIDING_WINDOW_SECONDS: int = 60

    CIRCUIT_BREAKER_THRESHOLD: int = 5
    CIRCUIT_BREAKER_RECOVERY: int = 30

    POSTGRES_URL: str = "postgresql://fhg:fhg123@localhost:5433/fhgnet_agent"
    POSTGRES_EMBEDDING_DIM: int = 384

    NACOS_SERVER_ADDR: str = "127.0.0.1:8848"
    NACOS_NAMESPACE: str = ""
    SERVICE_NAME: str = "agent-service"
    SERVICE_IP: str = "127.0.0.1"
    SERVICE_PORT: int = 8001

    HUMAN_IN_THE_LOOP_ENABLED: bool = True
    CONFIDENCE_THRESHOLD_FOR_REVIEW: float = 0.85

    KNOWLEDGE_DATA_PATH: str = "./knowledge"

    NEO4J_URI: str = "bolt://localhost:8747"
    NEO4J_USER: str = "neo4j"
    NEO4J_PASSWORD: str = "password123"
    GRAPH_RAG_ENABLED: bool = False

    MCP_SERVER_HOST: str = "0.0.0.0"
    MCP_SERVER_PORT: int = 8002

    EVALUATION_ENABLED: bool = True

    OTEL_ENABLED: bool = False
    OTEL_EXPORTER_OTLP_ENDPOINT: str = "http://otel-collector:4317"
    OTEL_SAMPLING_RATE: float = 1.0

    STEP_TIMEOUT_SECONDS: int = 180
    ANALYSIS_STEP_TIMEOUT_SECONDS: int = 300

    # 服务间内部令牌：入站请求校验 + 出站调用注入（网关同样以此值注入，见 docker-compose INTERNAL_TOKEN）
    INTERNAL_TOKEN: str = os.getenv("INTERNAL_TOKEN", "dev-internal-token-2026")


settings = Settings()
