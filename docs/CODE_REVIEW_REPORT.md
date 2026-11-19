# 代码整改报告（毕业设计工程化）

> 日期：2026-11-16（第三轮更新）
> 范围：edge-ai-platform 全仓库（6 个 Java 微服务 + 2 个 Python 服务 + Vue 前端 + 部署编排）
> 依据：三份独立深度代码审查（agent-service / Java 微服务 / 前端与部署），合计 70 条问题，去重后约 30 个独立项

---

## 一、本阶段已完成（均通过验证）

### 1. 部署与可复现性

| 项 | 内容 | 验证 |
|----|------|------|
| 配置外置 | `agent-service/app/config.py` 改为读环境变量 + `.env`（字段名即变量名），移除硬编码 DeepSeek Key，缺失 key 启动即失败 | 导入 + 环境变量覆盖实测通过 |
| 环境模板 | 新增根 `.env.example`（17 个变量分组注释），`cp .env.example .env` 即用 | compose 读取验证 |
| 一键文档 | 新增根 `README.md`：Mermaid 架构图、三步启动、17 服务端口表、演示账号（admin/doctor，密码 123456）、FAQ | — |
| 数据库镜像统一 | 全栈 compose 的 postgres 统一为 `pgvector/pgvector:pg16`；`docker/init-databases.sql` 自动 `CREATE EXTENSION vector` | compose config 通过 |
| 健康检查 | 6 个 Java 服务 + agent-service + web-app 增加 healthcheck（17 服务中 15 个带探针） | `docker compose config -q` 通过 |
| 启动顺序 | `depends_on` 全部由 `service_started` 升级为 `service_healthy`，消除网关抢跑导致的 503/首屏 502 | 同上 |
| 无效配置清理 | 删除 agent-service 在 dev compose 中不生效的 `deploy.replicas/resources`，改 `restart: unless-stopped` | — |
| 密码变量化 | 5 个 Java 服务的 `DB_PASSWORD` 改为 `${DB_PASSWORD:-fhg123}` | — |
| 构建产物排除 | 新增 `agent-service/.dockerignore`（排除 .venv/tests/smoke 脚本） | — |

### 2. 安全加固

| 项 | 内容 | 验证 |
|----|------|------|
| 匿名接口收敛 | review-service `/api/reviews/**`、report/analytics `/api/cases/**` 由 `permitAll` 改为 `authenticated` | 编译通过 |
| 内部令牌认证 | 上述三服务 + auth-service 的 `JwtAuthenticationFilter` 支持 `X-Internal-Token` → `ROLE_INTERNAL`（agent-service 出站自动携带） | 编译通过 |
| 去除全局租户兜底 | 删除"无 token 即 GLOBAL 租户"逻辑，匿名请求由 Spring Security 返回 401 | 编译通过 |
| JWT 密钥统一 | review/report/analytics 的 `JwtUtils` 移除源码默认密钥，改为 fail-fast；三服务 yml 补 `app.security.jwt.secret=${JWT_SECRET}` | 编译通过 |
| 内部令牌去默认值 | 网关、case-service、FeignConfig 不再写死 `dev-internal-token-2026`，统一由 compose/.env 注入 | 编译通过 |
| 注册角色收口 | 公开注册强制 `PATIENT`，仅管理员可指定 `DOCTOR` | 编译通过 |
| 匿名用户接口关闭 | `/api/auth/users/**`、`/api/auth/resolve-patient` 移出匿名白名单；resolve-patient 增加 DOCTOR/ADMIN/INTERNAL 校验 | 编译通过 |
| 跨租户越权修复 | `getHistoryWithFilters` 无论是否带 patientId 都强制租户过滤（原实现带 patientId 可跨租户读病例） | 编译通过 |
| 角色校验补齐 | 医嘱创建、工作列表/批量处理、患者信息更新、诊断记录写入/备注增加 `@PreAuthorize` | 编译通过 |

### 3. 架构正确性

