# 答辩演示操作手册（DEMO_SCRIPT）

> 适用版本：c3863dd 起（含 OTel 链路追踪与演示样例文件）
> 运行形态：**中间件容器化 + 业务服务本机运行**（dev 模式），全量 compose 仅用于发布彩排
> 目标时长：**6 分钟**（含开场与收尾），硬上限 8 分钟

---

## 0. 一页速览

| 步 | 内容 | 页面/入口 | 预计 | 关键看点 |
|----|------|-----------|------|----------|
| S1 | 开场：架构一页图 | 投影 PPT/README 架构图 | 30s | 6 Java + 2 Python + 前端，网关统一入口 |
| S2 | 登录 | http://localhost:3000/login | 15s | JWT 签发，跳转 Dashboard |
| S3 | 患者档案 + 历史诊断 | 顶部导航「患者档案」「历史诊断」 | 60s | 3 位患者、36 条病例、风险分级 |
| S4 | 置信度分析 + 风险告警 | 「置信度分析」「风险告警」 | 45s | 趋势折线、聚类分布、高危告警 |
| S5 | 心电分析（真实推理） | 「Agent 诊断」→ 心电分析 | 120s | 上传 .dat → 波形 → AI 判 V 室速 0.999 HIGH |
| S6 | Agent 智能诊断（LLM） | 同页多智能体面板（自动触发） | 90s | 分诊→分析→反思→辩论→解释→复核→随访 |
| S7 | 链路追踪 | http://localhost:16686 | 45s | 一条 trace 贯穿 gateway→auth→case→ai-inference |
| S8 | 收尾 | — | 15s | 工程化清单（CI/测试/可观测性/租户隔离） |

**总预算：约 6 分钟**（彩排实测基础耗时见第 5 节）。

---

## 1. 演示前 30 分钟预检（必做）

### 1.1 起环境

```powershell
# ① 中间件（共享栈，7 个目录 / 8 个容器）
# 在 C:\Machines\Docker\stacks\docker-services 下逐个启动：
#   postgres / redis / rabbitmq / mongodb / nacos / neo4j / observability
# 每个目录里执行：docker compose up -d
docker ps --format "table {{.Names}}\t{{.Status}}"   # 应看到 8 个 Up (healthy)

# ② 业务服务（9 个，各开一个窗口，自动注入 .env）
powershell -File scripts/dev-up.ps1

# ③ 演示数据（幂等，可重复跑）
powershell -File scripts/seed-demo.ps1
```

### 1.2 一条命令验全链路

```powershell
# 端口全绿才能上台
@(3000,8000,8001,8080,8081,8082,8083,8084,8085,16686) | ForEach-Object {
  "{0} {1}" -f $_, (Test-NetConnection 127.0.0.1 -Port $_ -InformationLevel Quiet)
}

# 登录 + 病例历史
$t = (Invoke-RestMethod http://localhost:8080/api/auth/login -Method Post -ContentType 'application/json' -Body '{"username":"doctor","password":"123456"}').token
(Invoke-RestMethod "http://localhost:8080/api/cases/history?limit=3" -Headers @{Authorization="Bearer $t"}).Count   # 期望 3

# Agent（LLM）连通
(Invoke-RestMethod http://localhost:8001/health)   # llm_connected / rag_ready / memory_ready 均为 true

# Jaeger 有数据（最近应能看到 8 个服务）
(Invoke-RestMethod "http://localhost:16686/api/services").data
```

### 1.3 素材就位

| 素材 | 路径 | 用途 |
|------|------|------|
| 室速样例 `demo-vt.dat` | `docs/demo-assets/` | S5 主演示文件（实测判 V/室速 0.999 HIGH） |
| 正常样例 `demo-normal.dat` | `docs/demo-assets/` | 可选对比（实测判 N 正常 0.999 LOW） |
| 低置信度样例 `demo-review.dat` | `docs/demo-assets/` | 可选：演示"低置信度挂起人工复核"分支 |
| 备份视频 | 自行录制，≥ 5 分钟 | 现场故障兜底（见第 8 节） |
| 浏览器标签页 | 3000 / 16686 各开一个 | 减少现场输入 |

