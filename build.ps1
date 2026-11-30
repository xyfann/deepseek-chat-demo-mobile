#requires -Version 5.1
<#
  一条命令构建 APK：Web 产物 → APK。

  用法：
    .\build.ps1                 # release APK（推荐，关闭了 WebView 远程调试）
    .\build.ps1 -Variant debug  # 调试 APK（带应用后缀 .debug，可被 Chrome 检查）
    .\build.ps1 -SkipWebBuild   # 只重新打包原生层

  依赖：Node 22+、JDK 17、Android SDK（platform 35 / build-tools 35.0.0）、Gradle 8.9。
#>
[CmdletBinding()]
param(
    [ValidateSet('release', 'debug')]
    [string]$Variant = 'release',
    [string]$AndroidSdk = '',
    [string]$Gradle = '',
    [switch]$SkipWebBuild
)

$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot
$webDir = Join-Path $root 'web'
$androidDir = Join-Path $root 'android'
$assetsDir = Join-Path $androidDir 'app\src\main\assets\www'
$outputDir = Join-Path $root 'dist'

function Write-Step([string]$text) {
    Write-Host ""
    Write-Host "==> $text" -ForegroundColor Cyan
}

function Resolve-AndroidSdk {
    if ($AndroidSdk) { return $AndroidSdk }
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    $fallback = 'S:\DSH-Workbox\.android-sdk'
    if (Test-Path $fallback) { return $fallback }
    throw "找不到 Android SDK。请设置 ANDROID_HOME 或传 -AndroidSdk <path>。"
}

function Resolve-Gradle {
    if ($Gradle) { return $Gradle }
    $cmd = Get-Command gradle -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $fallback = 'S:\DSH-Workbox\.gradle-dist\gradle-8.9\bin\gradle.bat'
    if (Test-Path $fallback) { return $fallback }
    throw "找不到 Gradle。请设置 PATH、传 -Gradle <path>，或解压 gradle-8.9 到 .gradle-dist。"
}

$sdkPath = Resolve-AndroidSdk
if (-not (Test-Path (Join-Path $sdkPath 'platforms\android-35\android.jar'))) {
    throw "Android SDK 缺少 platforms;android-35：$sdkPath"
}
$gradlePath = Resolve-Gradle
$env:ANDROID_HOME = $sdkPath
$env:ANDROID_SDK_ROOT = $sdkPath

# keytool 不一定在 PATH 上（本机 java 走 Oracle javapath），优先用 JAVA_HOME 里的
$keytoolPath = 'keytool'
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
    if (Test-Path $candidate) { $keytoolPath = $candidate }
}

# ---------------------------------------------------------------- Web 构建
if (-not $SkipWebBuild) {
    Write-Step "构建 Web 层"
    if (-not (Test-Path (Join-Path $webDir 'node_modules'))) {
        Push-Location $webDir
        try { npm install --no-audit --no-fund } finally { Pop-Location }
    }
    Push-Location $webDir
    try {
        $env:NODE_ENV = 'production'
        npm run build
        if ($LASTEXITCODE -ne 0) { throw "Web 构建失败（exit $LASTEXITCODE）" }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path (Join-Path $webDir 'dist\index.html'))) {
    throw "缺少 web\dist\index.html，请先构建 Web 层。"
}

# ------------------------------------------------------------ 同步静态资源
Write-Step "同步 Web 产物到 assets/www"
robocopy (Join-Path $webDir 'dist') $assetsDir /MIR /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy 同步失败（exit $LASTEXITCODE）" }

# ------------------------------------------------------------ SDK / 签名
Write-Step "写入 local.properties 与本地签名"
$sdkForProps = $sdkPath.Replace('\', '/')
"sdk.dir=$sdkForProps" | Set-Content -Encoding ascii (Join-Path $androidDir 'local.properties')

$keystoreDir = Join-Path $androidDir 'keystore'
$keystorePath = Join-Path $keystoreDir 'sideload.jks'
$keystoreProps = Join-Path $androidDir 'keystore.properties'
if (-not (Test-Path $keystorePath)) {
    New-Item -ItemType Directory -Force -Path $keystoreDir | Out-Null
    $password = 'chatdemo-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
    # keytool 把进度打到 stderr，PowerShell 5.1 会把原生 stderr 当成错误终止脚本；
    # 交给 cmd 处理重定向，只保留退出码。
    $keytoolArgs = "-genkeypair -keystore `"$keystorePath`" -alias chatdemo -keyalg RSA " +
        "-keysize 2048 -validity 10000 -storepass $password -keypass $password " +
        "-dname `"CN=chat-demo-mobile, OU=Local, O=Local, C=CN`""
    & cmd.exe /c "`"$keytoolPath`" $keytoolArgs 2>nul" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool 生成签名失败（exit $LASTEXITCODE）" }
    @"
storeFile=keystore/sideload.jks
storePassword=$password
keyAlias=chatdemo
keyPassword=$password
"@ | Set-Content -Encoding ascii $keystoreProps
    Write-Host "已生成本地签名: $keystorePath（密码在 keystore.properties，请自行备份）"
}

# ---------------------------------------------------------------- Gradle
Write-Step "Gradle assemble$($Variant.Substring(0,1).ToUpper() + $Variant.Substring(1))"
$task = if ($Variant -eq 'debug') { 'assembleDebug' } else { 'assembleRelease' }
Push-Location $root
try {
    & $gradlePath -p $androidDir $task --console=plain --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（exit $LASTEXITCODE）" }
} finally {
    Pop-Location
}

# ---------------------------------------------------------------- 产物
$apkName = if ($Variant -eq 'debug') { 'app-debug.apk' } else { 'app-release.apk' }
$apkPath = Join-Path $androidDir "app\build\outputs\apk\$Variant\$apkName"
if (-not (Test-Path $apkPath)) { throw "没有找到 APK：$apkPath" }

New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
$target = Join-Path $outputDir "chat-demo-mobile-$Variant.apk"
Copy-Item $apkPath $target -Force

$sizeMb = [math]::Round((Get-Item $target).Length / 1MB, 2)
$hash = (Get-FileHash $target -Algorithm SHA256).Hash
Write-Step "完成"
Write-Host "APK : $target"
Write-Host "大小: $sizeMb MB"
Write-Host "SHA256: $hash"