| 项 | 内容 | 验证 |
|----|------|------|
| 异步诊断真正生效 | lifespan 中启动 `start_workers()`（此前只 import 未调用，任务永远停在 QUEUED），shutdown 取消 | 导入 + 测试通过 |
| 阻塞调用移出事件循环 | RAG rerank（CrossEncoder CPU 推理）改用 `asyncio.to_thread` | 导入 + 测试通过 |
| Saga 补偿修复 | `clear_memory` 键前缀改为与 `short_term.py` 一致（原前缀导致回滚永远删不到数据） | 导入通过 |
| Saga 状态瘦身 | `_persist_saga` 序列化前剔除 signal 等大字段，避免每步写数 MB JSON 进 Redis | 导入通过 |
| pgvector 兼容修复 | `create_extension=False`（绕开 asyncpg 多语句限制）+ filter 平铺直传 | 冒烟测试 5 项全通过 |

### 4. 代码整洁与工程标配

| 项 | 内容 | 验证 |
|----|------|------|
| 调试代码清理 | 删除 agent-service `main.py` 与 web-app `agent.ts/agentStore.ts` 中的 7777 debug 打点（含患者标识上报） | 导入 + 构建通过 |
| 测试转绿 | 修复 2 个失效用例（analysis 的 ReAct mock、followup 规则断言），`pytest` 6 passed | 实测通过 |
| CI | 新增 `.github/workflows/ci.yml`：agent-service pytest、web-app build、6 个 Java 服务 compile、两套 compose 校验 | — |
| LICENSE | 新增 MIT LICENSE（含医疗免责声明） | — |
| 仓库卫生 | `.gitignore` 移除 `*.md`/`*.ps1` 全局忽略（README 与启动脚本入库），改为精确忽略个人面试资料 | `git ls-files` 验证 |
| 前端异常兜底 | 增加全局 `errorHandler` + `unhandledrejection` + 路由 404 兜底 | 构建通过 |

### 5. 数据链路与安全收尾（2026-11-16 第二轮）

| 项 | 内容 | 验证 |
|----|------|------|
| analytics 调用链路修复 | CaseServiceClient 的 `/api/cases/risks`、`/api/cases/results` 等错误路径改为 case-service 实际存在的 `/api/case/*` 内部接口（原 404 被 catch 成空列表）；默认 URL `localhost:8081` 改为 `case-service:8081` | 编译通过 |
| Feign 内部令牌统一 | analytics/report 新增 `FeignInternalTokenConfig`：出站自动携带 `X-Internal-Token` + 转发 `X-Tenant-Id`；修复 batch 3 收紧 `/api/auth/users/**` 后 report/analytics 的 CustomUserDetailsService 匿名查用户 401 的回归 | 编译通过 |
| Sentinel 配置修正 | 根级 `sentinel:`（无效前缀）改为 `spring.cloud.sentinel.*`；因编排中无 dashboard，默认 `${SENTINEL_ENABLED:false}` 关闭，`feign.sentinel.enabled` 同开关 | 编译通过 |
| token 撤销机制生效 | 登录/刷新时把 access+refresh token key 写入 `auth:user-tokens:{username}` 集合（TTL 7 天），`revokeAllTokensByUsername` 从空转变为可用；logout 同步移除集合成员 | 编译通过 |
| 登录防暴力破解 | 连续失败 ≥5 次按用户名锁定 15 分钟（Redis 计数，429 返回剩余分钟数）；`LoginRequest` 增加 `@Valid` 校验（非空/长度） | 编译通过 |

### 6. 提交记录

```
01be859 fix(saga): 修正补偿键前缀并避免把整段心电信号写入 Redis
603f52f security/fix: 修复越权与"假异步"，补齐前端异常兜底
bb258ef chore(web-app): 移除 7777 调试打点与死代码引用
9bcc910 chore: 清理调试代码、修复测试并补齐开源项目标配
6db4d33 security: 收敛匿名接口、统一 JWT/内部令牌策略
66dae1f chore: 补齐服务健康检查与启动顺序（开源级工程化第二批）
5489102 chore: 开源级工程化第一批（配置外置 / 文档 / 一键部署基础）
c4b501c fix: pgvector 冒烟测试暴露的两个问题
b165329 feat: agent-service 向量库 ChromaDB 迁移至 pgvector
```

