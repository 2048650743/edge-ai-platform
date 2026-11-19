# ============================================================
# 开发模式一键启动：中间件用本机共享栈（C:\Machines\Docker\stacks\docker-services），
# 业务服务本地运行
# 用法：powershell -File scripts/dev-up.ps1
#   可选：-SkipPython / -SkipJava / -SkipFrontend  跳过对应部分
# 每个服务开一个独立窗口，日志直接看窗口；关窗即停该服务
# ============================================================
param(
    [switch]$SkipPython,
    [switch]$SkipJava,
    [switch]$SkipFrontend
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

# ---------- 1. 注入 .env（JWT_SECRET / INTERNAL_TOKEN / LLM_* 等；已存在的环境变量优先） ----------
. (Join-Path $PSScriptRoot 'load-env.ps1')

# ---------- 2. 确保中间件在线（本机共享栈） ----------
$stackRoot = 'C:\Machines\Docker\stacks\docker-services'
foreach ($stack in @('postgres','redis','rabbitmq','mongodb','nacos','neo4j','observability')) {
    $dir = Join-Path $stackRoot $stack
    if (Test-Path (Join-Path $dir 'docker-compose.yml')) {
        Push-Location $dir
        docker compose up -d | Out-Null
        Pop-Location
    }
}
# 等 Nacos 就绪（服务注册依赖它，其他中间件服务会自行重试）
foreach ($i in 1..30) {
    $h = docker inspect --format '{{.State.Health.Status}}' dev-nacos 2>$null
    if ($h -eq 'healthy') { break }
    Start-Sleep 2
}
Write-Host '==> 中间件就绪（Postgres/Redis/RabbitMQ/MongoDB/Nacos/Neo4j/Jaeger/OTel）' -ForegroundColor Green

function Start-DevWindow([string]$Title, [string]$WorkDir, [string]$Command) {
    # 优先用 pwsh 7（默认 UTF-8、启动快），没装则退回 Windows PowerShell 5.1
    $shell = if (Get-Command pwsh -ErrorAction SilentlyContinue) { 'pwsh' } else { 'powershell' }
    Start-Process $shell -ArgumentList @(
        '-NoExit', '-Command',
        "`$host.UI.RawUI.WindowTitle = '$Title'; Set-Location '$WorkDir'; $Command"
    )
    Start-Sleep 2   # 错开启动，降低首次并发编译压力
}

# ---------- 3. Python 服务（各自 .venv；agent 自动读根目录 .env，无需额外注入） ----------
if (-not $SkipPython) {
    Start-DevWindow 'ai-inference :8000' "$PWD\ai-inference-service" `
        ".\.venv\Scripts\python -m uvicorn app.main:app --host 0.0.0.0 --port 8000"
    Start-DevWindow 'agent-service :8001' "$PWD\agent-service" `
        ".\.venv\Scripts\python -m uvicorn app.main:app --host 0.0.0.0 --port 8001"
}

# ---------- 4. Java 服务（profile=dev，中间件地址指向 localhost） ----------
# 若存在 OTel Java Agent jar，则挂上 → 全链路 trace 进 Jaeger（http://localhost:16686）
#   首次获取：curl -L -o scripts/otel-javaagent.jar \
#     https://repo1.maven.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/<版本>/opentelemetry-javaagent-<版本>.jar
#   jar 已在 .gitignore（*.jar），不入库；导出端点由 .env 的 OTEL_EXPORTER_OTLP_ENDPOINT 注入
$otelAgent = Join-Path $PSScriptRoot 'otel-javaagent.jar'
$javaArgs = ''
if (Test-Path $otelAgent) {
    $javaArgs = "'-Dspring-boot.run.jvmArguments=-javaagent:$otelAgent -Dotel.logs.exporter=none -Dotel.metrics.exporter=none'"
    Write-Host "==> OTel Java Agent 已启用：$otelAgent" -ForegroundColor Cyan
} else {
    Write-Host '==> 未找到 scripts/otel-javaagent.jar，Java 服务不带链路追踪（Python 服务不受影响）' -ForegroundColor DarkYellow
}
if (-not $SkipJava) {
    foreach ($svc in 'auth-service', 'case-service', 'review-service', 'analytics-service', 'report-service') {
        Start-DevWindow $svc "$PWD\$svc" "`$env:OTEL_SERVICE_NAME='$svc'; mvn spring-boot:run '-Dspring-boot.run.profiles=dev' $javaArgs"
    }
    # 网关最后启动（路由按需解析，但习惯上收尾）
    Start-DevWindow 'api-gateway :8080' "$PWD\api-gateway" "`$env:OTEL_SERVICE_NAME='api-gateway'; mvn spring-boot:run '-Dspring-boot.run.profiles=dev' $javaArgs"
}

# ---------- 5. 前端 ----------
if (-not $SkipFrontend) {
    Start-DevWindow 'web-app :3000' "$PWD\web-app" 'npm run dev'
}

Write-Host @'

==> 已启动（每服务一个独立窗口，首次 mvn 编译约 1-2 分钟/服务）：
  ai-inference-service  http://localhost:8000   （模型加载约 30-60s）
  agent-service         http://localhost:8001
  auth-service          http://localhost:8082
  case-service          http://localhost:8081
  review-service        http://localhost:8083
  analytics-service     http://localhost:8084
  report-service        http://localhost:8085
  api-gateway           http://localhost:8080
  web-app               http://localhost:3000   ← 浏览器从这里进
  Jaeger UI             http://localhost:16686  （链路追踪）
  RabbitMQ 管理台       http://localhost:15672  guest/guest

演示账号：admin / 123456 或 doctor / 123456
停止：逐个关窗口，或运行 scripts/dev-down.ps1
'@ -ForegroundColor Green
