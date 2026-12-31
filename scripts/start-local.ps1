<#
.SYNOPSIS
    Khởi chạy nhanh 1-click toàn bộ 3 dịch vụ của hệ thống Fraud Detection AI/ML Platform
    (FastAPI ML Service :8000, Spring Boot Backend :8080, Angular Frontend :4200) và kiểm tra sức khỏe.
.EXAMPLE
    .\scripts\start-local.ps1
#>

[CmdletBinding()]
param(
    [switch]$SkipFrontend,
    [int]$TimeoutSeconds = 90
)

$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$MlDir = Join-Path $RootDir "ml-service"
$BackendDir = Join-Path $RootDir "backend"
$FrontendDir = Join-Path $RootDir "frontend"
$LogDir = Join-Path $PSScriptRoot "logs"
$PidFile = Join-Path $LogDir "pids.json"

New-Item -ItemType Directory -Path $LogDir -Force | Out-Null

function Resolve-PythonExe {
    $candidates = @(
        (Join-Path $MlDir ".venv\Scripts\python.exe"),
        "C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe",
        (Get-Command python -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source)
    )
    foreach ($c in $candidates) {
        if ($c -and (Test-Path $c)) {
            return $c
        }
    }
    throw "Không tìm thấy Python. Hãy cài Python 3.10+ hoặc tạo .venv trong ml-service."
}

function Wait-HttpReady {
    param(
        [string]$Name,
        [string]$Url,
        [hashtable]$Headers = @{},
        [int]$MaxSeconds = 60
    )
    $deadline = (Get-Date).AddSeconds($MaxSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $resp = Invoke-WebRequest -Uri $Url -Headers $Headers -UseBasicParsing -TimeoutSec 3
            if ($resp.StatusCode -ge 200 -and $resp.StatusCode -lt 400) {
                Write-Host "[OK] $Name đã sẵn sàng ($Url -> HTTP $($resp.StatusCode))" -ForegroundColor Green
                return $true
            }
        } catch {
            Start-Sleep -Seconds 2
        }
    }
    Write-Host "[WARN] $Name chưa phản hồi sau ${MaxSeconds}s ($Url). Kiểm tra log tại $LogDir" -ForegroundColor Yellow
    return $false
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  FRAUD DETECTION AI/ML PLATFORM - LOCAL STARTUP (1-CLICK)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan

# 1. Kiểm tra biến môi trường bắt buộc
$missingEnv = @()
if (-not $env:ML_API_KEY) { $missingEnv += "ML_API_KEY" }
if (-not $env:ORACLE_USERNAME) { $missingEnv += "ORACLE_USERNAME" }
if (-not $env:ORACLE_PASSWORD) { $missingEnv += "ORACLE_PASSWORD" }

if ($missingEnv.Count -gt 0) {
    Write-Host "[LỖI] Thiếu biến môi trường bắt buộc: $($missingEnv -join ', ')" -ForegroundColor Red
    Write-Host "Hãy đặt biến môi trường trước khi chạy, ví dụ:" -ForegroundColor Yellow
    Write-Host '  $env:ML_API_KEY = "your-shared-secret"'
    Write-Host '  $env:ORACLE_USERNAME = "FRAUD_DEV"'
    Write-Host '  $env:ORACLE_PASSWORD = "your-oracle-password"'
    exit 1
}

if (-not $env:ORACLE_URL) {
    $env:ORACLE_URL = "jdbc:oracle:thin:@localhost:1521/XEPDB1"
}

$pythonExe = Resolve-PythonExe
Write-Host "[INFO] Python: $pythonExe"
Write-Host "[INFO] Oracle URL: $($env:ORACLE_URL)"
Write-Host "[INFO] Logs: $LogDir"

$pids = @{}

# 2. Khởi chạy FastAPI ML Service (port 8000)
Write-Host "`n[1/3] Đang khởi động ML Service (FastAPI :8000)..." -ForegroundColor Cyan
$mlOut = Join-Path $LogDir "ml-service.out.log"
$mlErr = Join-Path $LogDir "ml-service.err.log"
$mlProc = Start-Process -FilePath $pythonExe `
    -ArgumentList "-m", "uvicorn", "main:app", "--host", "127.0.0.1", "--port", "8000" `
    -WorkingDirectory $MlDir `
    -RedirectStandardOutput $mlOut `
    -RedirectStandardError $mlErr `
    -PassThru -WindowStyle Hidden
$pids["ml_service"] = $mlProc.Id

Wait-HttpReady -Name "ML Service /live" -Url "http://127.0.0.1:8000/live" -MaxSeconds 30 | Out-Null
Wait-HttpReady -Name "ML Service /health" -Url "http://127.0.0.1:8000/health" -Headers @{ "X-API-Key" = $env:ML_API_KEY } -MaxSeconds 30 | Out-Null

# 3. Khởi chạy Spring Boot Backend (port 8080)
Write-Host "`n[2/3] Đang khởi động Backend (Spring Boot :8080)..." -ForegroundColor Cyan
$beOut = Join-Path $LogDir "backend.out.log"
$beErr = Join-Path $LogDir "backend.err.log"
$beProc = Start-Process -FilePath "cmd.exe" `
    -ArgumentList "/c", "mvnw.cmd spring-boot:run" `
    -WorkingDirectory $BackendDir `
    -RedirectStandardOutput $beOut `
    -RedirectStandardError $beErr `
    -PassThru -WindowStyle Hidden
$pids["backend"] = $beProc.Id

Wait-HttpReady -Name "Spring Boot Backend" -Url "http://localhost:8080/login" -MaxSeconds $TimeoutSeconds | Out-Null

# 4. Khởi chạy Angular Frontend (port 4200)
if (-not $SkipFrontend) {
    Write-Host "`n[3/3] Đang khởi động Frontend (Angular 20 :4200)..." -ForegroundColor Cyan
    $feOut = Join-Path $LogDir "frontend.out.log"
    $feErr = Join-Path $LogDir "frontend.err.log"
    $feProc = Start-Process -FilePath "cmd.exe" `
        -ArgumentList "/c", "npm start" `
        -WorkingDirectory $FrontendDir `
        -RedirectStandardOutput $feOut `
        -RedirectStandardError $feErr `
        -PassThru -WindowStyle Hidden
    $pids["frontend"] = $feProc.Id

    Wait-HttpReady -Name "Angular Frontend" -Url "http://localhost:4200" -MaxSeconds $TimeoutSeconds | Out-Null
}

$pids | ConvertTo-Json | Set-Content -Path $PidFile -Encoding UTF8

Write-Host "`n============================================================" -ForegroundColor Green
Write-Host "  HỆ THỐNG ĐÃ KHỞI ĐỘNG XONG!" -ForegroundColor Green
Write-Host "  - Frontend UI : http://localhost:4200" -ForegroundColor White
Write-Host "  - Backend API : http://localhost:8080" -ForegroundColor White
Write-Host "  - ML Service  : http://127.0.0.1:8000/docs" -ForegroundColor White
Write-Host "  - Dừng toàn bộ: .\scripts\stop-local.ps1" -ForegroundColor Gray
Write-Host "============================================================" -ForegroundColor Green
