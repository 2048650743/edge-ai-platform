# gateway-go — Go 版 API 网关

原 `api-gateway`（Spring Cloud Gateway）已删除，网关由 **零第三方依赖** 的 Go 单二进制接管。  
路由表、CORS、可信头治理、WebSocket、SSE 流式转发与旧 Java 版保持同一语义；JVM 那套启动慢、镜像大的问题不再存在。

| | Java 版 | Go 版 |
|---|---|---|
| 产物 | JRE + fat jar | 单个静态二进制 |
| 本机二进制 | — | 7.6 MB |
| 容器镜像 | 数百 MB（Maven + JRE 基础镜像） | 约 8 MB（scratch） |
| 启动 | 20–40 秒（冷启动） | 毫秒级 |
| 依赖 | Spring Boot/Cloud、Nacos SDK、Reactor | 仅 Go 标准库 |

## 功能对照

| 能力 | Java 实现 | Go 实现 |
|---|---|---|
| 路由匹配 | `Path=` + Ant 风格 | `internal` 内置 `*` / `**` 匹配，顺序与 yml 完全一致 |
| 服务发现 | Nacos Discovery + LoadBalancer | Nacos v1 OpenAPI + 轮询；Nacos 故障时回退 DNS 静态地址 |
| 负载均衡 | 轮询 | 按路由轮询 |
| CORS | `globalcors` + `allowedOriginPatterns` | 支持 `*` 通配、凭证、预检缓存 |
| 可信头治理 | `TrustedHeaderFilter` | 同语义：剥离 `X-Internal-Token`/`X-Tenant-Id`，仅 agent 路由注入 |
| 路径重写 | `RewritePath=/api/agent/…, /v1/…` | `stripPrefix` + `addPrefix` |
| WebSocket | `lb:ws://agent-service` | `httputil.ReverseProxy` 原生升级，长连接直通 |
| SSE 流式 | 原样透传 | `FlushInterval=-1`，逐块下发 |
| PreserveHostHeader | 默认过滤器 | 转发时保持客户端 Host |
| 追踪 | OTel Java Agent | 透传/生成 W3C `traceparent`，下游 OTel 仍能串起同一条 trace |
| 健康检查 | Actuator | `/actuator/health`，并内置 `-healthcheck`（镜像无需 curl） |
| 日志 | logback 文件 | slog 结构化日志输出 stdout（`docker logs` 直接可看） |

## 目录结构

```
gateway-go/
├── main.go          # 启动、优雅退出、-healthcheck / -version
├── config.go        # 默认配置（路由表、CORS、上游）+ JSON/环境变量覆盖
├── routes.go        # PathPattern 匹配、路径重写、轮询
├── discovery.go     # Nacos v1 客户端（TTL 缓存 + stale-on-error）、静态解析
├── gateway.go       # 反向代理、可信头、CORS、traceparent、访问日志
├── *_test.go        # 路由/代理/WebSocket/CORS/发现的单元测试
├── Dockerfile       # scratch 镜像
└── config.example.json
```

## 快速开始

要求 Go 1.22+。

### 1. 本地 + Nacos（推荐，和 Java 服务一致）

根目录一键脚本会启动 5 个 Java 服务 + Go 网关（监听 `:8080`）：

```powershell
.\start-dev.ps1
```

也可以手动只跑网关：

```powershell
cd gateway-go
$env:NACOS_SERVER_ADDR = "127.0.0.1:8848"
$env:INTERNAL_TOKEN   = "dev-internal-token-2026"
go run .
```

Vite 前端的 `/api`、`/health` 代理无需改动。

### 2. 本地不用 Nacos（直连本机 Java 服务）

```powershell
cd gateway-go
$env:NACOS_DISCOVERY_ENABLED = "false"
$env:UPSTREAM_AUTH_SERVICE      = "http://127.0.0.1:8082"
$env:UPSTREAM_CASE_SERVICE      = "http://127.0.0.1:8081"
$env:UPSTREAM_REVIEW_SERVICE    = "http://127.0.0.1:8083"
$env:UPSTREAM_ANALYTICS_SERVICE = "http://127.0.0.1:8084"
$env:UPSTREAM_AGENT_SERVICE     = "http://127.0.0.1:8001"
$env:INTERNAL_TOKEN = "dev-internal-token-2026"
go run .
```