> 样例文件由 `python scripts/make-demo-ecg.py` 从 MIT-BIH SVDB 真实记录裁剪生成（10 秒，128Hz，format 212），非真实患者数据。

### 1.4 浏览器预置

- 打开 http://localhost:3000/login，**不要预先登录**（S2 现场登录更有说服力）
- 打开 http://localhost:16686，Service 下拉先不要选（S7 现场操作）
- 缩放 100%，关闭无关标签页；F11 全屏

---

## 2. 演示脚本（逐步）

### S1 开场（30s，不碰电脑）

**话术要点**
> "基层缺心电判读能力，我的系统做三件事：AI 判读 —— 多智能体会诊 —— 医生复核闭环。架构上 6 个 Spring Boot 业务微服务 + 2 个 Python AI 服务（推理 + LangGraph 多智能体），网关统一入口，Nacos 注册，PostgreSQL/Redis/MongoDB/RabbitMQ/Neo4j 全容器化，OpenTelemetry + Jaeger 全链路追踪。"

**不要**在开场展开技术细节，把时间留给演示。

---

### S2 登录（15s）

**操作**
1. 页面：`http://localhost:3000/login`
2. 用户名 `doctor`，密码 `123456` → 点「登录」

**预期**
- 跳转 http://localhost:3000/（Agent 诊断页），右上角显示医生信息
- 登录耗时 < 1s

**话术**
> "医生账号登录，JWT 签发，角色 DOCTOR、租户 HOSPITAL-001 —— 系统是多租户的，医生只能看到本院数据。"

**失败应对**
- 提示"账号或密码错误"：demo 库被改过 → 重跑 `scripts/seed-demo.ps1` 会重置 sys_user（schema.sql 带 ON CONFLICT 更新）
- 一直转圈：8080 网关未起 → 看网关窗口日志

---

### S3 患者档案 + 历史诊断（60s）

**操作**
1. 顶部导航「患者档案」（/patients）
2. 切到「历史诊断」（/history），搜索框输入 `PT-DEMO` 或 `张伟`

**预期**
- 患者档案：张伟 / 王芳 / 李强 3 位（PT-DEMO-001~003）
- 历史诊断：36 条病例记录，含风险等级（LOW/MEDIUM/HIGH）与预测类别（N/S/V）

**话术**
> "演示数据是真实 MIT-BIH 心律片段导入的 36 条病例。历史页能看到每次诊断的模型版本、置信度、时延 —— 注意这里有 latencyMs 字段，推理时延是入库的，不是口头说的。"

**失败应对**
- 空列表：`seed-demo.ps1` 没跑 → 现场跑一次（2s）；仍空则查 PG：`docker exec dev-postgres psql -U fhg -d fhgnet_case -c "select count(*) from ecg_case_result"`

---

### S4 置信度分析 + 风险告警（45s）

**操作**
1. 「置信度分析」（/trends）：看趋势折线 + 聚类分布
2. 「风险告警」（/alerts）：看高危告警列表

**预期**
- 趋势页：近 12 天诊断量/置信度趋势折线，聚类饼图（N/S/V 分布）
- 告警页：12 条告警，HIGH 风险标红

**话术**
> "analytics 服务做趋势与聚类；告警按风险等级聚合。低置信度（<0.85）会自动挂起转人工复核 —— 这是系统的安全底线。"

**失败应对**
- 页面 403：analytics 的 Feign 权限查询挂了（历史上踩过）→ 重启 analytics 窗口
- 页面空白但接口 200：前端渲染问题，直接跳过本步（非关键路径）

---

### S5 心电分析：真实推理（120s，全场重点）