---

## 二、尚未完成（含原因与建议）

### 🔴 需要完整运行环境联调后再动

| 项 | 现状 | 风险 | 建议 |
|----|------|------|------|
| 租户插件 `IGNORE_TABLES` 覆盖业务表 | ✅ 已修复（见六、6.2）：忽略集清空 + GLOBAL 绕过，10 张业务表全部 SQL 级拦截 | — | — |
| Auth 服务 token 撤销机制 | ✅ 已修复（见一、5） | — | — |
| 登录暴力破解防护 | ✅ 已修复（见一、5） | — | — |

### 🟡 大工程，建议答辩前视时间安排

| 项 | 现状 | 建议 |
|----|------|------|
| 前端 Dashboard 巨型组件 | `Dashboard/index.vue` 1324 行，全仓约 200 处 `any`，`getEcgHistory()` 在 7 个视图重复实现 | 拆 `SignalPanel/ChartPanel/AgentPanel/ReviewPanel` + `useEcgDashboard()` 组合式函数；历史加载收敛到 store |
| 前端权限只在前端判断 | 路由守卫读 localStorage 的 `permissions`，改本地存储即可进 `/admin/access` | 进入敏感页前调 `/api/auth/me` 以后端为准 |
| 全链路集成测试 | 仅有 agent-service 单测（6 个），Java 服务 0 测试，无 e2e | 至少补：令牌中间件 401、signal 契约、Saga 补偿、幂等并发 |
| Sentinel 配置 | ✅ 已修复（见一、5） |
| analytics 调用链路 | ✅ 已修复（见一、5） |
| 模型文件治理 | `best_model.pth`（10MB）直接入库无 LFS；Android 依赖的 `assets/*.dat` 被 ignore | 模型走 LFS/对象存储；Android 演示数据入库或提供拉取脚本 |

### 🟢 可选优化

- ~~演示 seed 数据~~ ✅ 已完成（`docker/seed-demo.sql` + `scripts/seed-demo.ps1`，3 患者 36 病例）
- Java 运行时镜像从 `maven:3.9.9` 换 `eclipse-temurin:21-jre-alpine`（体积从 ~800MB 降到 ~200MB），全部服务 `USER` 非 root
- nginx 安全响应头（CSP/X-Frame-Options/gzip）
- 清理 5 个未引用前端依赖（chart.js、vue-chartjs、html2canvas、clsx、tailwind-merge）
- ~~Jaeger 配置 badger 持久化~~ ✅ 已配置并修复目录权限（见六、6.2）
- Swagger 默认关闭（`API_DOCS_ENABLED=false`）
- 内部模型价格表：评测看板的成本统计当前恒为 0 且按 GPT-4o 计价（应为 DeepSeek）

---

## 三、答辩前的推荐顺序

1. **P0（已完成）**：dev 环境全链路验证 + 演示手册 `docs/DEMO_SCRIPT.md` + 演示样例三份 + Jaeger/OTel/网关/Agent 链路修复（见六）
2. **P0（本人执行）**：按演示手册完整点击彩排 2-3 遍并计时；录制 5 分钟备份视频
3. **P1（已完成）**：租户插件 + token 撤销 + 登录限流（三块安全收尾）
4. **P2（视余力）**：Java 集成测试；全量 compose 发布彩排（答辩前 3-5 天，单进程构建）
5. **P3（按余力）**：Dashboard 拆分、镜像瘦身、nginx 安全头

---

## 四、环境与验证记录

