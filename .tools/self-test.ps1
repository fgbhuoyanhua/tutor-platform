# 脚本自检 · 验证两个自动化脚本本身是对的
#
# 用途：改了 check-health.ps1 或 sync-briefing.ps1 之后跑一次，
#       确认它们还能正确工作，而不是悄悄坏掉。
#
# 用法：
#   cd E:\毕业设计\project
#   powershell -ExecutionPolicy Bypass -File .tools\self-test.ps1
#
# 参数：
#   -WithServer   如果服务没起，自动起一个（用完自动关）
#
# 为什么需要这个：
#   2026-12-13 同步脚本的正则把"第一个测试类 4 个用例"当成总数写进了交接单，
#   如果不跑一遍根本发现不了。脚本自己写错比不写脚本更危险。

param(
    [switch]$WithServer
)

$ErrorActionPreference = 'Continue'
$ProjectRoot = Split-Path $PSScriptRoot -Parent
$script:pass = 0
$script:fail = 0

function Check($name, $ok, $detail) {
    if ($ok) {
        $script:pass++
        Write-Host ("  [PASS] {0,-40} {1}" -f $name, $detail) -ForegroundColor Green
    } else {
        $script:fail++
        Write-Host ("  [FAIL] {0,-40} {1}" -f $name, $detail) -ForegroundColor Red
    }
}

Write-Host ''
Write-Host '========================================' -ForegroundColor Cyan
Write-Host ' 脚本自检 · ' -NoNewline -ForegroundColor Cyan
Write-Host (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') -ForegroundColor Cyan
Write-Host '========================================' -ForegroundColor Cyan

# ---------- 1. 语法检查 ----------
Write-Host ''
Write-Host '[1] 语法检查' -ForegroundColor Cyan
foreach ($s in @('check-health.ps1', 'sync-briefing.ps1', 'self-test.ps1')) {
    $p = Join-Path $PSScriptRoot $s
    if (-not (Test-Path $p)) {
        Check $s $false '文件不存在'
        continue
    }
    $err = $null
    [System.Management.Automation.Language.Parser]::ParseFile($p, [ref]$null, [ref]$err) | Out-Null
    Check $s (($err -eq $null) -or ($err.Count -eq 0)) $(if ($err -and $err.Count -gt 0) { $err[0].Message } else { 'OK' })
}

# ---------- 2. BOM 编码检查 ----------
Write-Host ''
Write-Host '[2] BOM 编码检查（PowerShell 5.1 解析中文必需）' -ForegroundColor Cyan
foreach ($s in @('check-health.ps1', 'sync-briefing.ps1')) {
    $p = Join-Path $PSScriptRoot $s
    if (-not (Test-Path $p)) { continue }
    $raw = [System.IO.File]::ReadAllBytes($p)
    $hasBom = ($raw.Length -ge 3 -and $raw[0] -eq 0xEF -and $raw[1] -eq 0xBB -and $raw[2] -eq 0xBF)
    Check $s.HasBom $hasBom 'UTF-8 BOM 存在'
}

# ---------- 3. 关键正则的行为验证 ----------
Write-Host ''
Write-Host '[3] 用例数解析正则（历史 bug 回归）' -ForegroundColor Cyan

# 模拟一段真实的 Maven 输出
$fakeMaven = @'
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.349 s -- in com.tutor.platform.common.BatchLoaderTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.425 s -- in com.tutor.platform.common.CreditRulesTest
[INFO] Tests run: 38, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 7.899 s -- in com.tutor.platform.common.GlobalExceptionHandlerTest
[INFO] Tests run: 212, Failures: 0, Errors: 0, Skipped: 0
'@

$total = $null
foreach ($line in ($fakeMaven -split "`r?`n")) {
    $isTotal = ($line -match 'Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)\s*$') -and
               ($line -notmatch '--\s*in\s')
    if ($isTotal) { $total = [int]$Matches[1] }
}
Check '总计行识别' ($total -eq 212) "解析结果 $total（应为 212，不是 4）"

# 反向验证：复现 2026-12-13 的真实 bug。
#
# 原代码：
#   if ($out -match '...\s*$' -or $out -match '...') { ... }
# 真实 Maven 输出末尾存在额外空白，导致带 \s*$ 的整段匹配【失败】，
# 于是回退到第二个【不带 $ 锚点】的模式 —— 它命中第一行「4 个用例」。
#
# 教训：模拟数据必须与真实输出一致，否则测试本身就是假的（写自检时踩过两次）。
# 所以真实样本作为项目资产保存在 .tools\fixtures\，不依赖临时文件。
$fixture = Join-Path $PSScriptRoot 'fixtures\mvn-test-output.txt'
$realOut = $null
if (Test-Path $fixture) {
    $realOut = [System.IO.File]::ReadAllText($fixture, [System.Text.Encoding]::UTF8)
}

if ($realOut -and ($realOut -match 'Tests run')) {
    $A = 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)\s*$'
    $B = 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)'

    # 从样本里找出真实总数（用逐行+排除法，作为期望值）
    $expectTotal = $null
    foreach ($line in ($realOut -split "`r?`n")) {
        if (($line -match $A) -and ($line -notmatch '--\s*in\s')) { $expectTotal = [int]$Matches[1] }
    }
    # 从样本里找第一个测试类的数量（用于证明旧写法会误报）
    $firstClassCount = $null
    foreach ($line in ($realOut -split "`r?`n")) {
        if (($line -match $B) -and ($line -match '--\s*in\s')) { $firstClassCount = [int]$Matches[1]; break }
    }

    # 旧写法在真实样本上的结果
    $oldResult = $null
    if ($realOut -match $A -or $realOut -match $B) { $oldResult = [int]$Matches[1] }

    # 新写法
    $newResult = $null
    foreach ($line in ($realOut -split "`r?`n")) {
        if (($line -match $A) -and ($line -notmatch '--\s*in\s')) { $newResult = [int]$Matches[1] }
    }

    Check '真实样本·旧写法误报' ($oldResult -ne $expectTotal) "旧写法得到 $oldResult，真值 $expectTotal（不等才有意义）"
    Check '真实样本·新写法正确' ($newResult -eq $expectTotal) "新写法得到 $newResult"
    if ($expectTotal -ne $null) {
        Check '真实样本·总计可解析' ($expectTotal -gt 0) "总计 $expectTotal"
    }
} else {
    Check '真实 Maven 样本存在' $false "缺少 $fixture（重新生成：mvn -o test 2>&1 > .tools\fixtures\mvn-test-output.txt）"
}

