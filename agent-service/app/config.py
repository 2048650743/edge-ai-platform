import os
from dataclasses import dataclass, fields
from pathlib import Path
from typing import Any


@dataclass
class Settings:
    LLM_PROVIDER: str = "openai"
    LLM_MODEL: str = "deepseek-chat"
    LLM_FALLBACK_MODEL: str = "deepseek-chat"
    LLM_TEMPERATURE: float = 0.1
    LLM_MAX_TOKENS: int = 4096
    # 不提供默认值：必须通过环境变量 / .env 注入（参考根目录 .env.example）
    LLM_API_KEY: str = ""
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
    INTERNAL_TOKEN: str = "dev-internal-token-2026"


_REPO_ROOT = Path(__file__).resolve().parents[2]
_ENV_FILES = (_REPO_ROOT / ".env", _REPO_ROOT / "agent-service" / ".env")


def _load_dotenv() -> None:
    """极简 .env 加载（不引入额外依赖）：已存在的真实环境变量优先。"""
    for path in _ENV_FILES:
        if not path.is_file():
            continue
        try:
            content = path.read_text(encoding="utf-8")
        except OSError:
            continue
        for line in content.splitlines():
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, _, value = line.partition("=")
            key = key.strip()
            value = value.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = value


def _coerce(raw: str, target_type: Any) -> Any:
    if target_type is bool:
        return raw.strip().lower() in ("1", "true", "yes", "on")
    if target_type is int:
        return int(raw)
    if target_type is float:
        return float(raw)
    return raw


def _apply_env(instance: "Settings") -> None:
    """用环境变量覆盖 dataclass 默认值（字段名即环境变量名）。"""
    for field in fields(instance):
        raw = os.environ.get(field.name)
        if raw is None or raw == "":
            continue
        try:
            setattr(instance, field.name, _coerce(raw, field.type))
        except (TypeError, ValueError) as exc:
            raise RuntimeError(
                f"环境变量 {field.name}={raw!r} 无法转换为 {field.type}: {exc}"
            ) from exc


_load_dotenv()
settings = Settings()
_apply_env(settings)

if not settings.LLM_API_KEY:
    raise RuntimeError(
        "LLM_API_KEY 未配置。请在项目根目录创建 .env 并设置 LLM_API_KEY"
        "（参考 .env.example），或直接注入同名环境变量。"
    )
