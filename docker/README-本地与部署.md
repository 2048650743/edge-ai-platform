# 本地开发 / 一键部署 说明

## 一、本地开发（日常用这个）

**所有中间件都用电脑上共享的实例**，位置：

```
C:\Machines\Docker\stacks\docker-services\
├── postgres\       PostgreSQL 16 + pgvector   5432
├── redis\          Redis 7                    6379
├── rabbitmq\       RabbitMQ 3.13              5672 / 15672
├── mongodb\        MongoDB 7                  27017
├── nacos\          Nacos 2.4.3                8848 / 9848 / 9849
├── neo4j\          Neo4j 5                    7474 / 7687
└── observability\  Jaeger 1.54 + OTel         16686 / 14250 / 4317 / 4318
```

本项目**不再自带任何中间件 compose**，`docker-compose.dev.yml` / `docker-compose.infra.yml` 已删除。

本地启动步骤：

```bash
# 1. 起中间件（每个文件夹一次，或 Docker Desktop 里点 ▶️）
cd C:\Machines\Docker\stacks\docker-services\postgres && docker compose up -d
# redis / rabbitmq / mongodb / nacos / neo4j / observability 同理

# 2. 加载 .env（Spring 不会自动读）
# PowerShell：
Get-Content .env | Where-Object { $_ -match '^\s*[^#].*=' } | ForEach-Object {
  $p = $_ -split '=', 2
  [Environment]::SetEnvironmentVariable($p[0].Trim(), $p[1].Trim(), 'Process')
}

# 3. 启动业务服务（dev profile 已指向 localhost 的共享中间件）
cd auth-service && mvn spring-boot:run -Dspring-boot.run.profiles=dev
cd web-app && pnpm dev
```

数据库分配：

| 项目 | PostgreSQL | Redis | MongoDB |
|---|---|---|---|
| edge-ai-platform | `fhgnet_auth` / `case` / `review` / `analytics` / `report` / `agent` | db 1 | `fhgnet` |
| ttxy-program | `ttxy_data`（线上库在服务器） | db 0 | — |

## 二、一键部署（上线用这个）

```bash
docker compose -f docker-compose.yml up -d --build
```

根目录的 `docker-compose.yml` 是**完整版**：8 个业务服务 + web-app + 全套中间件，自带数据卷。

目标机器只需要 Docker，不需要 JDK / Node / Maven。部署前建议：

1. 用 `.env` 覆盖生产密码、JWT 密钥、LLM Key
2. 中间件端口不要映射到公网
3. 数据卷与本地隔离

## 三、端口一览

| 服务 | 端口 |
|---|---|
| PostgreSQL | 5432 |
| Redis | 6379 |
| RabbitMQ | 5672 / 15672 |
| MongoDB | 27017 |
| Nacos | 8848 / 9848 / 9849 |
| Neo4j | 7474 / 7687 |
| Jaeger UI | 16686 |
| OTel | 4317 / 4318 |

## 四、想恢复已删除的文件？

都在 git 历史里：

```bash
git show HEAD:docker-compose.dev.yml > docker-compose.dev.yml
git show HEAD:docker-compose.infra.yml > docker-compose.infra.yml
```