- 验证时间：2026-11-16
- Java 编译：api-gateway / auth / case / review / analytics / report 全部 `mvn -DskipTests compile` 通过
- Python 测试：`pytest` 6 passed（agent-service，uv 管理 3.12.13）
- 前端：`npm run build` 成功
- 编排：`docker compose config -q`（全栈 + infra）通过
- pgvector 冒烟：写入 / 相似检索 / metadata 过滤 / 带分检索 / 计数 全部通过（infra postgres 5433）

---

## 五、2026-11-16 开发模式改造与全链路验证

背景：交付形态调整为“本人现场演示”（老师不自行部署），日常开发改为
“中间件容器化 + 业务服务本机运行”，全量 compose 保留为发布/彩排路径。

新增：
- ~~`docker-compose.dev.yml`：8 个中间件~~（2026-11-19 起中间件统一到本机共享栈
  `C:\Machines\Docker\stacks\docker-services`，该文件及 `docker-compose.infra.yml` 已删除）
- `scripts/dev-up.ps1` / `dev-down.ps1` / `load-env.ps1`：一键起停本机服务，自动注入 .env
- `docker/seed-demo.sql` + `scripts/seed-demo.ps1`：3 患者 + 36 条病例结果（幂等可重复执行）

修复（本机模式暴露的存量 bug，全量模式下同样存在）：
- **report-service `application.yml` 重复 `app:` 键**——YAML 解析即失败，服务从未成功启动过
- 5 个服务 `application-dev.yml` 的 Redis 端口过期（16379 → 6380）
- analytics / report / review 的 dev 配置缺 Feign 直连地址覆盖——本地解析不了容器主机名，
  权限查询失败被 catch 吞掉 → trends / clusters / models 全部 403
- seed 脚本中文乱码（PowerShell 管道 GBK 编码 → 改用 docker cp + psql -f）
- ai-inference venv 重建后缺 `pkg_resources`（opentelemetry 0.45b0 依赖，setuptools 82 起移除）
  → requirements 锁定 `setuptools<82`
- agent-service 配置默认 Redis 端口同步为 6380
- agent-service Dockerfile apt 步骤加重试（构建时 debian CDN 502）

验证记录（本机模式，9/9 服务就绪）：
- 中间件 8/8 healthy；admin / doctor 登录正常（JWT + 角色 + 租户）
- seed 数据：中文姓名正确；history / alerts / trends / clusters / models-stats 全部有数据
- 真实诊断全链路：合成 ECG（1500 点×2 导联）→ 网关 → case-service → ai-inference(mortis-main)
  判 V / 室性异位搏动（室性早搏），置信度 0.998，耗时 139ms；PG 结果落库、Mongo 信号可回读
- agent-service 直连 /health：llm_connected=true，rag_ready=true

## 六、2026-11-16 第三轮：演示保障与链路修复

背景：交付形态定为“本人现场演示”，本轮聚焦演示可用性与端到端链路真实性，全部改动均在本机 dev 环境实测。

### 6.1 新增交付物

| 项 | 内容 | 验证 |
|----|------|------|
| 演示手册 | `docs/DEMO_SCRIPT.md`：8 步演示脚本（登录 → 患者档案 → 历史/趋势/告警 → 真实推理 → Agent 会诊 → Jaeger → 收尾）、预检清单、故障速查、API 兜底、备份视频要求 | 依代码路径逐步核对 + API 层彩排计时 |
| 演示样例 | `docs/demo-assets/`：从 MIT-BIH SVDB 真实记录裁剪 10 秒 ×3（`demo-vt` 判 V/0.999/HIGH、`demo-normal` 判 N/0.999/LOW、`demo-review` 低置信度挂起人工复核），`scripts/make-demo-ecg.py` 可复现生成 | 三份文件全部走网关推理实测：V 0.999 / N 0.999 / Q 0.000 |
| dev 链路追踪 | `.env` 增加 OTEL 变量；`scripts/dev-up.ps1` 自动挂 OTel Java Agent（`scripts/otel-javaagent.jar`，不入库）；Python 服务补 `OTEL_EXPORTER_OTLP_ENDPOINT=localhost:4317` | 一条 trace 覆盖 api-gateway → auth-service → case-service → ai-inference-service，42 spans |