> `UPSTREAM_<服务名>` 优先级最高，服务名中的 `-` 写成 `_`，例如 `case-service` → `UPSTREAM_CASE_SERVICE`。

### 3. Docker 部署（compose 已默认使用 Go 网关）

```bash
docker compose up -d --build api-gateway
docker compose logs -f api-gateway
curl http://localhost:18080/actuator/health
```

服务名、容器名、宿主机端口（`18080 -> 8080`）与原 Java 版完全一致，前端和其它服务无感知。

## 配置

默认路由表内置在 `config.go`，迁移自原 Spring Cloud Gateway 配置（包括 `/api/cases/alerts`、`/api/cases/trends/**` 这类先于通配路由的细节顺序）。

需要改路由时，复制 `config.example.json`，用 `GATEWAY_CONFIG` 指向它；JSON 只需写要覆盖的字段。

```json
{
  "cors": { "allowedOriginPatterns": ["https://admin.example.com"] },
  "routes": [
    {
      "id": "agent-service-route",
      "paths": ["/api/agent/**"],
      "upstream": "nacos://agent-service",
      "stripPrefix": "/api/agent",
      "addPrefix": "/v1"
    }
  ]
}
```

### 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `GATEWAY_ADDR` | 空（全部网卡） | 监听地址 |
| `GATEWAY_PORT` | `8080` | 监听端口 |
| `GATEWAY_CONFIG` | 空 | JSON 配置文件路径 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000,http://localhost:8081` | 逗号分隔，支持 `*` 通配 |
| `CORS_ALLOW_CREDENTIALS` | `true` | 是否允许携带凭证 |
| `NACOS_SERVER_ADDR` | `nacos:8848` | Nacos 地址，可不带 `http://` |
| `NACOS_NAMESPACE` | 空 | Nacos 命名空间 |
| `NACOS_DISCOVERY_ENABLED` | `true` | `false` 时使用静态地址表 |
| `NACOS_REFRESH_SEC` | `5` | 实例列表缓存时间 |
| `UPSTREAM_<SERVICE>` | — | 覆盖某个服务的上游地址，优先级最高 |
| `INTERNAL_TOKEN` | 空 | 注入 `/api/agent/**`、`/ws/agent/**` 的内部令牌 |

服务端兜底地址（Nacos 不可达时使用）默认是 compose 内的服务名：
`auth-service:8082`、`case-service:8081`、`review-service:8083`、`analytics-service:8084`、`report-service:8085`、`agent-service:8001`。

### 调试端点

| 路径 | 用途 |
|---|---|
| `GET /actuator/health` | 存活检查 |
| `GET /actuator/info` | 版本信息 |
| `GET /actuator/gateway/routes` | 当前生效的路由表（排查路由问题很省事） |

注意 `/health` 仍按 Java 配置代理到 `case-service`，没有改动其含义。

## 测试

```bash
cd gateway-go
go vet ./...
go test ./...
go test -race ./...   # 需要 cgo/gcc
```

覆盖了：PathPattern 匹配与路由优先级、agent 路径重写、可信头剥离/注入、CORS 预检、Host 保持、`traceparent` 透传、404/502、Nacos 缓存与 stale-on-error、WebSocket 双向透传。

## 与已删除的 Java 版的差异（供对照）

- **不向 Nacos 注册自身**：网关只做客户端，仓库里没有服务依赖它的注册信息。
- **不读取 Nacos 配置中心**：Java 版的 `optional:nacos:api-gateway.yaml` 在本仓库没有发布任何配置，路由改由内置表 + JSON 覆盖。
- **未实现 Nacos 鉴权 / 自定义分组**：当前 compose 里 `NACOS_AUTH_ENABLE=false` 且使用 `DEFAULT_GROUP`；若开启鉴权，需要在 `discovery` 配置里补用户名密码。
- **不导出自身 OTel span/metrics**：只生成/透传 `traceparent`，下游仍能串起同一条 trace；若需要网关自己的 span，可后续接 `otel-go`（会引入依赖）。
- **限流仍在 agent-service**：Java 网关本身没有限流配置，README 里的“Redis 限流”指的是 agent-service 的滑动窗口。
- **日志写 stdout**：不再生成 `logs/api-gateway.log`，容器场景用 `docker logs` 更直接。
