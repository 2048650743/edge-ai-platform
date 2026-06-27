@echo off
set NO_PROXY=localhost,127.0.0.1
set HTTP_PROXY=http://127.0.0.1:7897
set HTTPS_PROXY=http://127.0.0.1:7897
set SERVICE_IP=localhost
set SERVICE_PORT=8004
set SERVICE_IP=127.0.0.1
set AI_INFERENCE_URL=http://localhost:8000
set CASE_SERVICE_URL=http://localhost:8081
set REVIEW_SERVICE_URL=http://localhost:8083
set AUTH_SERVICE_URL=http://localhost:8082
set REDIS_URL=redis://localhost:16379/0
set POSTGRES_URL=postgresql://fhg:fhg123@localhost:5433/fhgnet_agent
set RABBITMQ_URL=amqp://guest:guest@localhost:5672/
set NEO4J_URI=bolt://localhost:8747
set NEO4J_USER=neo4j
set NEO4J_PASSWORD=password123
set OTEL_ENABLED=false
set LLM_PROVIDER=openai
set LLM_MODEL=deepseek-chat
set LLM_BASE_URL=https://api.deepseek.com/v1
set LLM_API_KEY=sk-56988a649e954d7f996b166bf623a3a9
set HF_ENDPOINT=https://hf-mirror.com
cd /d "D:\class-design\agent-service"
uv run uvicorn app.main:app --reload --host 0.0.0.0 --port 8001
pause