### 6.2 本轮修复（均实测验证）

| 项 | 内容 | 根因 | 验证 |
|----|------|------|------|
| Jaeger 容器崩溃 | 两套 compose 的 jaeger 增加 `user: "0"`（原 UID 10001 写不了 root 属主的 badger 卷） | `mkdir /badger/key: permission denied` → Exited(1) | 重建后 UI 200，trace 正常落库 |
| Agent 链路经网关恒 401 | 新增网关 `TrustedHeaderFilter`：统一剥离外部伪造 X-Internal-Token / X-Tenant-Id，并对 `/api/agent/**`、`/ws/agent/**` 注入可信内部令牌 | `default-filters` 的 RemoveRequestHeader 在路由 SetRequestHeader 之后执行，注入值被剥离 | `/api/agent/health` 401→404（路由生效）；SSE 全流程通 |
| Agent 流式诊断 Redis 失败 | `agent-service/.env(.dev)` 的 `REDIS_URL` 16379 → 6380（旧端口残留） | 本地文件未随容器端口标准化更新 | SSE 首帧报 `Error 22 connecting to localhost:16379` → 修复后七步全部完成 |
| 异步分析受理 500 | `upsertQueuedRecord` 补写 `signal_hash` | 该列 NOT NULL，受理阶段即插入 QUEUED 记录但漏赋值 | 异步受理 QUEUED → MQ 消费 DONE，tenant/hash 均正确，61ms |
| 租户插件收口（原 P1 遗留） | `IGNORE_TABLES` 清空（schema 内 10 张表全部含 tenant_id），GLOBAL 租户在 `ignoreTable` 中绕过以保留 admin 跨租户视角 | 原忽略 6 张业务表，隔离仅靠手写条件 | 医生 36 条（注入 HOSPITAL-002 数据不可见）；admin 37 条可见；同步/异步/配额/趋势/看板全部正常 |
| 演示密码文档 | README/seed 脚本横幅与真实密码不一致的问题排查后确认为显示层干扰，磁盘文本与登录实测一致，无需改动 | — | 登录实测通过 |

### 6.3 本轮提交记录

```
c1b6744 fix(observability): 修复 Jaeger 持久化目录权限并在本机模式接通 OTel 链路
5e5192a fix(gateway): 修复 agent 路由内部令牌被默认过滤器剥离导致常量 401
04561c7 fix(case): 租户插件忽略表收口，异步受理补写 signal_hash
35359e5 docs(demo): 新增答辩演示手册与演示样例，同步整改报告
```

---

## 七、2026-11-16 第四轮：后端全端点巡检

巡检范围：网关 17 条路由对应的全部可访问端点（病例/患者/设备/采集/建议/反馈/随访/诊断/工作清单/复核），
逐条实测状态码与耗时。此轮为"接口层全覆盖"，用于补齐前三轮按链路验证留下的盲区。

### 7.1 本轮修复

| 项 | 内容 | 根因 | 验证 |
|----|------|------|------|
| 复核接口恒 403 | 新增 `review.config.FeignConfig`，服务间调用注入 `X-Internal-Token` | review-service 缺少 case-service 已有的 Feign `RequestInterceptor`，认证阶段调用 `/api/auth/users/username/{name}` 未带内部令牌被拒（403）→ `JwtAuthenticationFilter` 捕获异常 → SecurityContext 为空 → 全部 `/api/reviews/**` 对 doctor 与 admin 均 403 | 单条 403→404（该病例无复核记录，语义正确）；`/api/reviews/batch?requestIds=...` 403→200 且返回 `{requestId: reviewed}` 映射（History 页依赖） |

### 7.2 核查为非缺陷（未改动，避免过度工程）