# 正向：正确写法（逐行 + 排除 -- in）必须拿到 212
Check '正确写法拿到总计' ($total -eq 212) "得到 $total"

# 结构性检查：sync-briefing.ps1 里不能出现「对整段文本 -match Tests run」
$sbPath = Join-Path $PSScriptRoot 'sync-briefing.ps1'
if (Test-Path $sbPath) {
    $sbText = [System.IO.File]::ReadAllText($sbPath, [System.Text.Encoding]::UTF8)
    $hasLineLoop   = $sbText -match '\$out -split'
    $hasNotInGuard = $sbText -match 'notmatch\s+''--'
    Check 'sync 脚本逐行解析' $hasLineLoop '存在 $out -split 逐行遍历'
    Check 'sync 脚本排除 -- in' $hasNotInGuard '存在 notmatch ''-- 守卫'
} else {
    Check 'sync-briefing.ps1 存在' $false '文件不存在'
}

# ---------- 4. sync-briefing 的目标路径存在 ----------
Write-Host ''
Write-Host '[4] 文件路径' -ForegroundColor Cyan
$briefingDir = Join-Path $ProjectRoot '新对话速览'
$docsDir     = Join-Path $ProjectRoot 'docs'
Check 'docs 目录' (Test-Path $docsDir) $docsDir
Check '新对话速览 目录' (Test-Path $briefingDir) $briefingDir
Check '01-交接单-当前状态.md' (Test-Path (Join-Path $briefingDir '01-交接单-当前状态.md')) '存在'
$hds = Get-ChildItem $docsDir -Filter '交接单-*.md' -ErrorAction SilentlyContinue | Where-Object { $_.Name -ne '交接单.md' }
Check '源交接单可用' ($hds -and $hds.Count -gt 0) $(if ($hds) { $hds[0].Name } else { '未找到' })

