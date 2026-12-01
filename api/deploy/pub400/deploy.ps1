#Requires -Version 5.1
<#
.SYNOPSIS
    iOpsDesk —— PUB400 部署脚本（env.sh 生成 + 校验 + 可选 FTP 上传）。

.DESCRIPTION
    把《PUB400部署操作手册》的 4.2 / 4.3 / 4.4 三步固化为一条命令：

      1) 可选构建 jar（-Build）；
      2) 用 UTF-8 严格读写 env.sh 模板并替换三个占位符
         （必须用 [IO.File]::ReadAllText，Get-Content -Raw 在 PS 5.1 下按 ANSI 读取，
           会把含中文注释的行结构打乱，导致 export JWT_KEYS 被并进注释）；
      3) 生成后立即断言：行数基线 / 无残留占位符 / 无 b64:b64 / 无 BOM / 无 CR /
         JWT 密钥可解码且 >= 32 字节；
      4) 可选通过 FTP:21 上传（-Upload）。凭据写入临时 netrc 文件并即时删除，
         避免密码出现在命令行历史与进程列表里。

.PARAMETER AppDir
    api 模块根目录。默认按脚本位置推断（api/deploy/pub400/deploy.ps1 的上两级）。

.PARAMETER CorsOrigin
    写入 CORS_ALLOWED_ORIGINS 的前端域名，必须带 scheme。
    ProductionConfigGuard 会拒绝 localhost / 127.x / 0.0.0.0 / 通配。

.PARAMETER JwtKey
    复用或轮换 JWT 密钥。裸 base64 或带 k1=b64: 前缀都接受。
    省略时优先复用本机缓存，否则新生成一把。

.PARAMETER RotateKey
    强制生成新密钥，忽略本机缓存。旧 kid 签发的令牌会全部失效。

.PARAMETER Password
    A7RXUZZ 密码。省略则交互输入（推荐）；显式传入会留在 PowerShell 历史里。

.PARAMETER OutFile
    生成的 env.sh 落盘位置，默认 $env:TEMP\env.sh。

.PARAMETER Build
    先执行 mvn -B -DskipTests package。

.PARAMETER Upload
    生成后通过 FTP:21 上传 env.sh。

.PARAMETER All
    配合 -Upload：同时上传 application-ibmi.yml、四个 .sh 与 jar。

.PARAMETER KeepTemp
    上传成功后保留本地 env.sh（默认删除，因为含明文密码）。

.EXAMPLE
    .\deploy.ps1
    只生成并校验 $env:TEMP\env.sh，然后手工用 ACS IFS 上传。

.EXAMPLE
    .\deploy.ps1 -Upload
    生成 + 校验 + FTP 上传 env.sh。

.EXAMPLE
    .\deploy.ps1 -Build -Upload -All
    构建 jar，并把全部部署资产上传。

.EXAMPLE
    .\deploy.ps1 -JwtKey 'AbCd...='
    指定密钥，保证重部署时存量令牌仍然有效。
#>
[CmdletBinding()]
param(
    [string]$AppDir = '',
    [string]$CorsOrigin = 'https://iopsdesk.example.com',
    [string]$JwtKey = '',
    [switch]$RotateKey,
    [string]$Password = '',
    [string]$OutFile = "$env:TEMP\env.sh",
    [switch]$Build,
    [switch]$Upload,
    [switch]$All,
    [switch]$KeepTemp,
    [string]$FtpHost = 'pub400.com',
    [string]$FtpUser = 'A7RXUZZ',
    [string]$RemoteAppDir = '/home/A7RXUZZ/app',
    [string]$RemoteConfigDir = '/home/A7RXUZZ/config'
)

$ErrorActionPreference = 'Stop'

$ExpectedJarSize = 78589438
$ExpectedEnvLines = 63

function Write-Step([string]$Message) { Write-Host "[deploy] $Message" -ForegroundColor Cyan }
function Write-Ok([string]$Message) { Write-Host "[deploy][OK] $Message" -ForegroundColor Green }
function Write-Note([string]$Message) { Write-Host "[deploy][WARN] $Message" -ForegroundColor Yellow }
function Stop-Deploy([string]$Message) {
    Write-Host "[deploy][FAIL] $Message" -ForegroundColor Red
    exit 1
}