**操作**（「Agent 诊断」首页 → 左侧选「心电分析」）

1. **患者信息**卡片：患者编号输入 `PT-DEMO-001`（或从下拉选「张伟」）→ 点「加载患者」
2. **记录文件**卡片：点「上传 .dat 文件」→ 选 `docs/demo-assets/demo-vt.dat` →（起点/时长留空，默认解析完整 10 秒）→ 点「**解析记录**」
3. **波形预览与控制**：自动出现双导联波形（10s / 1280 点），R 波标记、RR 间期统计
4. 展开「**推理分析**」→ 点「**执行 AI 推理**」

**预期**
- 解析成功提示："记录加载成功：demo-vt（1280 点, 128Hz）"
- 波形：宽大畸形的快速心室波（室速形态），R 波数量与均值 RR 有值
- 推理结果：**V / Ventricular Ectopic（室性早搏），置信度 0.999，风险 HIGH，时延 ~50ms**

**话术**
> "这段来自 MIT-BIH 恶性室性异位搏动库，本身是一段室速发作。系统先解析 format 212 心电格式，前端做 R 波检测、RR 统计、窗口分段；推理走 case 服务 → ai-inference（1D-CNN 模型），50 毫秒判出 V 类——按 AAMI 五分类是「室性异位搏动」，置信度 99.9%，风险等级 HIGH。这里是**心搏级分类**，不是直接下心律失常诊断结论，最终诊断由医生复核确认。推理结果落 PostgreSQL，原始信号进 MongoDB，请求全链路带 trace。"

**失败应对**
- 「解析记录」无反应/报错：确认选的是 `demo-vt.dat`（不是 .hea）；刷新页面重来
- 「执行 AI 推理」按钮灰色：三个前置条件 —— 已解析（数据源=UPLOAD）、患者已填、信号 ≥64 点
- 推理 500：ai-inference 8000 端口挂了 → 看窗口；模型加载需 30-60s，刚启动就点会失败，等 /health 后再试
- **兜底**（前端故障时）：用 curl 走 API 演示同一条链路（命令见第 8.3 节）

---

### S6 Agent 智能诊断（90s，全场第二重点）

**操作**
1. 推理完成后 **500ms 内自动触发** Agent 多智能体流程（无需点击）
2. 左侧切到「**Agent 智能诊断**」面板（紫色按钮）
3. 观察进度条与步骤时间线，完成后：
   - 顶部摘要卡：分类/置信度/风险/随访类型
   - 诊断摘要 + 建议（LLM 生成的中文医学解释）
   - **诊断草稿**：可编辑，点「提交」写入诊断记录（含医嘱、随访计划）

**预期（实测，2026-11-16）**
- 步骤依次点亮：分诊 triage（~2s）→ 分析 analysis（~11s）→ 反思 reflection → 辩论 debate（~20s）→ 解释 explanation（~27s）→ 复核 review → 随访 followup → completed
- 全程 **约 28-29 秒**（DeepSeek 实时生成，进度条平滑推进）
- 完成后显示「诊断完成」+ 中文摘要（会引用 0.999 置信度与 HIGH 风险，给出急诊建议）

**话术**
> "这就是多智能体会诊：分诊智能体判断紧急程度，分析智能体调用 ECG 模型，反思智能体自检，辩论智能体扮演质疑者挑战结论（注意这里 debateOutcome 可能是 MODIFIED），解释智能体生成可读报告，复核智能体决定是否需人工，最后随访智能体给计划。每步都是独立 LLM 调用，LangGraph 状态机编排，SSE 实时推送。"
>
> "如果置信度低于阈值（0.85），复核环节会中断在 WAITING_HUMAN，等医生审核 —— 这就是人在回路。"

**可选分支（时间充裕时）**：用 `demo-review.dat` 再跑一次 → review 步骤停「**等待医生审核**」（实测 confidence 0 → 挂起）。演示 30s 即可，不必跑完整流程。