# ---------- 5. sync-briefing 的 DryRun 不写文件 ----------
Write-Host ''
Write-Host '[5] sync-briefing 的 -DryRun 不写文件' -ForegroundColor Cyan
$target = Join-Path $briefingDir '01-交接单-当前状态.md'
$beforeHash = if (Test-Path $target) { (Get-FileHash $target -Algorithm MD5).Hash } else { $null }
$dryOut = & powershell -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'sync-briefing.ps1') -DryRun -SkipTests 2>&1 | Out-String
$afterHash = if (Test-Path $target) { (Get-FileHash $target -Algorithm MD5).Hash } else { $null }
Check 'DryRun 未修改文件' ($beforeHash -eq $afterHash) $(if ($beforeHash -eq $afterHash) { '文件哈希不变' } else { '文件被改动！' })
Check 'DryRun 输出含 DRY RUN' ($dryOut -match 'DRY RUN') '标记存在'

# ---------- 6. 速览文件夹完整性 ----------
Write-Host ''
Write-Host '[6] 速览文件夹完整性' -ForegroundColor Cyan
$required = @(
    'README.md',
    '01-交接单-当前状态.md', '02-协作规范.md', '03-每周体检提示词.md',
    '04-任务报告模板.md', '05-订单状态机台账.md', '06-二期拓展功能规划.md',
    '07-质量门禁清单.md', '08-AI反常识清单.md', '09-风险台账.md',
    '10-论文素材索引.md', '11-答辩预案.md', '12-每周执行卡.md'
)
$missing = @()
foreach ($r in $required) {
    if (-not (Test-Path (Join-Path $briefingDir $r))) { $missing += $r }
}
Check '13 个文件齐全' ($missing.Count -eq 0) $(if ($missing.Count -eq 0) { '全部存在' } else { "缺失：$($missing -join ', ')" })

# 检查 README 里提到的每个文件都真实存在
$readme = Join-Path $briefingDir 'README.md'
if (Test-Path $readme) {
    $rt = [System.IO.File]::ReadAllText($readme, [System.Text.Encoding]::UTF8)
    $refs = [regex]::Matches($rt, '`(\d{2}-[^`]+\.md)`') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique
    $broken = @()
    foreach ($r in $refs) {
        if (-not (Test-Path (Join-Path $briefingDir $r))) { $broken += $r }
    }
    Check 'README 引用的文件都存在' ($broken.Count -eq 0) $(if ($broken.Count -eq 0) { "检查 $($refs.Count) 个引用" } else { "失效：$($broken -join ', ')" })
}

# ---------- 7. check-health 需要服务 ----------
Write-Host ''
Write-Host '[7] check-health（需要后端服务）' -ForegroundColor Cyan
$listening = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
$startedByMe = $false
$pid8080 = $null

