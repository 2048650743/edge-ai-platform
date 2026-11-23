# 智心云诊 · FHGNet Edge AI Platform

> 面向心电（ECG）远程诊断的多智能体协作平台：心电图上传 → AI 推理 → 多智能体会诊 → 医生复核 → 报告生成，全流程可追溯。
>
> 毕业设计项目 · 基于比赛系统重构

![Python](https://img.shields.io/badge/Python-3.12-3776AB?logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-0.116-009688?logo=fastapi&logoColor=white)
![Vue](https://img.shields.io/badge/Vue-3.5-4FC08D?logo=vuedotjs&logoColor=white)
![CI](https://github.com/2048650743/edge-ai-platform/actions/workflows/ci.yml/badge.svg)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16%20%2B%20pgvector-4169E1?logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-ready-2496ED?logo=docker&logoColor=white)

---

## 目录

- [项目简介](#项目简介)
- [功能特性](#功能特性)
- [系统架构](#系统架构)
- [技术栈](#技术栈)
- [目录结构](#目录结构)
- [快速开始](#快速开始)
- [服务与端口](#服务与端口)
- [配置说明](#配置说明)
- [本地开发模式](#本地开发模式)
- [常见问题](#常见问题)
- [开发规范与测试](#开发规范与测试)
- [路线图](#路线图)

---

## 项目简介

基层医疗机构缺乏专业心电判读能力，患者心电数据分散、诊断质量参差。本项目通过**多智能体协作**模拟"主治医师 + 专科医生 + 复核医生"的会诊过程，把 AI 推理结果与医生经验结合，形成可复核、可追溯的诊断闭环。

系统包含 6 个 Spring Boot 微服务（业务域）+ 2 个 Python AI 服务（智能体与推理）+ 1 个 Vue 3 前端，由 API 网关统一出口，Nacos 做注册与配置中心。

## 功能特性

| 模块 | 能力 |
|------|------|
| 心电诊断 | 12 导联波形上传、AI 分类（ECG 模型）、置信度与风险分级 |
| 多智能体会诊 | 分诊 → 分析 → 辩论 → 解释 → 复核 → 随访建议，LangGraph 状态机编排 |
| RAG 医学知识库 | pgvector + BGE 向量检索 + Reranker 精排，回答可溯源 |
| 分层记忆 | 短期（Redis 窗口）/ 情景（向量库）/ 长期（PostgreSQL）三层记忆 |
| 人工复核 | 低置信度自动挂起，医生审核通过后归档并生成报告 |
| 关切闭环 | 医嘱下发 → 患者确认 → 完成/取消，状态机驱动 |
| 多租户 RBAC | 租户隔离、动态接口权限、角色权限矩阵 |
| 可观测性 | OpenTelemetry + Jaeger 链路追踪、评测看板（时延/成本） |
| 工程化 | Saga 补偿、幂等、限流、熔断、优雅停机、SSE 流式输出 |

## 系统架构

```mermaid
flowchart TB
    subgraph Client["客户端"]
        WEB["Web 前端<br/>Vue 3 + Vite"]
        APP["Android 端<br/>(MyApplication)"]
    end

    subgraph Gateway["接入层"]
        GW["api-gateway<br/>:18080 · Go · 路由 · CORS · 可信头"]
    end

    subgraph Business["业务微服务（Spring Boot）"]
        AUTH["auth-service :18082<br/>认证 / RBAC / 租户"]
        CASE["case-service :18081<br/>病例 / 信号 / 医嘱"]
        REVIEW["review-service :18083<br/>人工复核"]
        ANALYTICS["analytics-service :18084<br/>风险 / 趋势"]
        REPORT["report-service :18085<br/>诊断报告"]
    end

    subgraph AI["AI 服务（Python）"]
        AGENT["agent-service :18001<br/>LangGraph 多智能体 + RAG + 记忆"]
        INFER["ai-inference-service :15000<br/>ECG 深度学习推理"]
    end

    subgraph Infra["基础设施"]
        PG[("PostgreSQL 16<br/>+ pgvector")]
        REDIS[("Redis 7")]
        MONGO[("MongoDB 7<br/>心电原始波形")]
        MQ["RabbitMQ<br/>异步任务"]
        NACOS["Nacos<br/>注册 / 配置"]
        NEO["Neo4j<br/>医学知识图谱"]
        OTEL["OTel Collector<br/>+ Jaeger"]
    end

    WEB --> GW
    APP --> GW
    GW --> AUTH & CASE & REVIEW & ANALYTICS & REPORT & AGENT
    CASE --> INFER
    AGENT --> INFER
    AGENT --> PG & REDIS & NEO
    CASE --> PG & MONGO & MQ
    AUTH --> PG & REDIS
    BUSINESS -.注册/发现.-> NACOS
    AI -.注册/发现.-> NACOS
    AI & BUSINESS -.trace.-> OTEL
```

## 技术栈

| 层 | 技术 |
|----|------|
| 前端 | Vue 3.5、Pinia、Vue Router、Vite、ECharts、Element Plus |
| 网关 | Go 1.23+、go-kratos/gateway、Nacos 服务发现、CORS、可信头治理 |
| 业务服务 | Spring Boot 3、MyBatis-Plus（租户插件）、Spring Security、Feign、Sentinel、Nacos |
| AI 智能体 | Python 3.12、FastAPI、LangGraph、LangChain、LangChain-Postgres（pgvector）、BGE Embedding/Reranker、MCP |
| 推理服务 | PyTorch、1D-CNN 心电分类模型 |
| 存储 | PostgreSQL 16 + pgvector、Redis 7、MongoDB 7、Neo4j 5 |
| 消息/注册 | RabbitMQ 3.13、Nacos 2.4 |
| 可观测性 | OpenTelemetry、Jaeger |
| 部署 | Docker Compose（17 个容器）、Nginx |

## 目录结构

```
edge-ai-platform/
├── gateway-go/             # 网关（Go）：路由、CORS、可信头、服务发现
├── auth-service/           # 认证与 RBAC（Spring Security + JWT）
├── case-service/           # 病例、心电信号、医嘱闭环
├── review-service/         # 人工复核
├── analytics-service/      # 风险分析、趋势统计
├── report-service/         # 诊断报告生成
├── agent-service/          # 多智能体服务（LangGraph + RAG + 记忆）
├── ai-inference-service/   # ECG 推理服务（PyTorch）
├── web-app/                # Vue 3 前端
├── MyApplication/          # Android 客户端
├── docker/                 # 初始化 SQL 等部署资产
├── docker-compose.yml      # 全量编排（一键部署 / 彩排）
├── .env.example            # 环境变量模板
└── README.md
```

## 快速开始

### 前置要求

- Docker Desktop ≥ 4.x（含 Docker Compose v2）
- 8 GB 以上内存（首次构建 + 推理模型加载）
- 一个 DeepSeek API Key（[申请地址](https://platform.deepseek.com)）

### 三步启动

```bash
# 1. 克隆
git clone https://github.com/2048650743/edge-ai-platform.git
cd edge-ai-platform

# 2. 准备配置（填入 LLM_API_KEY 与 JWT_SECRET）
cp .env.example .env

# 3. 一键启动（首次构建约 10-20 分钟，取决于网络）
docker compose up -d --build
```

### 访问地址

| 入口 | 地址 | 说明 |
|------|------|------|
| Web 前端 | http://localhost:5173 | 系统主界面 |
| API 网关 | http://localhost:18080 | 后端统一入口 |
| API 文档 | http://localhost:18080/swagger-ui.html | Swagger UI |
| Nacos 控制台 | http://localhost:8848/nacos | 注册/配置中心（nacos/nacos） |
| RabbitMQ 控制台 | http://localhost:15672 | guest/guest |
| Jaeger 链路 | http://localhost:16686 | 追踪查询 |

### 演示账号

| 账号 | 密码 | 角色 | 租户 |
|------|------|------|------|
| `admin` | `123456` | 系统管理员 | GLOBAL |
| `doctor` | `123456` | 医生 | HOSPITAL-001 |

> ⚠️ 演示账号由 `auth-service` 的 `schema.sql` 初始化，**仅用于演示环境**。部署到公网前请修改密码与 `JWT_SECRET`。

### 演示数据（可选）

想让病例列表 / 趋势 / 告警页面开箱就有数据，可在启动后执行一次幂等的种子脚本（可重复执行）：

```bash
powershell -File scripts/seed-demo.ps1
# 等价于：docker exec -i dev-postgres psql -U fhg -d fhgnet_case -v ON_ERROR_STOP=1 -f - < docker/seed-demo.sql
```

会注入 3 位演示患者（HOSPITAL-001 租户）和最近 12 天的病例结果；波形详情需跑一次真实诊断后查看。

### 停止 / 清理

```bash
docker compose stop          # 停止（保留数据）
docker compose down          # 删除容器（保留数据卷）
docker compose down -v       # 删除容器与数据（谨慎）
```

## 服务与端口

| 服务 | 容器名 | 宿主机端口 | 说明 |
|------|--------|-----------|------|
| web-app | fhg-web | 5173 | Nginx 托管前端，反代网关 |
| api-gateway | fhg-gateway | 18080 | 统一入口（Go） |
| case-service | fhg-case | 18081 | |
| auth-service | fhg-auth | 18082 | |
| review-service | fhg-review | 18083 | |
| analytics-service | fhg-analytics | 18084 | |
| report-service | fhg-report | 18085 | |
| agent-service | fhg-agent | 18001 | SSE 流式诊断 |
| ai-inference-service | fhg-ai | 15000 | |
| PostgreSQL（pgvector） | fhg-postgres | 5433 | 库 `fhgnet_*` |
| Redis | fhg-redis | 6380 | |
| MongoDB | fhg-mongodb | 27017 | |
| RabbitMQ | fhg-rabbitmq | 5672 / 15672 | |
| Neo4j | fhg-neo4j | 7566 / 8747 | |
| Nacos | fhg-nacos | 8848 / 9848 | |
| Jaeger | fhg-jaeger | 16686 | |
| OTel Collector | fhg-otel-collector | 4317 / 4318 | |

> 以上是**全量部署**（`docker-compose.yml`）的容器名与端口，部分中间件用了偏移端口（5433/6380/7566/8747）以便与本地共享栈共存。
> **本地开发**使用的是共享栈（`dev-*` 容器）与默认端口：Postgres 5432、Redis 6379、Mongo 27017、RabbitMQ 5672、Nacos 8848、Neo4j 7474/7687。

## 配置说明

所有可变配置集中在根目录 `.env`（模板见 `.env.example`），**代码中不再硬编码任何密钥**。

| 变量 | 必填 | 说明 |
|------|------|------|
| `LLM_API_KEY` | ✅ | DeepSeek API Key |
| `JWT_SECRET` | ✅ | JWT 签名密钥（≥32 字符随机串） |
| `INTERNAL_TOKEN` | | 服务间内部令牌 |
| `DB_PASSWORD` | | 数据库密码（默认 fhg123） |
| `LLM_MODEL` / `LLM_BASE_URL` | | 模型与接入点，默认 DeepSeek |
| `POSTGRES_IMAGE` | | 必须为 `pgvector/pgvector:pg16` |

各服务同时支持用同名环境变量覆盖（Spring 用 `${VAR:default}`，Python 用 `app/config.py` 统一读取）。

## 本地开发模式

推荐开发期使用"中间件容器化 + 业务服务本机运行"：改代码即时生效，无需重建镜像。

```powershell
# 1. 起中间件（本机共享栈：7 个目录 / 8 个容器）
#    C:\Machines\Docker\stacks\docker-services\
#    postgres / redis / rabbitmq / mongodb / nacos / neo4j / observability
#    每个目录里执行：docker compose up -d

# 2. 一键启动全部业务服务（每个服务一个独立窗口，自动从 .env 注入密钥）
powershell -File scripts/dev-up.ps1

# 可选参数：-SkipPython / -SkipJava / -SkipFrontend
# 停止：scripts/dev-down.ps1（加 -StopMiddleware 同时停中间件）
```

| 服务 | 本机端口 |
|---|---|
| web-app（Vite） | 3000 |
| api-gateway（Go） | 8080 |
| case / auth / review / analytics / report | 8081 / 8082 / 8083 / 8084 / 8085 |
| ai-inference / agent-service | 8000 / 8001 |
| Nacos / Postgres / Redis / Mongo / RabbitMQ | 8848 / 5432 / 6379 / 27017 / 5672 |

首次运行前需要本机具备 JDK 21、Maven、Node 18+、uv；两个 Python 服务的 `.venv` 用
`uv pip install -r requirements.txt` 装好依赖。各服务 `application-dev.yml` 已把中间件地址
指向 localhost。中间件统一由 `C:\Machines\Docker\stacks\docker-services` 提供，
不再使用项目内的 `docker-compose.dev.yml`（已删除）。

> **链路追踪**：本机模式已接通 OpenTelemetry → Jaeger。`scripts/dev-up.ps1` 检测到
> `scripts/otel-javaagent.jar` 会自动给 5 个 Java 服务挂 OTel Java Agent（未入库，脚本头部注释有下载命令），
> Python 服务通过 `.env` 的 `OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4317` 上报；
> 网关为 Go 版，只透传 W3C `traceparent`（不导出自身 span），
> 因此 http://localhost:16686 里 trace 从 auth-service 开始，但仍与网关同一条 trace id。
>
> **答辩演示**：操作手册见 `docs/DEMO_SCRIPT.md`，演示用心电样例在 `docs/demo-assets/`
> （由 `python scripts/make-demo-ecg.py` 从 MIT-BIH SVDB 记录可复现生成）。

## 常见问题

<details>
<summary>启动后前端 502 / 网关 503？</summary>

Java 服务冷启动需要 20-40 秒，等 Nacos 中出现全部实例后再访问（Go 网关本身秒级就绪）。用 `docker compose ps` 查看健康状态，或 `docker compose logs -f api-gateway` 观察。
</details>

<details>
<summary>agent-service 报 LLM_API_KEY 未配置？</summary>

根目录 `.env` 没有 `LLM_API_KEY`，或启动时未加载。确认 `cp .env.example .env` 后已填写，并重启容器。
</details>

<details>
<summary>向量检索报 extension "vector" does not exist？</summary>

PostgreSQL 镜像必须是 `pgvector/pgvector:pg16`（`.env` 的 `POSTGRES_IMAGE`），且首次初始化会执行 `docker/init-databases.sql` 创建扩展。若使用旧数据卷，需手动执行：
```sql
\c fhgnet_agent
CREATE EXTENSION IF NOT EXISTS vector;
```
</details>

<details>
<summary>端口被本地已安装的数据库占用？</summary>

本项目将 PostgreSQL/Redis 等映射到非标准端口（5433/6380），避免与宿主机的 5432/6379 冲突。若仍有冲突，修改 `.env` 或 `docker-compose.yml` 中的端口映射。
</details>

## 开发规范与测试

- 提交信息遵循 Conventional Commits（`feat:` / `fix:` / `docs:` / `refactor:`）
- Python：`ruff check` + `pytest`；Java：`mvn test`；前端：`npm run test`
- 密钥、密码、个人资料**一律不入库**（`.env`、`*.pth` 等已在 `.gitignore`）

```bash
# Python 服务
cd agent-service && uv run pytest

# Java 服务
cd case-service && mvn test

# 前端
cd web-app && npm run test
```

## 路线图

- [x] 多智能体会诊流程（LangGraph）
- [x] pgvector 替换 ChromaDB（向量库容器化）
- [x] 配置外置（.env 统一管理）
- [x] 全服务 healthcheck + 启动顺序治理（17 服务中 15 个带探针，依赖改为 healthy 就绪）
- [x] 安全加固：匿名接口收敛（review/report/analytics 改 authenticated + 内部令牌认证）、统一 JWT 密钥策略（全部 fail-fast）
- [x] 清理遗留调试代码（agent-service / web-app 的 7777 打点）
- [x] 单元测试转绿（`pytest` 6 passed）+ GitHub Actions CI（Python / Vue / Java / Go / compose 校验）
- [ ] 前端组件拆分（Dashboard 1300 行 → 组合式函数）
- [ ] 集成测试：诊断全链路 e2e

---

## 声明

本项目用于毕业设计与学习研究，**不构成医疗建议**，不得用于真实临床诊断。数据集与模型权重版权归原作者所有。
