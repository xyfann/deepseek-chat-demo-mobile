#requires -Version 5.1
<#
  同步上游 deepseek-ai/chat-demo 的更新。

  背景：web/ 是 chat-demo 的 fork，其中若干文件被我们改过（安全桥、中文默认、长会话窗口化等）。
  直接 merge 会因为目录结构不同而冲突，所以这里按"文件级三方对比"处理：

    - 上游新增/未改动的文件  → 直接覆盖到 web/
    - 我们改过的文件        → 不覆盖，列出上游版本供手动合并
    - 上游删除的文件        → 只提示，不自动删

  用法：
    .\sync-upstream.ps1 -DryRun      # 只看会变什么（推荐先跑）
    .\sync-upstream.ps1              # 应用更新
    .\sync-upstream.ps1 -Ref v0.1.4  # 指定上游 tag/分支

  跑完记得：改版本号 → .\build.ps1 → 提交 → 发 release。
#>
[CmdletBinding()]
param(
    [string]$Ref = 'main',
    [switch]$DryRun,
    [switch]$SkipChecks
)

$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot
$webDir = Join-Path $root 'web'
$workDir = Join-Path $root '.upstream'
$zipPath = Join-Path $workDir 'upstream.zip'
$extractDir = Join-Path $workDir 'src'

# 我们改过的文件：上游有变化时不要自动覆盖，必须人工合并
$customized = @(
    'src/main.tsx',
    'src/index.html',
    'src/icon.svg',
    'src/app/App.tsx',
    'src/app/theme.ts',
    'src/components/messages/MessageList.tsx',
    'src/components/messages/MessageList.module.css',
    'src/components/settings/ApiKeyField.tsx',
    'src/components/settings/SettingsDialog.tsx',
    'src/components/settings/settingsDialogState.ts',
    'src/components/base/icons.tsx',
    'src/i18n/zh.ts',
    'src/i18n/en.ts',
    'src/services/settings.ts',
    'src/services/nativeShell.ts',
    'src/services/updates.ts',
    'src/services/api/errors.ts',
    'src/services/chat/drafts.ts',
    'src/services/chat/store.ts',
    'src/utils/format.ts',
    'rspack.config.ts',
    'package.json'
)

function Get-NormalizedHash([string]$path) {
    if (-not (Test-Path $path)) { return '' }
    # 统一按 LF 比较：仓库在 Windows 上可能是 CRLF 工作区，直接比字节会全部误报为"有变化"
    $text = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($text)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([System.BitConverter]::ToString($sha.ComputeHash($bytes)) -replace '-', '')
    } finally {
        $sha.Dispose()
    }
}

