# ============================================================
#  本地开发环境一键启动脚本
#  启动顺序: Docker中间件 -> Nacos等待就绪 -> Java服务 -> Python服务 -> 前端
#  app(MyApplication Android) 不启动
# ============================================================

param(
    [switch]$SkipInfra,      # 跳过Docker基础设施启动（已手动启动时使用）
    [switch]$SkipServices,   # 跳过后端服务启动
    [switch]$SkipFrontend    # 跳过前端启动
)

$ErrorActionPreference = "Continue"
$ProjectRoot = $PSScriptRoot

function Write-Step {
    param([string]$Message)
    Write-Host "`n========================================" -ForegroundColor Cyan
    Write-Host "  $Message" -ForegroundColor Cyan
    Write-Host "========================================" -ForegroundColor Cyan
}

function Write-Info {
    param([string]$Message)
    Write-Host "[INFO] $Message" -ForegroundColor Green
}

function Write-Warn {
    param([string]$Message)
    Write-Host "[WARN] $Message" -ForegroundColor Yellow
}

function Write-Err {
    param([string]$Message)
    Write-Host "[ERROR] $Message" -ForegroundColor Red
}

function Wait-ForUrl {
    param(
        [string]$Url,
        [int]$MaxRetries = 30,
        [int]$IntervalSeconds = 3
    )
    $retries = 0
    do {
        $retries++
        Start-Sleep -Seconds $IntervalSeconds
        try {
            $response = Invoke-WebRequest -Uri $Url -TimeoutSec 3 -UseBasicParsing -ErrorAction SilentlyContinue
            if ($response.StatusCode -eq 200) {
                return $true
            }
        } catch {
            # ignore
        }
        Write-Host "  Waiting... ($retries/$MaxRetries)" -ForegroundColor DarkGray
    } while ($retries -lt $MaxRetries)
    return $false
}

# ============================================================
#  第1步: 启动 Docker 基础设施
# ============================================================
if (-not $SkipInfra) {
    Write-Step "Step 1/4: Starting Docker infrastructure (Nacos, PostgreSQL, Redis, etc.)"

    # 检查 Docker 是否运行
    try {
        docker info 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "Docker not running" }
    } catch {
        Write-Err "Docker is not running. Please start Docker Desktop first."
        exit 1
    }

    # 启动本机共享中间件栈（C:\Machines\Docker\stacks\docker-services）
    $stackRoot = 'C:\Machines\Docker\stacks\docker-services'
    foreach ($stack in @('postgres','redis','rabbitmq','mongodb','nacos','neo4j','observability')) {
        $dir = Join-Path $stackRoot $stack
        if (Test-Path (Join-Path $dir 'docker-compose.yml')) {
            Push-Location $dir
            docker compose up -d | Out-Null
            Pop-Location
        }
    }

    # 等待 Nacos 健康
    Write-Info "Waiting for Nacos to be healthy (http://localhost:8848/nacos/actuator/health)..."
    $nacosReady = Wait-ForUrl -Url "http://localhost:8848/nacos/actuator/health" -MaxRetries 40 -IntervalSeconds 3

    if (-not $nacosReady) {
        Write-Err "Nacos failed to become healthy within 120 seconds."
        Write-Err "Check with: docker logs dev-nacos"
        exit 1
    }
    Write-Info "Nacos is healthy!"

    # 等待其他关键服务就绪
    Write-Info "Waiting for other infrastructure services..."
    Start-Sleep -Seconds 5

    # 检查 PostgreSQL
    try {
        $pgStatus = docker inspect --format='{{.State.Health.Status}}' dev-postgres 2>$null
        Write-Info "PostgreSQL: $pgStatus"
    } catch {
        Write-Warn "Could not check PostgreSQL status"
    }

    # 检查 Redis
    try {
        $redisStatus = docker inspect --format='{{.State.Health.Status}}' fhg-redis 2>$null
        Write-Info "Redis: $redisStatus"
    } catch {
        Write-Warn "Could not check Redis status"
    }
} else {
    Write-Step "Step 1/4: Skipping Docker infrastructure (SkipInfra flag set)"
}

