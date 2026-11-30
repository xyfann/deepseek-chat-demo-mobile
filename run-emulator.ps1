#requires -Version 5.1
<#
  在 PC 上打开带窗口的安卓模拟器，用鼠标操作 App。

  用法：
    .\run-emulator.ps1                 # 启动模拟器 + 安装并打开 release APK
    .\run-emulator.ps1 -NoInstall      # 只开模拟器
    .\run-emulator.ps1 -Apk path\to.apk

  鼠标 = 手指；模拟器右侧工具栏的 ◁ 是返回键、○ 是主页、□ 是最近任务。
  中文字符输入：直接用 PC 键盘打字即可；模拟器会自动把键盘输入送进输入框。
#>
[CmdletBinding()]
param(
    [string]$Apk = '',
    [string]$Avd = 'dsh',
    [string]$AndroidSdk = '',
    [switch]$NoInstall
)

$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot

function Resolve-Sdk {
    if ($AndroidSdk) { return $AndroidSdk }
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    $fallback = 'S:\DSH-Workbox\.android-sdk'
    if (Test-Path $fallback) { return $fallback }
    throw '找不到 Android SDK，请设置 ANDROID_HOME 或传 -AndroidSdk。'
}

$sdk = Resolve-Sdk
$emulator = Join-Path $sdk 'emulator\emulator.exe'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
if (-not (Test-Path $emulator)) { throw "缺少模拟器：$emulator（sdkmanager 装 emulator 包）" }
if (-not (Test-Path $adb)) { throw "缺少 adb：$adb" }

# 没有 AVD 才创建（API 35 / x86_64 / Pixel 6）。注意：已存在时绝不能加 --force，会清空 AVD 数据
$avdHome = if ($env:ANDROID_AVD_HOME) { $env:ANDROID_AVD_HOME } else { Join-Path $env:USERPROFILE '.android\avd' }
$avdDir = Join-Path $avdHome "$Avd.avd"
if (-not (Test-Path $avdDir)) {
    Write-Host "创建 AVD $Avd ..." -ForegroundColor Cyan
    'no' | & (Join-Path $sdk 'cmdline-tools\latest\bin\avdmanager.bat') create avd `
        -n $Avd -k 'system-images;android-35;google_apis;x86_64' -d pixel_6 | Out-Null
}

Write-Host "启动模拟器（窗口模式）..." -ForegroundColor Cyan
Start-Process -FilePath $emulator -ArgumentList @(
    '-avd', $Avd,
    '-gpu', 'auto',
    '-no-snapshot-load',
    '-no-boot-anim',
    '-memory', '2048',
    '-no-metrics'
) -WorkingDirectory (Join-Path $sdk 'emulator') | Out-Null

Write-Host "等待设备启动 ..." -ForegroundColor Cyan
& $adb wait-for-device | Out-Null
$deadline = (Get-Date).AddMinutes(5)
while ((Get-Date) -lt $deadline) {
    $boot = (& $adb shell getprop sys.boot_completed 2>$null | Out-String).Trim()
    if ($boot -eq '1') { break }
    Start-Sleep -Seconds 2
}
if ($boot -ne '1') { throw '模拟器启动超时。' }

if (-not $NoInstall) {
    $apkPath = if ($Apk) { $Apk } else { Join-Path $root 'dist\chat-demo-mobile-release.apk' }
    if (-not (Test-Path $apkPath)) { throw "找不到 APK：$apkPath" }
    Write-Host "安装 $apkPath ..." -ForegroundColor Cyan
    & $adb install -r $apkPath
    & $adb shell am start -n com.chatdemo.mobile/.MainActivity | Out-Null
}

Write-Host ""
Write-Host "已就绪：在模拟器窗口里用鼠标操作。" -ForegroundColor Green
Write-Host "  鼠标点击 = 手指点击；拖动 = 滑动；滚轮 = 滚动"
Write-Host "  右侧工具栏：◁ 返回、○ 主页、□ 最近任务、⟳ 旋转"
Write-Host "  关闭模拟器：直接关窗口，或 adb emu kill"