function Copy-AsLf([string]$source, [string]$target) {
    $text = [System.IO.File]::ReadAllText($source, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
    New-Item -ItemType Directory -Force -Path (Split-Path $target) | Out-Null
    [System.IO.File]::WriteAllText($target, $text, (New-Object System.Text.UTF8Encoding($false)))
}

$upstreamRoot = $null
# 我们有意不引入的上游文件（用 npm 而不是 pnpm；不使用 oxfmt）
$ignored = @('.oxfmtrc.json', 'pnpm-lock.yaml', 'pnpm-workspace.yaml')

New-Item -ItemType Directory -Force -Path $workDir | Out-Null
if (Test-Path $extractDir) { Remove-Item -Recurse -Force $extractDir }
if (Test-Path $zipPath) { Remove-Item -Force $zipPath }

$url = "https://github.com/deepseek-ai/chat-demo/archive/refs/heads/$Ref.zip"
Write-Host "下载上游 $Ref ..." -ForegroundColor Cyan
try {
    Invoke-WebRequest -Uri $url -OutFile $zipPath -UseBasicParsing -TimeoutSec 120
} catch {
    # tag 形式
    $url = "https://github.com/deepseek-ai/chat-demo/archive/refs/tags/$Ref.zip"
    Write-Host "分支不存在，尝试 tag：$url" -ForegroundColor Yellow
    Invoke-WebRequest -Uri $url -OutFile $zipPath -UseBasicParsing -TimeoutSec 120
}
Expand-Archive -Path $zipPath -DestinationPath $extractDir -Force

$upstreamRoot = Get-ChildItem $extractDir -Directory | Select-Object -First 1
if (-not $upstreamRoot) { throw '解压失败' }
Write-Host "上游快照：$($upstreamRoot.FullName)" -ForegroundColor DarkGray

$added = @(); $updated = @(); $conflicts = @(); $removed = @()

# 上游 -> 本地
Get-ChildItem $upstreamRoot.FullName -Recurse -File | ForEach-Object {
    $relative = $_.FullName.Substring($upstreamRoot.FullName.Length + 1).Replace('\', '/')
    if ($relative -match '^(\.github/|node_modules/)') { return }
    if ($ignored -contains $relative) { return }
    $target = Join-Path $webDir $relative
    if (-not (Test-Path $target)) {
        $added += $relative
        if (-not $DryRun) {
            New-Item -ItemType Directory -Force -Path (Split-Path $target) | Out-Null
            Copy-AsLf $_.FullName $target
        }
    } elseif ((Get-NormalizedHash $_.FullName) -ne (Get-NormalizedHash $target)) {
        if ($customized -contains $relative) {
            $conflicts += $relative
        } else {
            $updated += $relative
            if (-not $DryRun) { Copy-AsLf $_.FullName $target }
        }
    }
}

# 本地有、上游没有的源文件（我们新增的或上游删掉的）
Get-ChildItem $webDir -Recurse -File | Where-Object { $_.FullName -notmatch '\\(node_modules|dist)\\' } | ForEach-Object {
    $relative = $_.FullName.Substring($webDir.Length + 1).Replace('\', '/')
    $upstreamFile = Join-Path $upstreamRoot.FullName $relative
    if (-not (Test-Path $upstreamFile)) {
        if ($relative -match '^src/') { $removed += $relative }
    }
}

Write-Host ''
Write-Host '================ 上游同步报告 ================' -ForegroundColor Cyan
Write-Host ("新增文件：{0}" -f $added.Count) -ForegroundColor Green
$added | ForEach-Object { "   + $_" }
Write-Host ("可直接更新：{0}" -f $updated.Count) -ForegroundColor Green
$updated | ForEach-Object { "   ~ $_" }
Write-Host ("需要手动合并：{0}" -f $conflicts.Count) -ForegroundColor Yellow
$conflicts | ForEach-Object { "   ! $_" }
Write-Host ("本地独有（我们新增/上游删除）：{0}" -f $removed.Count) -ForegroundColor DarkGray
$removed | ForEach-Object { "   ? $_" }

if ($conflicts.Count -gt 0) {
    Write-Host ''
    Write-Host '手动合并方法：上游版本已解压在 .upstream/src/ 下，逐个对比：' -ForegroundColor Yellow
    $conflicts | Select-Object -First 3 | ForEach-Object {
        Write-Host ("   git diff --no-index web/{0} `"$($upstreamRoot.FullName)\{0}`"" -f $_)
    }
}

if ($DryRun) {
    Write-Host ''
    Write-Host '（DryRun：未写入任何文件）' -ForegroundColor DarkGray
    return
}

if (-not $SkipChecks) {
    Write-Host ''
    Write-Host '类型检查 + 构建 ...' -ForegroundColor Cyan
    Push-Location $webDir
    try {
        npm run type
        if ($LASTEXITCODE -ne 0) { Write-Host '类型检查失败，请修复后再发布' -ForegroundColor Red }
        $env:NODE_ENV = 'production'
        npm run build
        if ($LASTEXITCODE -ne 0) { Write-Host '构建失败，请修复后再发布' -ForegroundColor Red }
    } finally {
        Pop-Location
    }
}

Write-Host ''
Write-Host '下一步：改版本号 → .\build.ps1 → git commit → gh release create' -ForegroundColor Cyan