**失败应对**
- Agent 面板一直空白：Agent 诊断是**依赖本次推理结果**的，确认 S5 推理成功（面板会提示"请先完成一次分析"）
- 步骤卡在 triage/analysis 不动超过 60s：LLM 网络抖动 → 等 30s；仍卡住看 8001 窗口日志（DeepSeek 429/超时）
- 报"Redis 连接"类错误：agent-service/.env 的 REDIS_URL 必须是 6380（已修，勿改回 16379）
- **预算不够时**：说完"28 秒自动生成完整会诊"直接切 S7，不必等草稿提交

---

### S7 Jaeger 链路追踪（45s）

**操作**
1. 切到浏览器标签 http://localhost:16686
2. Service 选 `auth-service` → Operation `all` → 点「Find Traces」
3. 点最新一条（就是刚才 S5 的诊断请求，或 S2 的登录）
4. 展开 trace 瀑布图

**预期**
- 一条 trace 包含 3 个服务、40+ 个 span：`auth-service（鉴权/患者解析）→ case-service → ai-inference-service`（网关已改为 Go 版，只透传 traceparent，不产生自己的 span）
- 每个 span 有耗时；能看到 Feign 调用、JDBC、Redis 的子 span

**话术**
> "整条诊断链路一条 trace 串起来：网关鉴权、auth 患者解析、case 编排、Python 推理，耗时分布一目了然。这是用 OpenTelemetry Java Agent 零代码接入 + Python OTel SDK，统一上报 OTel Collector 再进 Jaeger。"
>
> "排查线上问题就靠它 —— 比如刚才 50ms 推理里，模型占多少、网络占多少，直接看。"

**失败应对**
- 列表为空：Service 选错（选 auth-service 不是 jaeger-all-in-one）；时间范围设 Last 1 Hour
- 完全没有服务：trace 上报断了 → 不要纠缠，跳过本步（说"链路追踪在日志里有记录"）
- Jaeger 打不开（16686 不通）：`cd C:\Machines\Docker\stacks\docker-services\observability && docker compose up -d` 重起（10s）

---

### S8 收尾（15s）

**话术**
> "工程化方面：GitHub Actions CI（Python/Vue/Java/Go 编译测试 + compose 校验）、agent-service 单测全绿、全服务 healthcheck、多租户 SQL 级隔离、JWT + 内部令牌 + 登录防爆破、Saga 补偿与幂等。代码已开源，README 里有完整部署说明。以上。"

---

## 3. 验收清单（上台前逐项打勾）

- [ ] 8 个中间件容器全部 `Up (healthy)`（含 jaeger，见 8.1）
- [ ] 9 个业务端口全部 True（3000/8000/8001/8080-8085）
- [ ] doctor/123456 能登录，右上角显示信息
- [ ] 历史诊断 ≥ 30 条；告警 ≥ 10 条；趋势图有折线
- [ ] `docs/demo-assets/demo-vt.dat` 在文件管理器可访问（提前记住路径）
- [ ] 用 demo-vt.dat 完整走通一次 S5 → S6（判 V 0.999、Agent 跑完）
- [ ] Jaeger 能查到 auth-service 的 trace，展开看到 3 个服务（网关为 Go 版，不产生 span）
- [ ] Agent /health 三项 true（llm_connected/rag_ready/memory_ready）
- [ ] 备份视频可播放（≥5 分钟，含完整 S2-S7）
- [ ] 浏览器只剩 3000 / 16686 两个标签，已退出登录态
- [ ] 关闭系统通知/微信/邮件弹窗；笔记本接电源

### 3.1 一键自动化验收（懒得手点时用）

浏览器点一遍的等价自动化脚本：`scripts/e2e-demo-check.mjs`。它用本机已装的 Chrome（或 Edge）跑完 S1→S8 全流程，
逐步截图并统计所有 4xx/5xx 与前端报错。

