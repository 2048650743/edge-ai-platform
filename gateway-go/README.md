# gateway-go — 极简 API 网关

用 **Go 标准库**写的 API 网关：两个文件、零第三方依赖、单个静态二进制。

它的职责只有四件：

1. 按路由表把请求转发给对应服务（`httputil.ReverseProxy`）
2. 从 Nacos 取服务实例地址（取不到就退回静态地址）
3. 处理 CORS 预检
4. 剥离客户端伪造的可信头，只给 agent 路由注入内部令牌

负载均衡、重试、熔断这些不在这里做——由 Compose 里的单实例服务或后续基础设施承担，
保持代码短、逻辑直白、便于讲解。

## 代码结构

```
gateway-go/
├── main.go        # 配置、路由表、启动、健康检查
├── proxy.go       # 转发、路由匹配、CORS、可信头、Nacos 解析
├── gateway_test.go
└── Dockerfile     # scratch 镜像
```

生产代码约 600 行（含注释），其中：

| 部分 | 大约行数 |
|---|---|
| 路由表 + 默认配置 | 120 |
| Nacos 解析（带缓存 / 静态回退） | 150 |
| 转发 + 路由匹配 + 路径重写 | 90 |
| CORS + 可信头 | 70 |
| 启动 / 健康检查 | 100 |

## 路由表

路由按声明顺序匹配，第一条命中即生效。和原 Spring Cloud Gateway 的
`application.yml` 一一对应。

| 前缀 | 上游服务 | 说明 |
|---|---|---|
| `/api/auth/**` | auth-service | |
| `/api/reviews/**` | review-service | |
| `/api/cases/alerts`、`/api/cases/alerts/**` | case-service | 必须先于 `/api/cases/**` |
| `/api/cases/trends/**`、`/api/cases/clusters`、`/api/cases/models/**` | analytics-service | |
| `/api/cases/*/report`、`/api/cases/*/signal`、`/api/cases/*/explain`、`/api/cases/*` | case-service | 单段通配 |
| `/api/cases/**` | case-service | |
| `/api/patients/**`、`/api/devices/**`、`/api/collections/**`、`/api/advice/**`、`/api/feedback/**`、`/api/followups/**`、`/api/diagnosis/**`、`/api/worklist/**` | case-service | |
| `/health` | case-service | |
| `/api/agent/**` | agent-service | 转发前把 `/api/agent` 换成 `/v1` |
| `/ws/agent/**` | agent-service | WebSocket |

路径匹配支持三种写法：

- `/x/**`：前缀，匹配 `/x` 和 `/x/...`
- `/x/*`：单个路径段
- `/x`：精确匹配

## 服务地址从哪来

优先级从高到低：

1. `UPSTREAM_*` 环境变量（本地开发最方便）
2. Nacos 实例列表
3. 代码里的静态地址（Compose 服务名）

例如：

```bash
# 把 auth-service 指到本机 8082
UPSTREAM_AUTH_SERVICE=http://127.0.0.1:8082
```

Nacos 用 v1 OpenAPI：

```
GET /nacos/v1/ns/instance/list?serviceName=auth-service&healthyOnly=true
```

结果缓存 `NACOS_REFRESH_SEC` 秒；Nacos 抖动时先用旧结果，没有旧结果再退回静态地址。

## 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `GATEWAY_PORT` | `8080` | 监听端口 |
| `GATEWAY_ADDR` | 空（全部网卡） | 监听地址 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000,http://localhost:8081` | 逗号分隔 |
| `NACOS_SERVER_ADDR` | `nacos:8848` | Nacos 地址 |
| `NACOS_NAMESPACE` | 空 | Nacos 命名空间 |
| `NACOS_DISCOVERY_ENABLED` | `true` | `false` 时只用静态地址 |
| `NACOS_REFRESH_SEC` | `5` | 实例缓存时间 |
| `INTERNAL_TOKEN` | 空 | 注入给 agent 路由的内部令牌 |
| `UPSTREAM_<服务名>` | — | 直接指定某个服务的地址 |

## 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/actuator/health` | 健康检查，返回 `{"status":"UP"}` |
| `-healthcheck` | 命令行参数 | 容器健康检查，无需 curl |

## 可信头规则

- 所有请求：删除 `X-Internal-Token` 和 `X-Tenant-Id`（防止外部伪造）
- `/api/agent/**`、`/ws/agent/**`：注入网关持有的 `INTERNAL_TOKEN`
- 其余请求：不带内部令牌

这等价于原 Java 的 `TrustedHeaderFilter`。

## 本地运行

要求 Go 1.23+。

```bash
# 只用静态地址
NACOS_DISCOVERY_ENABLED=false go run .

# 连本机 Nacos
NACOS_SERVER_ADDR=127.0.0.1:8848 go run .
```

```bash
go test ./...
```

测试覆盖：路径匹配、路径重写、CORS 白名单、Nacos 解析与静态回退、
可信头剥离/注入、真实转发链路（含 SSE 逐块下发和 WebSocket 101 升级）。

## 部署

```bash
docker build -t api-gateway .
```

镜像基于 `scratch`，只包含一个静态二进制和证书，约 15 MB，启动毫秒级。

## 与旧 Java 版本对比

| | 旧 Java（Spring Cloud Gateway） | 现在（Go 标准库） |
|---|---|---|
| 代码 | 127 行 yml + 65 行 Filter + 74 行 pom | 2 个 Go 文件 |
| 依赖 | Spring Boot/Cloud、Nacos Starter | 标准库 |
| 启动 | 20–40 秒 | 毫秒级 |
| 镜像 | 数百 MB | 约 15 MB |
| 路由 | yml 声明 | 代码里的路由表 |
| 服务发现 | Nacos Starter | 80 行 Nacos 轮询 |
| CORS / 可信头 | 框架 + Filter | 70 行中间件 |

代码看起来比 Java 的 yml 多，是因为“配置”和“服务发现”在 Java 里由框架隐藏，
这里显式写出来了；好处是每一行都能讲清楚，且运行时不背 JVM 的包袱。
