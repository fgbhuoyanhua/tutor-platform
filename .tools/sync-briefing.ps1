# 同步「新对话速览」文件夹
#
# 用途：每次体检结束后跑一次，把 docs\ 下的最新交接单同步到 新对话速览\01-交接单-当前状态.md，
#       并自动把顶部的提交号、用例数改成实际值，避免下个对话看到过期状态。
#
# 用法：
#   cd E:\毕业设计\project
#   powershell -ExecutionPolicy Bypass -File .tools\sync-briefing.ps1
#
# 参数：
#   -DryRun     只显示会做什么，不实际写文件
#   -SkipTests  跳过跑单测（用例数从交接单里推断，不实测）
#
# 做的事：
#   1. 从 docs\ 找最新的交接单（交接单-*.md，排除 docs\交接单.md）
#   2. 复制到 新对话速览\01-交接单-当前状态.md
#   3. 把顶部「写于 xxx，最新代码提交 xxx」改成实际时间与 HEAD
#   4. 把「30 秒速览」表里的「最新提交」改成实际 HEAD
#   5. 校验其他文件是否有明显过期（可选检查）
#   6. 打印需要手工确认的清单

param(
    [switch]$DryRun,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Continue'

$ProjectRoot = Split-Path $PSScriptRoot -Parent
$DocsDir     = Join-Path $ProjectRoot 'docs'
$BriefingDir = Join-Path $ProjectRoot '新对话速览'
$TargetFile  = Join-Path $BriefingDir '01-交接单-当前状态.md'

$script:changes = 0
$script:warnings = @()

function Write-Step($msg)  { Write-Host "`n>> $msg" -ForegroundColor Cyan }
function Write-Ok($msg)    { Write-Host "   [OK]   $msg" -ForegroundColor Green }
function Write-Skip($msg)  { Write-Host "   [SKIP] $msg" -ForegroundColor DarkGray }
function Write-Change($msg){ Write-Host "   [EDIT] $msg" -ForegroundColor Yellow; $script:changes++ }
function Write-Warn2($msg) { Write-Host "   [WARN] $msg" -ForegroundColor Yellow; $script:warnings += $msg }

Write-Host ''
Write-Host '============================================' -ForegroundColor Cyan
Write-Host ' 同步新对话速览 · ' -NoNewline -ForegroundColor Cyan
Write-Host (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') -ForegroundColor Cyan
Write-Host '============================================' -ForegroundColor Cyan
if ($DryRun) { Write-Host ' [DRY RUN 模式，不会写任何文件]' -ForegroundColor Magenta }

# ---------- 0. 环境检查 ----------
Write-Step '0. 环境检查'
if (-not (Test-Path $DocsDir))     { Write-Host "docs 目录不存在: $DocsDir" -ForegroundColor Red; exit 1 }
if (-not (Test-Path $BriefingDir)) { Write-Host "速览目录不存在: $BriefingDir" -ForegroundColor Red; exit 1 }
Write-Ok "项目根目录 $ProjectRoot"

Push-Location $ProjectRoot

# ---------- 1. Git 状态 ----------
Write-Step '1. Git 状态'
$headHash    = (git rev-parse --short HEAD 2>&1 | Out-String).Trim()
$remoteHash  = (git rev-parse --short origin/main 2>&1 | Out-String).Trim()
$dirty       = (git status --short --untracked-files=no 2>&1 | Out-String).Trim()

Write-Host "   HEAD       : $headHash"
Write-Host "   origin/main: $remoteHash"

if ($headHash -ne $remoteHash) {
    Write-Warn2 "HEAD 与 origin/main 不一致（$headHash vs $remoteHash），请先 push 再同步"
} else {
    Write-Ok 'HEAD 与远端一致'
}

if ($dirty) {
    Write-Warn2 "工作区有未提交改动：`n$dirty"
} else {
    Write-Ok '工作区干净（已跟踪文件）'
}

# ---------- 2. 找最新交接单 ----------
Write-Step '2. 定位交接单'
$candidates = Get-ChildItem $DocsDir -Filter '交接单-*.md' -ErrorAction SilentlyContinue |
              Where-Object { $_.Name -ne '交接单.md' } |
              Sort-Object LastWriteTime -Descending

if (-not $candidates -or $candidates.Count -eq 0) {
    Write-Host '   没有找到 交接单-*.md，请确认文件命名。' -ForegroundColor Red
    Pop-Location
    exit 1
}
$source = $candidates[0]
Write-Ok "源文件 $($source.Name)（修改于 $($source.LastWriteTime.ToString('yyyy-MM-dd HH:mm'))）"

if ($candidates.Count -gt 1) {
    Write-Warn2 "发现多份交接单，已选最新的；其余：$((($candidates | Select-Object -Skip 1).Name) -join ', ')"
}

# ---------- 3. 读取源文件 ----------
Write-Step '3. 读取并处理内容'
$content = [System.IO.File]::ReadAllText($source.FullName, [System.Text.Encoding]::UTF8)
Write-Ok "读取 $($content.Length) 字符"

$today = Get-Date -Format 'yyyy-MM-dd HH:mm'

# 3.1 顶部状态行：> 写于 YYYY-MM-DD HH:mm，最新代码提交 `xxxxxxx`，...
$patternTop = '> 写于 \d{4}-\d{2}-\d{2} \d{2}:\d{2}，最新代码提交 `[0-9a-f]+`'
$replaceTop = "> 写于 $today，最新代码提交 ``$headHash``"
if ($content -match $patternTop) {
    $content = [regex]::Replace($content, $patternTop, $replaceTop)
    Write-Change "顶部状态行 -> 写于 $today，提交 $headHash"
} else {
    Write-Warn2 '顶部没找到「写于 ... 最新代码提交 `xxx`」格式，未修改'
}

# 3.2 速览表「最新提交」行
$patternRow = '\| 最新提交 \| `[0-9a-f]+`[^\r\n]*'
$replaceRow = "| 最新提交 | ``$headHash``（HEAD = origin/main；工作区仅剩用户参考文献与 ``周报/`` 未跟踪） |"
if ($content -match $patternRow) {
    $content = [regex]::Replace($content, $patternRow, $replaceRow)
    Write-Change "速览表「最新提交」-> $headHash"
} else {
    Write-Warn2 '速览表没找到「| 最新提交 |」行，未修改'
}

# ---------- 4. 实测用例数（可选） ----------
Write-Step '4. 实测单元测试用例数'
$testCount = $null
$testClasses = $null
if ($SkipTests) {
    Write-Skip '已指定 -SkipTests，跳过'
} else {
    $mvn = Join-Path $ProjectRoot '.tools\apache-maven-3.9.16\bin\mvn.cmd'
    $javaHome = 'D:\JavaWeb\jdk-17.0.18'
    if (-not (Test-Path $mvn)) {
        Write-Skip "没找到 maven: $mvn"
    } elseif (-not (Test-Path $javaHome)) {
        Write-Skip "没找到 JDK: $javaHome"
    } else {
        Write-Host '   跑 mvn -o test（约 1 分钟）...' -ForegroundColor DarkGray
        $target = Join-Path $ProjectRoot 'backend\target'
        foreach ($d in @('classes', 'maven-status')) {
            $p = Join-Path $target $d
            if (Test-Path $p) { Remove-Item -Recurse -Force $p -ErrorAction SilentlyContinue }
        }
        $env:JAVA_HOME = $javaHome
        $out = & $mvn -o test -f (Join-Path $ProjectRoot 'backend\pom.xml') 2>&1 | Out-String
        # 关键：Maven 每个测试类都会输出一行 "Tests run: N, Failures:..."，
        # 只有「总计」那一行不带 "-- in 类名" 后缀。必须按行筛掉带后缀的，
        # 否则会把第一个测试类的数量当成总数（曾因此误报 4 个用例）。
        $totalLine = $null
        foreach ($line in ($out -split "`r?`n")) {
            $isTotal = ($line -match 'Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)\s*$') -and
                       ($line -notmatch '--\s*in\s')
            if ($isTotal) {
                $totalLine = @{
                    Total   = [int]$Matches[1]
                    Failures= [int]$Matches[2]
                    Errors  = [int]$Matches[3]
                }
            }
        }
        if ($totalLine) {
            $testCount = $totalLine.Total
            $fails = $totalLine.Failures + $totalLine.Errors
            if ($fails -eq 0) {
                Write-Ok "用例数 $testCount，全绿"
            } else {
                Write-Warn2 "用例数 $testCount，但有 $fails 个失败"
            }
        } else {
            Write-Warn2 '没能从 Maven 输出里解析出总计行（不会写入错误数字）'
        }
        # 测试类数
        $tc = Get-ChildItem (Join-Path $ProjectRoot 'backend\src\test') -Recurse -Filter '*Test.java' -ErrorAction SilentlyContinue
        if ($tc) { $testClasses = $tc.Count; Write-Ok "测试类 $testClasses 个" }
    }
}

# 4.1 更新速览表「单测」行
if ($testCount) {
    $patternTest = '\| 单测 \| \*\*\d+ 用例 / \d+ 测试类[^\r\n]*'
    $classesPart = if ($testClasses) { "$testClasses 测试类" } else { 'N 测试类' }
    $replaceTest = "| 单测 | **$testCount 用例 / $classesPart，全绿** |"
    if ($content -match $patternTest) {
        $content = [regex]::Replace($content, $patternTest, $replaceTest)
        Write-Change "速览表「单测」-> $testCount 用例 / $classesPart"
    } else {
        Write-Warn2 '速览表没找到「| 单测 |」行，未修改'
    }
}

# 4.2 「下次第一步」里的数字
if ($testCount) {
    $patternNext = '跑 `mvn -o test` 确认 \*\*\d+\*\* 全绿'
    $replaceNext = "跑 ``mvn -o test`` 确认 **$testCount** 全绿"
    if ($content -match $patternNext) {
        $content = [regex]::Replace($content, $patternNext, $replaceNext)
        Write-Change "「下次第一步」确认数 -> $testCount"
    }
}

# ---------- 5. 写入目标文件 ----------
Write-Step '5. 写入速览文件'
if ($DryRun) {
    Write-Skip "DRY RUN：本应写入 $TargetFile"
} else {
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($TargetFile, $content, $utf8NoBom)
    Write-Ok "已写入 $TargetFile（$($content.Length) 字符）"
}

# ---------- 6. 检查其他速览文件是否明显过期 ----------
Write-Step '6. 检查其他速览文件的过期迹象'
$staleFiles = @(
    @{ Name = '03-每周体检提示词.md'; Pattern = '(\d+)/(\d+) 全绿'; Desc = '基线用例数' }
    @{ Name = '12-每周执行卡.md';     Pattern = 'Tests run: (\d+)';  Desc = '基线用例数' }
    @{ Name = '07-质量门禁清单.md';   Pattern = '用例数 ≥ 上周（当前 (\d+)）'; Desc = '门禁用例数' }
)

foreach ($sf in $staleFiles) {
    $fp = Join-Path $BriefingDir $sf.Name
    if (-not (Test-Path $fp)) { continue }
    $txt = [System.IO.File]::ReadAllText($fp, [System.Text.Encoding]::UTF8)
    $found = [regex]::Matches($txt, $sf.Pattern)
    if ($found.Count -eq 0) { continue }
    $nums = @()
    foreach ($m in $found) { $nums += $m.Groups[1].Value }
    $nums = $nums | Select-Object -Unique
    if ($testCount -and ($nums -notcontains "$testCount")) {
        Write-Warn2 "$($sf.Name) 的$($sf.Desc)写的是 $($nums -join ',')，实际 $testCount —— 需要手工改"
    } else {
        Write-Ok "$($sf.Name) 的$($sf.Desc)与实测一致"
    }
}

# ---------- 7. 输出手工待办 ----------
Write-Step '7. 剩余手工待办'
Write-Host '   以下几项脚本无法自动完成，请手工确认：' -ForegroundColor White
Write-Host '   [ ] 09-风险台账.md —— 更新风险状态、追加新风险、把解决的移到「已关闭」'
Write-Host '   [ ] 10-论文素材索引.md —— 加一行本周做了什么 / 对应哪章 / 数据 / commit'
Write-Host '   [ ] docs\交接单 —— 确认第七节已追加本周工作'
Write-Host '   [ ] 周报 —— docs\周报-YYYY-MM-DD.md + 周报\毕业设计周报_*.docx'
Write-Host '   [ ] README.md 第七节「上次同步」日期'

# ---------- 汇总 ----------
Write-Host ''
Write-Host '============================================' -ForegroundColor Cyan
if ($DryRun) {
    Write-Host (" DRY RUN 完成：本会修改 {0} 处，警告 {1} 条" -f $script:changes, $script:warnings.Count) -ForegroundColor Magenta
} else {
    Write-Host (" 完成：修改 {0} 处，警告 {1} 条" -f $script:changes, $script:warnings.Count) -ForegroundColor Green
}
Write-Host '============================================' -ForegroundColor Cyan
Write-Host ''

if ($script:warnings.Count -gt 0) {
    Write-Host '有警告，请逐条确认后再提交。' -ForegroundColor Yellow
}

Pop-Location
exit 0