```powershell
# 一次性装依赖（装在任意目录均可，已装过跳过）
npm i -D playwright

# 在项目根执行（NODE_PATH 指向 playwright 的 node_modules；装在项目根则不需要）
node scripts/e2e-demo-check.mjs
# 若 playwright 装在别处：
# $env:NODE_PATH="D:/somewhere/node_modules"; node scripts/e2e-demo-check.mjs
```

判定标准：控制台最后一行输出 `全部断言通过`，退出码 0。截图与 `report.json` 在 `%TEMP%\edge-e2e`。

覆盖 18 项断言：登录跳转、导航渲染、患者档案（张伟/王芳/李强）、历史诊断、患者加载（编号不被改写）、
记录组解析（128Hz + 波形 canvas）、推理按钮可用、推理结果等级、Agent 入口、Agent 进度 100%、Agent 有结论文本、
任务看板/置信度分析/风险告警/建议管理/随访计划五个页面无异常，以及全程 API 无 4xx/5xx、无 pageerror。

### 3.2 全页面渲染审计与交互回归（答辩前各跑一次）

上面那个脚本验的是「演示流程跑得通」。这两个验的是「每个页面本身没问题」：

```powershell
$env:NODE_PATH="D:\e2e-tmp\node_modules"   # 换成你装 playwright 的目录
node scripts/ui-audit.mjs        # 14 个页面 × 3 种视口，查排版/请求/控制台
node scripts/ui-interact.mjs     # 30 个交互用例，逐个点按钮验请求链路
```

`ui-audit.mjs` 逐页检查 11 项：路由守卫、标题、横向溢出、元素越界、文字压盖（用真实文字矩形比对）、
`undefined/NaN/[object Object]` 脏文案、裂图、过小可点元素、白屏、接口 4xx/5xx（含 HTTP 200 但业务码非 200）、
console 报错。输出 `%TEMP%\edge-ui-audit\*.png` 与 `ui-audit.json`。

`ui-interact.mjs` 覆盖搜索、筛选、翻页、切页签、展开详情、空表单校验、原值保存等 30 个用例，
**只做只读交互**，不会改动演示数据。输出 `ui-interact.json`。

两个脚本都要求最后一行 `问题 0` / `失败 0`。


**注意**：脚本会真实跑一次推理 + 一次 Agent 会诊，因此会新增 1 条病例。验收完清理：

```powershell
docker exec dev-postgres psql -U fhg -d fhgnet_case -c "DELETE FROM ecg_case_signal WHERE biz_request_id IN (SELECT biz_request_id FROM ecg_case_result WHERE created_at > now() - interval '20 minutes'); DELETE FROM ecg_case_result WHERE created_at > now() - interval '20 minutes';"
```

已知无害项：控制台恒有 1 条 `Failed to load resource: 404`——是 `favicon.ico` 不存在，与功能无关。

---

## 4. 演示数据说明

| 数据 | 内容 | 来源 |
|------|------|------|
| 患者 | 张伟 PT-DEMO-001（高危史）、王芳 PT-DEMO-002、李强 PT-DEMO-003 | `docker/seed-demo.sql`，HOSPITAL-001 租户 |
| 病例 | 36 条（近 12 天，N/S/V 混合，含 HIGH/MEDIUM/LOW） | 同上，幂等 |
| 演示文件 | demo-vt（V/0.999/HIGH）、demo-normal（N/0.999/LOW）、demo-review（Q/0.0 → 人工复核） | `scripts/make-demo-ecg.py` 从 MIT-BIH SVDB 记录裁剪 |

> 曾用于联调的临时病例（sweep/rehearsal 类 requestId）已清理，库里只保留 seed 的 36 条 + 演示当天新产生的记录。

---

## 5. 彩排计时记录（实测基线）