| 现象 | 结论 |
|------|------|
| `GET /api/collections/patient/{id}` 对医生 403 "Cannot view other patient's collections" | 设计如此：该方法按 JWT 内 `patientId` 校验，端点归属患者端；前端医生侧不使用该接口 |
| `GET /api/patients/{不存在的ID}` 返回 200 并创建默认患者 | `getOrCreatePatient` 的显式设计（注释明示），上传新患者 ID 的建流程依赖该行为 |
| `GET /api/cases/{不存在ID}/report` 返回 404 `{"error":"Case not found"}` | 正确语义 |
| `GET /api/reviews/{requestId}` 单条 404 且 body 为空 | 无复核记录时返回 404；前端 Dashboard 对该函数只有 import、无调用（死导入），History 走 batch，无实际影响 |

### 7.3 记录但未处理（架构瑕疵，不影响演示）

- **report-service 孤例**：与 case-service 重复实现 `/{requestId}/report|signal|explain` 三个端点；网关
  `case-service-report-route` / `case-service-detail-route` 全部指向 case-service，report-service 虽注册进
  Nacos（7 个实例健康）但没有任何路由入口。功能由 case-service 完整提供，演示无影响；彻底处理需删除服务并
  同步 compose/compose.dev/README，答辩前风险大于收益，故保留。
- **未匹配子路径返回 500**：`case-service` 对不存在的 `/{id}` 子路径（如 `GET /api/patents`）抛出
  `NoResourceFoundException` 被兜底成 500 而非 404。前端不依赖该行为，未改动。

### 7.4 本轮提交记录

```
5c8fb1e fix(review): 补充 Feign 内部令牌拦截器，修复复核接口恒 403
```

---

## 八、2026-11-16 第五轮：浏览器端前后端交互自动化验收

前四轮均为接口/服务层验证，本轮补齐唯一空白——**真实浏览器交互**。用 Playwright 驱动本机 Chrome，
按 DEMO_SCRIPT 的 S1→S8 走完整流程，逐步截图并收集 console.error / pageerror / 所有 4xx-5xx。
脚本已入库：`scripts/e2e-demo-check.mjs`（18 项断言，可随时重跑）。

### 8.1 本轮发现并修复

| 项 | 现象 | 根因 | 验证 |
|----|------|------|------|
| Agent 卡在 36% | 进度条停在"自我反思"，150s 不动 | 反思步 `llm.with_structured_output()` 默认发 `response_format=json_schema`，DeepSeek 仅支持 `json_object`，稳定返回 400 `This response_format type is unavailable now` | 改 `method="json_mode"` + `_coerce_verdict` 解析；SSE 七步 28.1s 走完（reflection 11.6s 通过） |
| agent 查患者恒 500 | `query_patient_info` 对任何真实患者都报 `Server error '500'` | case-service 内部令牌分支在无 `X-Tenant-Id` 时不设 TenantContext → 兜底 DEFAULT 租户 → 查不到 → 自动建档 INSERT → 撞 `sys_patient` 唯一键 | 缺失时按 GLOBAL（与 review-service 一致）；不带租户头直连 8081 由 500→200 |
| 演示编号被当姓名 | 输入 `PT-DEMO-001` 后患者编号变成 `PGLOB-104347618773`，诊断不挂在演示患者名下 | 前后端均用前缀黑名单（`PHOSP-/PGLOB-/P-`）判定编号，`PT-DEMO-001` 不在名单 → 走姓名解析并自动建患者 | 两端统一改形态正则 `^[A-Za-z][A-Za-z0-9]*-[A-Za-z0-9]+(-[A-Za-z0-9]+)*$`；E2E 断言"输入框值未被改写"通过 |

连带清理测试期间产生的脏数据：2 个 `PGLOB-*` 患者账号、2 条 `sys_patient` 记录、1 条挂错患者的病例。

### 8.2 记录但未处理

| 现象 | 说明 |
|------|------|
| `RAG retrieval failed: The client must be instantiated by passing in token or setting CO_API_KEY` | 知识图谱重排用 CohereRerank，未配置 `CO_API_KEY`。已被 try/except 降级捕获，不阻塞诊断，仅影响解释的检索增强质量。答辩环境无 Cohere 账号，暂不引入新依赖 |
| 控制台 1 条 `Failed to load resource: 404` | `index.html` 引用 favicon 但仓库无该文件，与功能无关 |

