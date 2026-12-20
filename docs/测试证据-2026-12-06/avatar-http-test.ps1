$ErrorActionPreference = 'Stop'
$base = 'http://127.0.0.1:8080'
$api = $base + '/api'
$assetDir = 'E:\毕业设计\project\docs\测试证据-2026-12-06\avatar-assets'
$uploadRoot = 'E:\毕业设计\project\uploads'
$out = [ordered]@{}

function Login([string]$u) {
  $body = @{ username = $u; password = '123456' } | ConvertTo-Json
  $r = Invoke-RestMethod -Uri "$api/auth/login" -Method Post -ContentType 'application/json' -Body $body
  return $r.data.token
}
function Upload([string]$token, [string]$filePath) {
  $resp = Invoke-WebRequest -Uri "$api/users/avatar" -Method Post -Headers @{ Authorization = "Bearer $token" } -Form @{ file = Get-Item $filePath } -SkipHttpErrorCheck
  return @{ status = [int]$resp.StatusCode; body = ($resp.Content | ConvertFrom-Json) }
}

$student = Login 'student01'
$tutor = Login 'tutor01'
$out.loginStudent = ($student.Length -gt 20)
$out.loginTutor = ($tutor.Length -gt 20)

# 1) 正常上传
$r1 = Upload $student "$assetDir\avatar-small.png"
$out.uploadSmallStatus = $r1.status
$out.uploadSmallPath = $r1.body.data
if ($r1.status -ne 200 -or -not $r1.body.data.StartsWith('/api/users/avatar/4/')) { throw '正常上传失败' }

# 2) 带 Authorization 头读取
$g1 = Invoke-WebRequest -Uri ($base + $r1.body.data) -Headers @{ Authorization = "Bearer $student" } -SkipHttpErrorCheck
$out.getWithHeaderStatus = [int]$g1.StatusCode
$out.getWithHeaderType = $g1.Headers['Content-Type']
$out.getWithHeaderBytes = $g1.RawContentLength

# 3) 仅 ?token= 读取（img 标签场景）
$g2 = Invoke-WebRequest -Uri ($base + $r1.body.data + '?token=' + [uri]::EscapeDataString($student)) -SkipHttpErrorCheck
$out.getWithQueryTokenStatus = [int]$g2.StatusCode
$out.getWithQueryTokenBytes = $g2.RawContentLength

# 4) 无 token 读取应 401
$g3 = Invoke-WebRequest -Uri ($base + $r1.body.data) -SkipHttpErrorCheck
$out.getNoTokenStatus = [int]$g3.StatusCode
$out.getNoTokenCode = ($g3.Content | ConvertFrom-Json).code

# 5) 路径穿越应被拦（编码斜杠/反斜杠都试）
$enc1 = "$base/api/users/avatar/4/..%2F..%2Favatar-assets%2Fnote.txt"
$enc2 = "$base/api/users/avatar/4/..%5C..%5Cavatar-assets%5Cnote.txt"
$t1 = Invoke-WebRequest -Uri $enc1 -Headers @{ Authorization = "Bearer $student" } -SkipHttpErrorCheck
$t2 = Invoke-WebRequest -Uri $enc2 -Headers @{ Authorization = "Bearer $student" } -SkipHttpErrorCheck
$out.traversalSlashStatus = [int]$t1.StatusCode
$out.traversalBackslashStatus = [int]$t2.StatusCode

# 6) 2MB 边界
$r2 = Upload $student "$assetDir\exact-2mb.png"
$out.uploadExact2mbStatus = $r2.status
$out.uploadExact2mbPath = $r2.body.data
if ($r2.status -ne 200) { throw '2MB 边界应通过' }
$r3 = Upload $student "$assetDir\over-2mb.png"
$out.uploadOver2mbStatus = $r3.status
$out.uploadOver2mbMessage = $r3.body.message

# 7) 非图片拒绝
$r4 = Upload $student "$assetDir\note.txt"
$out.uploadTxtStatus = $r4.status
$out.uploadTxtMessage = $r4.body.message

# 8) 覆盖上传：旧文件应被删除
$oldName = $r2.body.data.Substring($r2.body.data.LastIndexOf('/') + 1)
$oldFile = Join-Path $uploadRoot ("avatar\4\" + $oldName)
$out.oldFileExistsBefore = Test-Path $oldFile
$r5 = Upload $student "$assetDir\avatar-small.png"
$out.uploadOverwriteStatus = $r5.status
$out.newAvatarPath = $r5.body.data
$out.oldFileExistsAfter = Test-Path $oldFile
if ($r5.status -ne 200) { throw '覆盖上传失败' }
if (Test-Path $oldFile) { throw '旧头像文件未删除' }

# 9) 老师也能传（不限角色）
$r6 = Upload $tutor "$assetDir\avatar-small.png"
$out.tutorUploadStatus = $r6.status
$out.tutorAvatarPath = $r6.body.data

$out.finalStudentAvatar = $r5.body.data
$out.finalTutorAvatar = $r6.body.data
$out | ConvertTo-Json -Depth 5 | Set-Content 'E:\毕业设计\project\docs\测试证据-2026-12-06\avatar-real-http.json' -Encoding UTF8
$out | ConvertTo-Json -Depth 5
