<#
.SYNOPSIS
    Dừng toàn bộ 3 dịch vụ local (ML Service :8000, Backend :8080, Frontend :4200) đã chạy bằng start-local.ps1.
.EXAMPLE
    .\scripts\stop-local.ps1
#>

$ErrorActionPreference = "SilentlyContinue"
$LogDir = Join-Path $PSScriptRoot "logs"
$PidFile = Join-Path $LogDir "pids.json"

function Stop-ProcessTree {
    param([int]$ProcessId)
    if ($ProcessId -gt 0) {
        & taskkill /PID $ProcessId /T /F 2>$null | Out-Null
    }
}

Write-Host "Đang dừng các dịch vụ Fraud Detection AI/ML Platform..." -ForegroundColor Cyan

if (Test-Path $PidFile) {
    $pids = Get-Content $PidFile -Raw | ConvertFrom-Json
    foreach ($prop in $pids.PSObject.Properties) {
        $name = $prop.Name
        $procId = [int]$prop.Value
        Stop-ProcessTree -ProcessId $procId
        Write-Host "[STOPPED] $name (PID=$procId)" -ForegroundColor Yellow
    }
    Remove-Item $PidFile -Force
}

# Fallback: kiểm tra và giải phóng các port 8000, 8080, 4200 nếu còn tiến trình con đang giữ
foreach ($port in @(8000, 8080, 4200)) {
    $conns = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    foreach ($conn in $conns) {
        if ($conn.OwningProcess -gt 0) {
            Stop-ProcessTree -ProcessId $conn.OwningProcess
            Write-Host "[FREED] Đã giải phóng port $port (PID=$($conn.OwningProcess))" -ForegroundColor Yellow
        }
    }
}

Write-Host "Hoàn tất dừng toàn bộ dịch vụ." -ForegroundColor Green