if (-not $listening -and $WithServer) {
    Write-Host '   服务未起，自动启动...' -ForegroundColor DarkGray
    $jar = Join-Path $ProjectRoot 'backend\target\tutor-platform-backend-1.0.0.jar'
    $java = 'D:\JavaWeb\jdk-17.0.18\bin\java.exe'
    if ((Test-Path $jar) -and (Test-Path $java)) {
        $proc = Start-Process $java -ArgumentList '-jar', $jar, '--spring.profiles.active=dev' `
            -WorkingDirectory (Join-Path $ProjectRoot 'backend') -WindowStyle Hidden `
            -RedirectStandardOutput (Join-Path $ProjectRoot 'backend\self-test.log') `
            -RedirectStandardError (Join-Path $ProjectRoot 'backend\self-test.log.err') -PassThru
        $pid8080 = $proc.Id
        $startedByMe = $true
        Start-Sleep -Seconds 26
        $listening = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
    } else {
        Write-Host '   jar 或 java 不存在，跳过' -ForegroundColor Yellow
    }
}

if ($listening) {
    $out = & powershell -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'check-health.ps1') 2>&1 | Out-String
    $m = [regex]::Match($out, '结果：(\d+)/(\d+) 通过')
    if ($m.Success) {
        $p = [int]$m.Groups[1].Value; $t = [int]$m.Groups[2].Value
        Check 'check-health 全通过' ($p -eq $t) "$p/$t"
    } else {
        Check 'check-health 输出格式' $false '没找到「结果：x/y 通过」'
    }
    $fm = [regex]::Match($out, '失败：(\d+)')
    if ($fm.Success -and [int]$fm.Groups[1].Value -eq 0) {
        Check 'check-health 零失败' $true '失败 0'
    }
} else {
    Write-Host '   [SKIP] 服务未起（加 -WithServer 可自动起）' -ForegroundColor DarkGray
}

# 清理自己起的服务
if ($startedByMe -and $pid8080) {
    Write-Host '   停止自检启动的服务...' -ForegroundColor DarkGray
    Stop-Process -Id $pid8080 -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
    $still = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
    Check '自检服务已清理' (-not $still) $(if ($still) { '端口仍被占用' } else { '8080 已释放' })
    Remove-Item (Join-Path $ProjectRoot 'backend\self-test.log*') -ErrorAction SilentlyContinue
}

# ---------- 8. 全部通过时更新台账 ----------
# 只有当「所有检查都通过」才写入台账。任何一项失败都不记录，
# 这样下次 check-health 会继续报警"改了没验证"。
if ($script:fail -eq 0) {
    Write-Host ''
    Write-Host '[8] 更新脚本台账' -ForegroundColor Cyan
    $ledgerPath = Join-Path $PSScriptRoot 'script-ledger.json'
    $nowStr = (Get-Date -Format 'yyyy-MM-dd HH:mm:ss')
    $ledger = $null
    if (Test-Path $ledgerPath) {
        try { $ledger = [System.IO.File]::ReadAllText($ledgerPath, [System.Text.Encoding]::UTF8) | ConvertFrom-Json } catch { $ledger = $null }
    }
    if (-not $ledger) {
        $ledger = [pscustomobject]@{ scripts = [pscustomobject]@{} }
    }

    $scriptsHash = [ordered]@{}
    foreach ($s in @('check-health.ps1', 'sync-briefing.ps1', 'self-test.ps1')) {
        $p = Join-Path $PSScriptRoot $s
        if (-not (Test-Path $p)) { continue }
        $h = (Get-FileHash $p -Algorithm SHA256).Hash.Substring(0, 16)
        $scriptsHash[$s] = [pscustomobject]@{
            hash         = $h
            verifiedHash = $h
            verifiedAt   = $nowStr
        }
    }

    $out = [pscustomobject]@{ scripts = [pscustomobject]$scriptsHash }
    $out | ConvertTo-Json -Depth 5 | Out-File $ledgerPath -Encoding utf8 -Force
    Write-Host "   [OK]   台账已更新：$($scriptsHash.Keys -join ', ')" -ForegroundColor Green
} else {
    Write-Host ''
    Write-Host '[8] 跳过台账更新（有失败项，不标记为已验证）' -ForegroundColor Yellow
}

# ---------- 汇总 ----------
Write-Host ''
Write-Host '========================================' -ForegroundColor Cyan
$totalChecks = $script:pass + $script:fail
Write-Host (" 自检结果：{0}/{1} 通过" -f $script:pass, $totalChecks) -ForegroundColor $(if ($script:fail -eq 0) { 'Green' } else { 'Red' })
Write-Host '========================================' -ForegroundColor Cyan
Write-Host ''

if ($script:fail -gt 0) {
    Write-Host '有失败项，脚本本身有问题，修好再用。' -ForegroundColor Red
    exit 1
} else {
    Write-Host '脚本都正常，可以放心用。' -ForegroundColor Green
    exit 0
}