function Test-CorsOrigin([string]$Origin) {
    $problems = @()
    if ($Origin -notmatch '^https?://') {
        $problems += "CORS 必须带 scheme（http:// 或 https://），当前: $Origin"
    }
    if ($Origin -match '/$') {
        $problems += 'CORS 不能以斜杠结尾（浏览器 Origin 头不带末尾斜杠）'
    }
    if ($Origin -match ',') {
        $problems += '本脚本只支持单个 Origin，多域名请直接编辑 env.sh'
    }
    $hostPart = ($Origin -replace '^[a-z][a-z0-9+.-]*://', '').ToLowerInvariant()
    if ($hostPart -eq '*' -or $hostPart -match '^\*\.' -or $hostPart -match '^localhost' `
            -or $hostPart -match '^127\.' -or $hostPart -match '^0\.0\.0\.0' -or $hostPart -match '^\[::1\]') {
        $problems += "ProductionConfigGuard 会拒绝该 Origin: $Origin（localhost/127.x/0.0.0.0/通配 均不允许）"
    }
    return $problems
}

function Test-EnvContent([string]$Text, [int]$BaselineLines, [string]$SecretBase64) {
    $problems = @()
    $lines = $Text -split "`n"

    if ($BaselineLines -gt 0 -and $lines.Count -ne $BaselineLines) {
        $problems += "行数 $($lines.Count) 与模板基线 $BaselineLines 不一致（有行被合并或吞进注释）"
    }
    if ($Text -match 'REPLACE_WITH') {
        $problems += '仍残留 REPLACE_WITH 占位符'
    }
    if ($Text -match 'b64:b64') {
        $problems += 'JWT_KEYS 出现 b64:b64 双前缀（base64 解码会失败）'
    }
    if ($Text -match "`r") {
        $problems += '含 CR（CRLF 换行），PASE 下会报 Bad interpreter'
    }

    $jwtLines = @($lines | Where-Object { $_ -match '^export JWT_KEYS=' })
    if ($jwtLines.Count -ne 1) {
        $problems += "export JWT_KEYS 行数 $($jwtLines.Count)，期望 1（被注释吞掉时会是 0）"
    } elseif ($jwtLines[0] -notmatch "k1=b64:$([regex]::Escape($SecretBase64))'") {
        $problems += 'JWT_KEYS 行内容与预期密钥不一致'
    }

    $pwdLines = @($lines | Where-Object { $_ -match '^export SPRING_DATASOURCE_PASSWORD=' })
    if ($pwdLines.Count -ne 1) {
        $problems += "export SPRING_DATASOURCE_PASSWORD 行数 $($pwdLines.Count)，期望 1"
    }

    $corsLines = @($lines | Where-Object { $_ -match '^export CORS_ALLOWED_ORIGINS=' })
    if ($corsLines.Count -ne 1) {
        $problems += "export CORS_ALLOWED_ORIGINS 行数 $($corsLines.Count)，期望 1"
    }

    return $problems
}

function Invoke-FtpPut([string]$LocalPath, [string]$RemotePath) {
    $curlCmd = Get-Command curl.exe -ErrorAction SilentlyContinue
    if (-not $curlCmd) {
        Stop-Deploy 'curl.exe 不存在（Windows 10 1803+ 自带），无法通过 FTP 上传；请改用 ACS IFS'
    }

    $netrc = Join-Path $env:TEMP ('iopsdesk-netrc-' + [Guid]::NewGuid().ToString('N'))
    $netrcBody = "machine $FtpHost`nlogin $FtpUser`npassword $Password`n"
    [IO.File]::WriteAllText($netrc, $netrcBody, (New-Object System.Text.UTF8Encoding($false)))
    try { & icacls $netrc /inheritance:r /grant:r "$($env:USERNAME):(R)" | Out-Null } catch { }

    try {
        $mb = [Math]::Round((Get-Item $LocalPath).Length / 1MB, 2)
        Write-Step "上传 $([IO.Path]::GetFileName($LocalPath)) ($mb MB) -> ftp://$FtpHost$RemotePath"
        $out = & $curlCmd.Source --netrc-file $netrc --disable-epsv --ftp-create-dirs `
            -sS --max-time 900 -T $LocalPath "ftp://$FtpHost$RemotePath" 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "curl 退出码 $LASTEXITCODE : $out"
        }
        Write-Ok "上传完成 $RemotePath"
    } finally {
        Remove-Item $netrc -Force -ErrorAction SilentlyContinue
    }
}

# ---------------------------------------------------------------- 0. 路径解析
if (-not $AppDir) {
    $AppDir = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
}
if (-not $AppDir -or -not (Test-Path $AppDir)) {
    $AppDir = 'd:\vueprojects\iOpsDesk\api'
}

$Pub400Dir = Join-Path $AppDir 'deploy\pub400'
$TemplatePath = Join-Path $Pub400Dir 'env.sh'
$ConfigPath = Join-Path $Pub400Dir 'application-ibmi.yml'
$JarPath = Join-Path $AppDir 'target\iopsdesk-api-0.0.1-SNAPSHOT.jar'

Write-Step "AppDir = $AppDir"
Write-Step "输出   = $OutFile"

foreach ($required in @(
        @{ Path = $TemplatePath; Name = 'deploy\pub400\env.sh' },
        @{ Path = (Join-Path $Pub400Dir 'start.sh'); Name = 'deploy\pub400\start.sh' },
        @{ Path = (Join-Path $Pub400Dir 'stop.sh'); Name = 'deploy\pub400\stop.sh' },
        @{ Path = (Join-Path $Pub400Dir 'check.sh'); Name = 'deploy\pub400\check.sh' },
        @{ Path = $ConfigPath; Name = 'deploy\pub400\application-ibmi.yml' }
    )) {
    if (-not (Test-Path $required.Path)) {
        Stop-Deploy "缺少部署资产 $($required.Name)（期望在 $($required.Path)）"
    }
}

# ---------------------------------------------------------------- 1. 构建 jar
if ($Build) {
    Write-Step 'mvn -B -DskipTests package'
    Push-Location $AppDir
    try {
        & mvn -B -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            Stop-Deploy "mvn 构建失败（退出码 $LASTEXITCODE）"
        }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path $JarPath)) {
    Stop-Deploy "jar 不存在: $JarPath（先执行 .\deploy.ps1 -Build 或 mvn -B -DskipTests package）"
}
$jarSize = (Get-Item $JarPath).Length
if ($jarSize -ne $ExpectedJarSize) {
    Write-Note "jar 字节数 $jarSize 与手册记录的 $ExpectedJarSize 不同（代码有改动时属正常）"
} else {
    Write-Ok "jar 字节数 $jarSize"
}

# ---------------------------------------------------------------- 2. 采集密码
if ($Password) {
    Write-Note '通过 -Password 传入，密码会留在 PowerShell 历史里；建议省略该参数改为交互输入'
} else {
    $secure = Read-Host -AsSecureString 'A7RXUZZ 密码'
    $Password = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
}
if ([string]::IsNullOrWhiteSpace($Password)) {
    Stop-Deploy '密码为空'
}
if ($Password.Contains("'")) {
    Stop-Deploy "密码含单引号，会截断 env.sh 里的单引号字符串；请在服务器上手工编辑该行并转义"
}

# ---------------------------------------------------------------- 3. 解析 JWT 密钥
$KeyCache = Join-Path $env:TEMP 'iopsdesk-jwt-key.k1'

if ($JwtKey) {
    $JwtKey = $JwtKey.Trim()
    foreach ($prefix in @('k1=b64:', 'k1=', 'b64:')) {
        if ($JwtKey.StartsWith($prefix)) {
            $JwtKey = $JwtKey.Substring($prefix.Length)
        }
    }
    Write-Step '使用 -JwtKey 指定的密钥'
} elseif (-not $RotateKey -and (Test-Path $KeyCache)) {
    $JwtKey = ([IO.File]::ReadAllText($KeyCache, [Text.Encoding]::UTF8)).Trim()
    Write-Note "复用本机缓存密钥 $KeyCache（要轮换请加 -RotateKey）"
} else {
    $buf = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buf)
    $JwtKey = [Convert]::ToBase64String($buf)
    try {
        [IO.File]::WriteAllText($KeyCache, $JwtKey, (New-Object System.Text.UTF8Encoding($false)))
        & icacls $KeyCache /inheritance:r /grant:r "$($env:USERNAME):(R,W)" | Out-Null
        Write-Step "已生成新密钥并缓存到 $KeyCache"
    } catch {
        Write-Note "密钥缓存写入失败（$($_.Exception.Message)），下次部署需用 -JwtKey 传入"
    }
}

try {
    $keyBytes = [Convert]::FromBase64String($JwtKey)
} catch {
    Stop-Deploy "JWT 密钥不是合法 base64: $($_.Exception.Message)"
}
if ($keyBytes.Length -lt 32) {
    Stop-Deploy "JWT 密钥解码后只有 $($keyBytes.Length) 字节，JwtTokenProvider 要求 >= 32"
}

# ---------------------------------------------------------------- 4. CORS 校验
$corsProblems = Test-CorsOrigin $CorsOrigin
if ($corsProblems.Count -gt 0) {
    Stop-Deploy ($corsProblems -join '；')
}

# ---------------------------------------------------------------- 5. 生成 env.sh
$template = [IO.File]::ReadAllText($TemplatePath, [Text.Encoding]::UTF8)
$baselineLines = ($template -split "`n").Count

$text = $template.Replace('REPLACE_WITH_32_BYTE_BASE64', $JwtKey)
$text = $text.Replace('REPLACE_WITH_YOUR_PASSWORD', $Password)
$text = $text.Replace('https://REPLACE_WITH_REAL_FRONTEND_HOST', $CorsOrigin)
$text = $text -replace "`r`n", "`n"

$problems = Test-EnvContent $text $baselineLines $JwtKey
if ($problems.Count -gt 0) {
    Stop-Deploy ("生成的 env.sh 未通过校验：" + ($problems -join '；'))
}

$outDir = Split-Path -Parent $OutFile
if ($outDir -and -not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}
[IO.File]::WriteAllText($OutFile, $text, (New-Object System.Text.UTF8Encoding($false)))

# 落盘后再校验一次字节层，防止写入环节引入 BOM
$head = [IO.File]::ReadAllBytes($OutFile)
if ($head.Length -gt 3 -and $head[0] -eq 0xEF -and $head[1] -eq 0xBB -and $head[2] -eq 0xBF) {
    Stop-Deploy '落盘文件带 UTF-8 BOM，首行 #!/bin/sh 会失效'
}
$written = [IO.File]::ReadAllText($OutFile, [Text.Encoding]::UTF8)
$lineCount = ($written -split "`n").Count

$sha = [System.Security.Cryptography.SHA256]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes($JwtKey))
$fingerprint = ([BitConverter]::ToString($sha) -replace '-', '').Substring(0, 8)

Write-Ok "已生成 $OutFile"
Write-Step "行数=$lineCount（基线 $baselineLines）  字节=$((Get-Item $OutFile).Length)  残留占位符=0"
Write-Step "JWT kid=k1  $($JwtKey.Length) 字符  sha256[:8]=$fingerprint（完整密钥只在 env.sh 里，不打印）"
Write-Step "CORS_ALLOWED_ORIGINS=$CorsOrigin"

# ---------------------------------------------------------------- 6. 可选上传
$uploaded = $false
if ($Upload) {
    $items = @(
        @{ Local = $OutFile; Remote = "$RemoteAppDir/env.sh" }
    )
    if ($All) {
        $items += @(
            @{ Local = (Join-Path $Pub400Dir 'start.sh'); Remote = "$RemoteAppDir/start.sh" },
            @{ Local = (Join-Path $Pub400Dir 'stop.sh'); Remote = "$RemoteAppDir/stop.sh" },
            @{ Local = (Join-Path $Pub400Dir 'check.sh'); Remote = "$RemoteAppDir/check.sh" },
            @{ Local = (Join-Path $Pub400Dir 'setup.sh'); Remote = "$RemoteAppDir/setup.sh" },
            @{ Local = $ConfigPath; Remote = "$RemoteConfigDir/application-ibmi.yml" },
            @{ Local = $JarPath; Remote = "$RemoteAppDir/iopsdesk-api-0.0.1-SNAPSHOT.jar" }
        )
    }
    foreach ($item in $items) {
        if (-not (Test-Path $item.Local)) {
            Stop-Deploy "待上传文件不存在: $($item.Local)"
        }
        Invoke-FtpPut $item.Local $item.Remote
    }
    $uploaded = $true
    Write-Note 'FTP 上传会把权限重置为 777，必须在服务器上执行 setup.sh 收紧权限'
}

# ---------------------------------------------------------------- 7. 收尾
if ($uploaded -and -not $KeepTemp) {
    Remove-Item $OutFile -Force -ErrorAction SilentlyContinue
    Write-Step "已删除本地临时文件 $OutFile（含明文密码）"
} elseif (-not $uploaded) {
    Write-Step "本地文件保留在 $OutFile（含明文密码），上传完请手工删除：Remove-Item '$OutFile' -Force"
}

Write-Host ''
Write-Host '下一步（服务器侧）：' -ForegroundColor Cyan
if (-not $uploaded) {
    Write-Host '  1) 用 ACS IFS 把上面这个文件覆盖粘贴到 /home/A7RXUZZ/app/'
    Write-Host '     资源管理器地址栏：explorer.exe $env:TEMP'
}
Write-Host '  2) 5250 命令行执行：CALL QP2TERM'
Write-Host '  3) 在 PASE 里执行：  sh /home/A7RXUZZ/app/setup.sh'
Write-Host '  4) 退出 PASE：        exit'
Write-Host '  5) 5250 命令行提交：  SBMJOB CMD(CALL PGM(QP2SHELL2) PARM(''/home/A7RXUZZ/app/env.sh'')) JOB(IOPSDESK) JOBQ(QUSRNOMAX) ALWMLTTHD(*YES)'
Write-Host '     注意：PUB400 上 A7RXUZZ 无 *JOBCTL，不能用 QBATCH（会报 not authorized to job queue）'
Write-Host '  6) 20 秒后验证：      sh /home/A7RXUZZ/app/check.sh'
Write-Host ''

exit 0