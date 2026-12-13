# 一键健康检查脚本
#
# 用途：每周体检时跑一次，自动核对后端状态、错误响应、数据基线。
# 用法：
#   cd E:\毕业设计\project
#   powershell -ExecutionPolicy Bypass -File .tools\check-health.ps1
#
# 参数：
#   -Port 8080          后端端口（默认 8080）
#   -SkipDb             跳过数据库检查
#   -Verbose            打印完整响应体
#
# 注意：脚本只读不写，不会修改任何数据。服务没起时会提示你先启动。

param(
    [int]$Port = 8080,
    [switch]$SkipDb,
    [switch]$Verbose
)

$ErrorActionPreference = 'Continue'
$script:pass = 0
$script:fail = 0
$script:warn = 0

function Write-Result($name, $ok, $detail) {
    if ($ok) {
        $script:pass++
        Write-Host ("  [PASS] {0,-42} {1}" -f $name, $detail) -ForegroundColor Green
    } else {
        $script:fail++
        Write-Host ("  [FAIL] {0,-42} {1}" -f $name, $detail) -ForegroundColor Red
    }
}

function Write-Warn($name, $detail) {
    $script:warn++
    Write-Host ("  [WARN] {0,-42} {1}" -f $name, $detail) -ForegroundColor Yellow
}

function Test-Http {
    param($Name, $Url, $ExpectCode, $Accept = 'application/json', $ExpectBody = $true, $Token = $null)
    $curlArgs = @('-s', '-o', '-', '-w', "`n__CODE__%{http_code}`n__SIZE__%{size_download}", $Url)
    if ($Accept) { $curlArgs += @('-H', "Accept: $Accept") }
    if ($Token) { $curlArgs += @('-H', "Authorization: Bearer $Token") }
    $raw = & curl.exe @curlArgs 2>&1 | Out-String
    $code = if ($raw -match '__CODE__(\d+)') { [int]$Matches[1] } else { 0 }
    $size = if ($raw -match '__SIZE__(\d+)') { [int]$Matches[1] } else { 0 }
    $body = ($raw -replace "(?s)\n__CODE__\d+\n__SIZE__\d+", '').Trim()
    $codeOk = ($code -eq $ExpectCode)
    $bodyOk = if ($ExpectBody) { $size -gt 0 } else { $true }
    Write-Result $Name ($codeOk -and $bodyOk) ("HTTP $code (exp $ExpectCode), size $size")
    if ($Verbose -and $body) { Write-Host "         body: $body" -ForegroundColor DarkGray }
}

