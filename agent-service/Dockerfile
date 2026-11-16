FROM python:3.11-slim

WORKDIR /app

# apt CDN 偶发 502/超时，重试 3 次（与 java-service.Dockerfile 的 mvn 重试同款模式）
RUN for i in 1 2 3; do \
      apt-get update -o Acquire::Retries=5 \
      && apt-get install -y --no-install-recommends build-essential \
      && rm -rf /var/lib/apt/lists/* && exit 0; \
      echo "apt-get failed (attempt ${i}/3), retrying..."; sleep 10; \
    done; exit 1

COPY agent-service/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY agent-service/ .
COPY agent-service/knowledge/ /app/knowledge/

EXPOSE 8001

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8001"]
