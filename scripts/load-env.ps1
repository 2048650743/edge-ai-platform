# 将根目录 .env 注入当前进程环境（已存在的环境变量优先）
# 用法：在其他脚本中 . (dot-source) 本文件，例如：. ..\scripts\load-env.ps1
Set-Location (Split-Path $PSScriptRoot -Parent)
Get-Content .env -Encoding utf8 | ForEach-Object {
    $line = $_.Trim()
    if (-not $line -or $line.StartsWith('#') -or -not $line.Contains('=')) { return }
    $key, $value = $line.Split('=', 2)
    if (-not [Environment]::GetEnvironmentVariable($key)) {
        [Environment]::SetEnvironmentVariable($key, $value.Trim('"').Trim("'"))
    }
}