### 8.3 自动化验收结果（18/18 通过）

```
S1 登录跳转          OK      S5c 记录解析        OK  canvas=1
S2 Dashboard 渲染    OK nav=9  S6a 推理按钮可用    OK
S3 患者档案          OK 张伟/王芳/李强   S6b 推理结果     OK  HIGH
S4 历史诊断          OK PT-DEMO  S7a 智能分析入口    OK
S5a 加载患者         OK 张伟   S7b Agent 100%     OK
S5b 编号未被改写      OK PT-DEMO-001   S7c Agent 有结论   OK  len=1021
S8a-S8e 五个功能页    OK      API 4xx/5xx 0 / pageerror 0
```

### 8.4 本轮提交记录

```
5af9cce fix(agent): 反思步骤改用 json_mode，修复 DeepSeek 400 导致流程停滞
98b2315 fix(case): 内部调用缺失租户头时按 GLOBAL 处理，修复 agent 查询患者 500
851a337 fix(case,web): 患者编号判定改为形态正则，修复演示编号被当作姓名解析
```

---

## 九、2026-11-16 第六轮：全页面 UI 审计与诊断术语纠正

### 9.1 起因

第五轮的 E2E 只验了「演示流程跑得通」，页面覆盖 9/14，且逐页断言仅判「文字长度 > 80 且无『加载失败』」，不足以回答「显示、请求、排版有没有问题」。本轮补两套独立的浏览器端验收。

### 9.2 新增脚本

| 脚本 | 作用 | 规模 |
|------|------|------|
| `scripts/ui-audit.mjs` | 全路由渲染审计，14 个页面 × 3 种视口 | 37 组页面检查 |
| `scripts/ui-controls.mjs` | 导出各页可交互控件清单，用于设计交互用例 | — |
| `scripts/ui-interact.mjs` | 逐页真实点击，验证请求链路 | 30 个用例 |

运行方式（Playwright 装在 `D:\e2e-tmp`，不污染项目依赖）：

```powershell
$env:NODE_PATH="D:\e2e-tmp\node_modules"
node scripts/ui-audit.mjs
node scripts/ui-interact.mjs
```

### 9.3 渲染审计检查项

不只是"页面有字"，逐项程序化判定：

1. 路由守卫是否放行（doctor 账号 11 页、admin 账号权限管理页、未登录页 2 页）
2. `document.title` 与路由 meta 是否一致
3. 横向溢出：`scrollWidth - clientWidth > 2px` 即失败
4. 元素越出视口右边界（排除被 `overflow:hidden` 祖先裁剪的、排除 `position:fixed` 浮层）
5. **文字压盖**：用 `Range.getClientRects()` 取真实文字矩形两两比对，交叠面积超过较小者 42% 判为压盖（按 DOM 盒子比对会产生大量误报，故不用）
6. 文案中出现 `undefined` / `NaN` / `[object Object]` / `Invalid Date`
7. 裂图（`img.complete && naturalWidth === 0`）
8. 可点元素尺寸 < 8×8（实际点不到）
9. 主内容区文字量下限（白屏检测）
10. 该页产生的 `/api` 请求：HTTP 4xx/5xx，以及 **HTTP 200 但业务 `code != 200`**
11. `console.error` 与未捕获异常

### 9.4 修掉的问题