> 2026-11-16 本机（i7 级 CPU / 32G），API 层实测；UI 操作另有 10-20% 点击/渲染开销。

| 环节 | 实测 | 说明 |
|------|------|------|
| 登录 | 0.20s | 网关 JWT + auth 查询 |
| 病例历史（10 条） | 0.27s | PG 查询 |
| 风险告警 / 聚类 / 模型统计 | 0.05s / 0.14s / 0.10s | |
| 任务看板 | 0.31s | |
| 心电推理（10s 记录） | **0.05s**（模型）| 端到端含落库 < 0.5s |
| Agent 全流程（DeepSeek） | **28.6s** | 7 个 LLM 步骤，SSE 推送 |
| Jaeger 查询 | < 1s | 数据已落 badger |

**UI 彩排建议**：自己完整点 2-3 遍，记录每遍总时长（目标 5:30-6:30）。易错点：
1. S5 忘记先「加载患者」→ 推理按钮灰色
2. 上传了 `.hea` 而不是 `.dat`
3. S6 在推理完成前切到 Agent 面板 → 显示"请先完成一次分析"，误导观众
4. S7 Jaeger Service 下拉选了 `jaeger-all-in-one`（空结果）

---

## 6. 常见故障速查

| 现象 | 原因 | 处理 |
|------|------|------|
| 前端 502 / 接口 503 | Java 服务冷启动 20-40s | 等 Nacos 注册完成，刷新 |
| 登录后所有页面 403 | analytics/report 的 Feign 直连地址丢失 | 重启对应窗口 |
| 推理 500 且日志 duplicate key | requestId 重复（幂等保护） | 正常现象，重新加载页面再点 |
| Agent 一直 RUNNING 无输出 | DeepSeek 网络抖动 | 等 30s；不行就跳过 Agent 步骤 |
| Jaeger 容器 Exited (1) | badger 卷权限（已修：user: "0"） | `cd C:\Machines\Docker\stacks\docker-services\observability && docker compose up -d` |
| Docker Desktop 引擎崩（pipe 找不到） | 并发构建压垮 | 重启 Docker Desktop，等 10-30s，只单进程构建 |
| 中文变 `?` | PS 5.1 管道 GBK | 不要用管道喂中文给 docker exec，用 docker cp + psql -f |

---

## 7. 备份视频要求（务必录制）

- **时长**：5 分钟，覆盖 S2 → S7 全流程（含一次真实推理 + Agent 完整跑完）
- **录制方式**：OBS / Win+G，1080p，录完自己完整看一遍
- **存放**：本地 + U 盘各一份（现场断网/引擎崩溃直接播）
- **播放位置**：答辩 PPT 备一页"演示备份"，标题写"实时演示（录屏）"

---

## 8. 兜底演示（前端不可用时的 API 路径）

### 8.1 若 Jaeger 挂了（重建，10 秒）

```bash
cd C:\Machines\Docker\stacks\docker-services\observability && docker compose up -d
curl -s http://localhost:16686/api/services   # 期望含 auth-service 等
```

### 8.2 若前端 3000 挂了

```bash
cd web-app && npm run dev   # 或 npm run build && npx vite preview
```

### 8.3 纯 API 演示（终端投屏也能讲清链路）

```powershell
$t = (Invoke-RestMethod http://localhost:8080/api/auth/login -Method Post -ContentType 'application/json' -Body '{"username":"doctor","password":"123456"}').token

# 病例历史
Invoke-RestMethod "http://localhost:8080/api/cases/history?limit=5" -Headers @{Authorization="Bearer $t"} | Format-Table requestId,predictedLabel,confidence,riskLevel,latencyMs

# 真实推理（需先有 signal 的 JSON 文件；可用 scripts 下样例生成）
# 结果应含 "predictedClass":"V","confidence":0.999,"riskLevel":"HIGH"
```

> 提示：API 兜底要提前演练一遍，别现场第一次敲。
