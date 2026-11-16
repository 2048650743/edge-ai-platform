# 演示种子数据一键导入（幂等，可重复执行）
# 用法：powershell -File scripts/seed-demo.ps1
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

Write-Host "==> 导入演示数据到 fhgnet_case (fhg-postgres) ..."
# 用 docker cp + psql -f 执行，避免 PowerShell 管道把 UTF-8 SQL 转 GBK/ASCII 导致中文变 ?
docker cp docker\seed-demo.sql fhg-postgres:/tmp/seed-demo.sql
docker exec fhg-postgres psql -U fhg -d fhgnet_case -v ON_ERROR_STOP=1 -f /tmp/seed-demo.sql
if ($LASTEXITCODE -ne 0) {
    Write-Host "导入失败：请确认开发中间件已启动（docker compose -f docker-compose.dev.yml up -d）且 postgres 容器名为 fhg-postgres" -ForegroundColor Red
    exit 1
}
Write-Host "==> 完成。使用 admin / 123456 或 doctor / 123456 登录 http://localhost:3000 即可看到演示患者与病例数据" -ForegroundColor Green