| 问题 | 定位 | 根因 | 修复 |
|------|------|------|------|
| 768px 宽下所有页面横向溢出 10px | `web-app/src/layout/MainLayout.vue` | 顶部导航用 `md:flex`、底部标签栏用 `md:hidden`，768px 恰好命中 `md` 断点 → 10 个导航项挤进 768px，把右侧头像顶出视口 | 断点统一提到 `lg`（1024）；`nav-shell` 补 `min-w-0 overflow-x-auto` 兜底；logo 文字加 `truncate`，右侧头像容器 `flex-shrink-0` |
| 登录页 404 请求 | `web-app/index.html` | 未声明 favicon，浏览器自动请求 `/favicon.ico` | 内联 SVG data-URI 心电图标 + `theme-color` |
| 诊断标签中英混杂 | `web-app/src/utils/diagnosis.ts`<br>`case-service/.../DiagnosisLabelUtil.java` | 映射表只收录 `Supraventricular Tachycardia` 等旧命名，而实际数据是 `Supraventricular Ectopic`，未命中即原样返回英文；只有恰好等于 `Normal` 的才被翻成「正常」 | 建立统一映射，兼容新旧两套英文命名与中文自反，子串兜底取最长命中 |
| **诊断术语错误** | 同上 + `ai-inference-service/app/model_adapter.py` + 安卓 `DiagnosisUtils.java` | 把 S/V 写成「室上性心动过速 / 室性心动过速」。本系统做的是 AAMI **心搏级**五分类，S/V 指异位搏动（早搏），不是心动过速诊断 | 全链路改为「室上性早搏 / 室性早搏 / 融合搏动 / 无法判定」；推理服务输出改为 `Supraventricular Ectopic` / `Ventricular Ectopic`；演示讲稿同步改成「心搏级分类，最终诊断由医生复核」的准确口径 |

术语修正同时覆盖 `History` 筛选下拉、`Dashboard` 医生纠正下拉、趋势分析分组名（后端用中文 label 分组）——这三处原本各自硬编码，现在统一引用 `DIAGNOSIS_CLASS_OPTIONS` / `getDiagnosisLabelByClass`。

### 9.5 交互用例（30/30 通过）

| 页面 | 用例 |
|------|------|
| 历史诊断 | 关键词搜索（校验请求带 `patientId`、结果不混入他人）、重置筛选、疾病分类筛选、翻页、查看病例详情 |
| 置信度分析 | 选患者查询、切「分组分布」、切「风险结构」、刷新 |
| 风险告警 | 关键词搜索、拖动风险阈值、翻页、查看关联病例 |
| 患者档案 | 模糊搜索、展开全部记录、查看详情、切换每页条数 |
| 建议管理 | 查询患者建议、**空表单校验（断言不发出 POST）**、下拉选患者回填 |
| 随访计划 | 查询、**空表单校验** |
| 个人资料 | 原值保存资料（幂等，断言显示名未被改动）、重新加载 |
| 患者记忆 | 加载记忆（1029 字）、语义检索（1784 字，走 RAG + LLM） |
| 任务看板 | 筛选、展开条目 |
| 患者自测 | 搜索、类型筛选 |

写操作（下发建议、创建随访、改密码）只验证前端校验拦截，不真正落库，避免污染演示数据。

### 9.6 验证结果

```
ui-audit.mjs     37 组页面×视口检查，问题 0
ui-interact.mjs  30 个交互用例，失败 0
e2e-demo-check   18 项断言全过，26 次接口调用 4xx/5xx=0，console.error=0
vite build       构建成功
```

推理结果落库实测（`ecg_case_result` 最新一条）：`PT-DEMO-001 / V / Ventricular Ectopic / HIGH / 0.999`，与页面显示一致。

### 9.7 记录但未处理

| 现象 | 说明 |
|------|------|
| 1920px 下主内容区两侧留白较宽 | 布局用 `max-w-7xl`（1280px）居中，超宽屏两侧各留约 320px。属于常见后台布局取舍，非缺陷 |
| 8.2 记录的 favicon 404 | 本轮已修（见 9.4） |
| 知识图谱中仍保留 `Ventricular Tachycardia` 节点 | `agent-service/app/graph/medical_data.py` 是**疾病知识图谱**（VT 是真实心律失常病种，与心搏级分类不冲突），不应改 |
| `demo-vt.dat` 素材本身是室速片段 | 来源是 MIT-BIH 恶性室性异位搏动库，判 V 类（室性异位搏动）正确；讲稿已改为"心搏级分类"口径 |

