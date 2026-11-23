# 开发模式一键停止：结束本地业务服务进程（中间件容器不受影响）
# 用法：powershell -File scripts/dev-down.ps1
#   可选：-StopMiddleware 同时停止本机共享栈里的中间件容器
param(
    [switch]$StopMiddleware
)
$ErrorActionPreference = 'Continue'
Set-Location (Split-Path $PSScriptRoot -Parent)

# 业务服务监听的本地端口
$ports = 3000, 8000, 8001, 8080, 8081, 8082, 8083, 8084, 8085

foreach ($port in $ports) {
    Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | ForEach-Object {
        $procId = $_.OwningProcess
        $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
        if ($proc -and $proc.ProcessName -in 'java', 'python', 'node', 'go', 'gateway', 'api-gateway') {
            Write-Host "停止 $port -> $($proc.ProcessName) (pid=$procId)"
            Stop-Process -Id $procId -Force
        }
    }
}

if ($StopMiddleware) {
    Write-Host '==> 停止共享中间件容器 ...'
    $stackRoot = 'C:\Machines\Docker\stacks\docker-services'
    foreach ($stack in @('postgres','redis','rabbitmq','mongodb','nacos','neo4j','observability')) {
        $dir = Join-Path $stackRoot $stack
        if (Test-Path (Join-Path $dir 'docker-compose.yml')) {
            Push-Location $dir
            docker compose stop | Out-Null
            Pop-Location
        }
    }
}

Write-Host '==> 完成' -ForegroundColor Green
