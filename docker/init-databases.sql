-- 创建各个微服务的独立数据库
CREATE DATABASE fhgnet_auth ENCODING 'UTF8';
CREATE DATABASE fhgnet_case ENCODING 'UTF8';
CREATE DATABASE fhgnet_review ENCODING 'UTF8';
CREATE DATABASE fhgnet_analytics ENCODING 'UTF8';
CREATE DATABASE fhgnet_report ENCODING 'UTF8';
CREATE DATABASE fhgnet_agent ENCODING 'UTF8';

-- agent-service 的 RAG / 情景记忆依赖 pgvector 扩展（镜像为 pgvector/pgvector:pg16）
\c fhgnet_agent
CREATE EXTENSION IF NOT EXISTS vector;
