FROM python:3.11-slim

WORKDIR /app

# 使用阿里云 PyPI 镜像源
RUN pip config set global.index-url https://mirrors.aliyun.com/pypi/simple/ && \
    pip config set global.trusted-host mirrors.aliyun.com

COPY ai-inference-service/requirements.txt .

RUN --mount=type=cache,target=/root/.cache/pip \
    python -m pip install --upgrade pip && \
    pip install --retries 20 --timeout 300 -r requirements.txt

COPY ai-inference-service/app ./app
COPY ai-inference-service/app/checkpoints ./checkpoints

ENV PYTHONPATH=/app:/app/app

EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