# ============================================================
#  第2步: 启动 Java 微服务 (使用 dev profile)
# ============================================================
if (-not $SkipServices) {
    Write-Step "Step 2/4: Starting backend services (Java + Go gateway)"

    # Java 服务列表 (按依赖顺序: auth -> case -> review -> analytics -> report)
    $javaServices = @(
        @{ Name = "auth-service";       Dir = "auth-service";       Port = 8082 },
        @{ Name = "case-service";       Dir = "case-service";       Port = 8081 },
        @{ Name = "review-service";     Dir = "review-service";     Port = 8083 },
        @{ Name = "analytics-service";  Dir = "analytics-service";  Port = 8084 },
        @{ Name = "report-service";     Dir = "report-service";     Port = 8085 }
    )

    # 安全环境变量：优先取环境变量，其次根目录 .env，最后才用本地开发默认值
    # （生产用密钥管理注入，服务对缺失 JWT_SECRET 启动即失败）
    $devEnvFile = Join-Path $ProjectRoot ".env"
    function Get-DotEnvValue([string]$Key) {
        if (-not (Test-Path $devEnvFile)) { return $null }
        $line = Get-Content $devEnvFile | Where-Object { $_ -match "^\s*$([regex]::Escape($Key))\s*=" } | Select-Object -First 1
        if (-not $line) { return $null }
        return ($line -split '=', 2)[1].Trim().Trim('"').Trim("'")
    }
    if (-not $env:JWT_SECRET)     { $env:JWT_SECRET = Get-DotEnvValue "JWT_SECRET"; if (-not $env:JWT_SECRET) { $env:JWT_SECRET = "dev-jwt-secret-fhgnet-2026-do-not-use-in-prod" } }
    if (-not $env:INTERNAL_TOKEN) { $env:INTERNAL_TOKEN = Get-DotEnvValue "INTERNAL_TOKEN"; if (-not $env:INTERNAL_TOKEN) { $env:INTERNAL_TOKEN = "dev-internal-token-2026" } }

    # 启动每个 Java 服务 (后台进程)
    foreach ($svc in $javaServices) {
        $svcPath = Join-Path $ProjectRoot $svc.Dir
        if (-not (Test-Path $svcPath)) {
            Write-Warn "Service directory not found: $svcPath, skipping."
            continue
        }

        Write-Info "Starting $($svc.Name) on port $($svc.Port)..."
        Start-Process -FilePath "mvn" `
            -ArgumentList "spring-boot:run", "-Dspring-boot.run.profiles=dev", "-DskipTests" `
            -WorkingDirectory $svcPath `
            -WindowStyle Minimized `
            -RedirectStandardOutput (Join-Path $svcPath "stdout.log") `
            -RedirectStandardError (Join-Path $svcPath "stderr.log")
    }

    # 网关（Go）：监听 8080，与服务发现共用本机 Nacos
    $goGatewayPath = Join-Path $ProjectRoot "api-gateway"
    Write-Info "Starting Go api-gateway on port 8080 (Nacos 127.0.0.1:8848)..."
    $env:NACOS_SERVER_ADDR = "127.0.0.1:8848"
    Start-Process -FilePath "go" `
        -ArgumentList "run", "./cmd/api-gateway" `
        -WorkingDirectory $goGatewayPath `
        -WindowStyle Minimized `
        -RedirectStandardOutput (Join-Path $goGatewayPath "stdout.log") `
        -RedirectStandardError (Join-Path $goGatewayPath "stderr.log")

    Write-Info "Java services starting in background. Logs: <service>/stdout.log, <service>/stderr.log"
} else {
    Write-Step "Step 2/4: Skipping Java services (SkipServices flag set)"
}

# ============================================================
#  第3步: 启动 Python 服务
# ============================================================
if (-not $SkipServices) {
    Write-Step "Step 3/4: Starting Python services"

    # ai-inference-service (port 8000)
    $inferencePath = Join-Path $ProjectRoot "ai-inference-service"
    $inferencePython = Join-Path $inferencePath ".venv\Scripts\python.exe"
    if (Test-Path $inferencePath) {
        Write-Info "Starting ai-inference-service on port 8000..."
        Start-Process -FilePath $inferencePython `
            -ArgumentList "-m", "uvicorn", "app.main:app", "--reload", "--host", "0.0.0.0", "--port", "8000" `
            -WorkingDirectory $inferencePath `
            -WindowStyle Minimized `
            -RedirectStandardOutput (Join-Path $inferencePath "stdout.log") `
            -RedirectStandardError (Join-Path $inferencePath "stderr.log")
    } else {
        Write-Warn "ai-inference-service directory not found, skipping."
    }

    # agent-service (port 8001) — 环境变量显式注入（config.py 也会读根目录 .env）
    $agentPath = Join-Path $ProjectRoot "agent-service"
    $agentPython = Join-Path $agentPath ".venv\Scripts\python.exe"
    if (Test-Path $agentPath) {
        Write-Info "Starting agent-service on port 8001..."
        # 密钥只从环境变量 / 根目录 .env 读取，不写死在脚本里
        $envFile = Join-Path $ProjectRoot ".env"
        $llmKey = $env:LLM_API_KEY
        if (-not $llmKey -and (Test-Path $envFile)) {
            $line = Get-Content $envFile | Where-Object { $_ -match '^\s*LLM_API_KEY\s*=' } | Select-Object -First 1
            if ($line) { $llmKey = ($line -split '=', 2)[1].Trim().Trim('"').Trim("'") }
        }
        if (-not $llmKey) { Write-Warn "LLM_API_KEY not found. Create .env from .env.example first." }
        $envVars = @{
            "REDIS_URL"           = "redis://localhost:16379/0"
            "SERVICE_IP"          = "localhost"
            "SERVICE_PORT"        = "8001"
            "AI_INFERENCE_URL"    = "http://localhost:8000"
            "CASE_SERVICE_URL"    = "http://localhost:8081"
            "REVIEW_SERVICE_URL"  = "http://localhost:8083"
            "AUTH_SERVICE_URL"    = "http://localhost:8082"
            "POSTGRES_URL"        = "postgresql://fhg:fhg123@localhost:5433/fhgnet_agent"
            "RABBITMQ_URL"        = "amqp://guest:guest@localhost:5672/"
            "NEO4J_URI"           = "bolt://localhost:8747"
            "NEO4J_USER"          = "neo4j"
            "NEO4J_PASSWORD"      = "password123"
            "OTEL_ENABLED"        = "false"
            "HF_ENDPOINT"         = "https://hf-mirror.com"
            "LLM_PROVIDER"        = "openai"
            "LLM_MODEL"           = "deepseek-chat"
            "LLM_BASE_URL"        = "https://api.deepseek.com/v1"
            "LLM_API_KEY"         = $llmKey
        }
        foreach ($key in $envVars.Keys) {
            [System.Environment]::SetEnvironmentVariable($key, $envVars[$key], "Process")
        }
        Start-Process -FilePath $agentPython `
            -ArgumentList "-m", "uvicorn", "app.main:app", "--reload", "--host", "0.0.0.0", "--port", "8001" `
            -WorkingDirectory $agentPath `
            -WindowStyle Minimized `
            -RedirectStandardOutput (Join-Path $agentPath "stdout.log") `
            -RedirectStandardError (Join-Path $agentPath "stderr.log")
    } else {
        Write-Warn "agent-service directory not found, skipping."
    }
} else {
    Write-Step "Step 3/4: Skipping Python services (SkipServices flag set)"
}

# ============================================================
#  第4步: 启动前端
# ============================================================
if (-not $SkipFrontend) {
    Write-Step "Step 4/4: Starting web-app frontend"

    $webPath = Join-Path $ProjectRoot "web-app"
    if (Test-Path $webPath) {
        # 检查 node_modules 是否存在
        if (-not (Test-Path (Join-Path $webPath "node_modules"))) {
            Write-Info "Installing frontend dependencies (npm install)..."
            Push-Location $webPath
            npm install
            Pop-Location
        }

        Write-Info "Starting web-app on http://localhost:3000..."
        Start-Process -FilePath "cmd" `
            -ArgumentList "/c", "npm run dev" `
            -WorkingDirectory $webPath `
            -WindowStyle Minimized `
            -RedirectStandardOutput (Join-Path $webPath "stdout.log") `
            -RedirectStandardError (Join-Path $webPath "stderr.log")
    } else {
        Write-Warn "web-app directory not found, skipping."
    }
} else {
    Write-Step "Step 4/4: Skipping frontend (SkipFrontend flag set)"
}

# ============================================================
#  完成
# ============================================================
Write-Host "`n========================================" -ForegroundColor Green
Write-Host "  All services started!" -ForegroundColor Green
Write-Host "========================================" -ForegroundColor Green
Write-Host ""
Write-Host "Service URLs:" -ForegroundColor White
Write-Host "  Nacos Console:    http://localhost:8848/nacos" -ForegroundColor White
Write-Host "  API Gateway:      http://localhost:8080" -ForegroundColor White
Write-Host "  Auth Service:     http://localhost:8082" -ForegroundColor White
Write-Host "  Case Service:     http://localhost:8081" -ForegroundColor White
Write-Host "  Review Service:   http://localhost:8083" -ForegroundColor White
Write-Host "  Analytics:        http://localhost:8084" -ForegroundColor White
Write-Host "  Report Service:   http://localhost:8085" -ForegroundColor White
Write-Host "  AI Inference:     http://localhost:8000" -ForegroundColor White
Write-Host "  Agent Service:    http://localhost:8001" -ForegroundColor White
Write-Host "  Web Frontend:     http://localhost:3000" -ForegroundColor White
Write-Host "  Jaeger UI:        http://localhost:16686" -ForegroundColor White
Write-Host ""
Write-Host "Useful commands:" -ForegroundColor Yellow
Write-Host "  Stop infrastructure:  run 'docker compose stop' in C:\Machines\Docker\stacks\docker-services\<each>" -ForegroundColor Gray
Write-Host "  View Docker logs:     docker logs -f dev-nacos" -ForegroundColor Gray
Write-Host "  Stop backend procs:   Get-Process java,gateway,api-gateway -ErrorAction SilentlyContinue | Stop-Process" -ForegroundColor Gray