Write-Host ''
Write-Host '========================================' -ForegroundColor Cyan
Write-Host ' 家教预约平台 · 健康检查' -ForegroundColor Cyan
Write-Host (" {0}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss')) -ForegroundColor Cyan
Write-Host '========================================' -ForegroundColor Cyan

# ---------- 1. Git 状态 ----------
Write-Host ''
Write-Host '[1] Git 状态' -ForegroundColor Cyan
Push-Location (Split-Path $PSScriptRoot -Parent)
$head = (git log --oneline -1 2>&1 | Out-String).Trim()
$remote = (git log --oneline origin/main -1 2>&1 | Out-String).Trim()
$dirty = (git status --short --untracked-files=no 2>&1 | Out-String).Trim()
$headHash = ($head -split ' ')[0]
$remoteHash = ($remote -split ' ')[0]

Write-Result 'HEAD 已记录' $true "$headHash"
Write-Result '远端同步' ($headHash -eq $remoteHash) ("HEAD=$headHash origin=$remoteHash")
if ($dirty) { Write-Warn '工作区' ($dirty -replace "`n", '; ') } else { Write-Result '工作区干净' $true '' }

# ---------- 1.5 脚本台账：检查有没有"改了脚本但没跑自检" ----------
$ledgerPath = Join-Path $PSScriptRoot 'script-ledger.json'
if (Test-Path $ledgerPath) {
    try {
        $ledger = [System.IO.File]::ReadAllText($ledgerPath, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
        $unverified = @()
        foreach ($name in @('check-health.ps1', 'sync-briefing.ps1', 'self-test.ps1')) {
            $p = Join-Path $PSScriptRoot $name
            if (-not (Test-Path $p)) { continue }
            $curHash = (Get-FileHash $p -Algorithm SHA256).Hash.Substring(0, 16)
            $prop = $ledger.scripts.PSObject.Properties[$name]
            $verified = if ($prop -and $prop.Value) { $prop.Value.verifiedHash } else { '' }
            if ($curHash -ne $verified) { $unverified += $name }
        }
        if ($unverified.Count -gt 0) {
            Write-Warn '脚本未验证' ("$($unverified -join ', ') 改过但没跑 self-test.ps1")
        } else {
            Write-Result '脚本均已验证' $true '台账一致'
        }
    } catch {
        Write-Warn '脚本台账' "读取失败：$($_.Exception.Message)"
    }
} else {
    Write-Warn '脚本台账' 'script-ledger.json 不存在，跑一次 self-test.ps1 生成'
}
Pop-Location

# ---------- 2. 服务可达性 ----------
Write-Host ''
Write-Host '[2] 后端服务' -ForegroundColor Cyan
$listening = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if (-not $listening) {
    Write-Warn '服务未启动' "端口 $Port 没有监听，跳过接口检查"
    Write-Host '         起服务命令见 12-每周执行卡.md 第 4 步' -ForegroundColor DarkGray
} else {
    Write-Result '端口监听' $true "PID $($listening.OwningProcess)"
    $base = "http://localhost:$Port"

    # ---------- 3. 错误响应 ----------
    Write-Host ''
    Write-Host '[3] 错误响应（4xx 必须非空 JSON，不带 traceId）' -ForegroundColor Cyan

    Test-Http '404 未知路径 (xml Accept)' "$base/api/nonexistent" 404 'application/xml'
    Test-Http '404 未知路径 (json Accept)' "$base/api/nonexistent" 404 'application/json'
    Test-Http '405 方法不支持 (xml Accept)' "$base/api/auth/login" 405 'application/xml'
    Test-Http '401 未登录 (xml Accept)' "$base/api/appointments" 401 'application/xml'
    Test-Http '401 未登录 (json Accept)' "$base/api/appointments" 401 'application/json'
    Test-Http '406 Accept 不可满足' "$base/api/tutors" 406 'application/xml'

    # ---------- 4. 正常接口 ----------
    Write-Host ''
    Write-Host '[4] 正常接口' -ForegroundColor Cyan
    Test-Http 'GET /api/tutors (公开)' "$base/api/tutors?page=1&size=5" 200
    Test-Http 'GET /api/subjects (公开)' "$base/api/subjects" 200
    Test-Http 'GET /api/tutors/1 (详情)' "$base/api/tutors/1" 200

    # ---------- 5. 登录 + 鉴权 ----------
    Write-Host ''
    Write-Host '[5] 登录与鉴权' -ForegroundColor Cyan
    $tmpBody = Join-Path $env:TEMP 'health_login.json'
    $loginJson = '{"username":"student01","password":"123456"}'
    [System.IO.File]::WriteAllText($tmpBody, $loginJson, (New-Object System.Text.UTF8Encoding($false)))
    $loginRaw = & curl.exe -s -X POST "$base/api/auth/login" `
        -H 'Content-Type: application/json' --data-binary "@$tmpBody" 2>&1 | Out-String
    Remove-Item $tmpBody -ErrorAction SilentlyContinue

    $token = $null
    try { $token = ($loginRaw | ConvertFrom-Json).data.token } catch { }
    Write-Result 'student01 登录' ([bool]$token) $(if ($token) { "token 长度 $($token.Length)" } else { '登录失败' })

    if ($token) {
        Test-Http '200 我的订单 (带 token)' "$base/api/appointments?page=1&size=3" 200 -Token $token
        # 403：学生访问管理端
        $raw403 = & curl.exe -s -o - -w "`n__CODE__%{http_code}" "$base/api/admin/users" `
            -H "Authorization: Bearer $token" -H 'Accept: application/json' 2>&1 | Out-String
        $code403 = if ($raw403 -match '__CODE__(\d+)') { [int]$Matches[1] } else { 0 }
        Write-Result '403 学生访问管理端' ($code403 -eq 403) "HTTP $code403 (exp 403)"
    }

    # ---------- 6. 日志扫描 ----------
    Write-Host ''
    Write-Host '[6] 日志扫描' -ForegroundColor Cyan
    $logPath = Join-Path (Split-Path $PSScriptRoot -Parent) 'backend\backend.log'
    if (Test-Path $logPath) {
        $badMarkers = @('RATE-LIMIT-BROKEN', 'Failure in @ExceptionHandler', '系统异常')
        foreach ($m in $badMarkers) {
            $cnt = (Select-String -Path $logPath -Pattern ([regex]::Escape($m)) -ErrorAction SilentlyContinue | Measure-Object).Count
            Write-Result "日志无 '$m'" ($cnt -eq 0) "$cnt 条"
        }
        $errCnt = (Select-String -Path $logPath -Pattern ' ERROR ' -ErrorAction SilentlyContinue | Measure-Object).Count
        if ($errCnt -gt 0) { Write-Warn 'ERROR 日志' "$errCnt 条（确认是否本周引入）" }
        else { Write-Result '日志无 ERROR' $true '' }
    } else {
        Write-Warn '日志文件' "未找到 $logPath"
    }
}

# ---------- 7. 数据库基线 ----------
if (-not $SkipDb) {
    Write-Host ''
    Write-Host '[7] 数据基线' -ForegroundColor Cyan
    $mysql = 'D:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
    if (-not (Test-Path $mysql)) {
        Write-Warn 'mysql 客户端' "未找到 $mysql，跳过"
    } else {
        $sql = @"
USE tutor_platform;
SELECT 'admin_log' AS t, COUNT(*) AS c FROM admin_log
UNION ALL SELECT 'appointment', COUNT(*) FROM appointment
UNION ALL SELECT 'message', COUNT(*) FROM message
UNION ALL SELECT 'user', COUNT(*) FROM user
UNION ALL SELECT 'tutor', COUNT(*) FROM tutor
UNION ALL SELECT 'tutor_violation', COUNT(*) FROM tutor_violation;
"@
        $tmpSql = Join-Path $env:TEMP 'health_baseline.sql'
        [System.IO.File]::WriteAllText($tmpSql, $sql, (New-Object System.Text.UTF8Encoding($false)))
        $dbRaw = & $mysql -u root -proot --default-character-set=utf8mb4 -N -B -e "use tutor_platform" --execute="$sql" 2>&1 | Out-String
        Remove-Item $tmpSql -ErrorAction SilentlyContinue

        $expected = @{
            'admin_log' = 40; 'appointment' = 26; 'message' = 152
            'user' = 4; 'tutor' = 2; 'tutor_violation' = 1
        }
        foreach ($line in ($dbRaw -split "`n")) {
            $parts = $line.Trim() -split "`t"
            if ($parts.Count -eq 2 -and $expected.ContainsKey($parts[0])) {
                $name = $parts[0]; $actual = [int]$parts[1]; $exp = $expected[$name]
                Write-Result "$name=$exp" ($actual -eq $exp) "实际 $actual"
            }
        }
    }
}

# ---------- 汇总 ----------
Write-Host ''
Write-Host '========================================' -ForegroundColor Cyan
$total = $script:pass + $script:fail
Write-Host (" 结果：{0}/{1} 通过" -f $script:pass, $total) -ForegroundColor $(if ($script:fail -eq 0) { 'Green' } else { 'Red' })
Write-Host (" 失败：{0}　警告：{1}" -f $script:fail, $script:warn) -ForegroundColor $(if ($script:fail -eq 0) { 'Green' } else { 'Red' })
Write-Host '========================================' -ForegroundColor Cyan
Write-Host ''

if ($script:fail -gt 0) {
    Write-Host '有失败项，逐项对照 07-质量门禁清单.md 排查。' -ForegroundColor Yellow
    exit 1
} else {
    Write-Host '全部通过，可以继续本周体检。' -ForegroundColor Green
    exit 0
}
