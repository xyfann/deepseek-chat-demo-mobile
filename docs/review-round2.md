# 第二轮复查：稳定性、性能、数据与清理

> 对象：`DeepSeek chat-demo-mobile App`（release APK，Android 15 / API 35 模拟器实测）
> 方法：源码逐文件复查 + 模拟器实机测试（CDP 驱动 WebView、logcat、`dumpsys`、`du`、IndexedDB 直读）。
> 本文档中的数字都来自实测，命令见文末附录。

---

## 1. 结论摘要

| 关注点 | 结论 | 等级 |
|---|---|---|
| 安卓适配 | API 35 边到边、键盘、旋转、返回键、深浅色、字体缩放均正常；**键盘遮挡输入框已修复** | ✅ |
| 卡住/卡顿对系统的影响 | 主线程不再做 Keystore 与缓存扫描；长会话渲染被窗口化；渲染进程崩溃可自愈且不会无限重建 | ✅ |
| 鲁棒性 | 渲染进程崩溃恢复、崩溃循环保护、文件选择/权限回调清理、缓存清理竞态修复 | ✅ |
| 上下文容量 | **存在硬上限**（服务端模型窗口），客户端不做裁剪；超限现在有明确中文提示，但历史不会自动压缩 | ⚠️ 已提示，未自动处理 |
| 长时间后丢数据 | 会话/附件在 IndexedDB，被回收后不丢；**草稿原来只在内存，已改为本地持久化**；流式中的半截回答仍可能丢最后几秒内容 | ⚠️ 部分改善 |
| 能否清缓存 | 新增「清除缓存」，实测可释放 4.0 MB 并显示结果 | ✅ |
| 清数据是否有残留 | 删除所有对话后 IndexedDB 归零、localStorage 无残留、缓存可清；**服务端已上传文件不会删**（见 §6） | ⚠️ 本地干净，云端有残留 |

---

## 2. 修复清单

### P0：会导致明显故障的问题

| # | 问题 | 根因 | 修复 |
|---|---|---|---|
| 1 | **键盘弹出时输入框被完全遮住** | 给 `WebView` 设 `padding` 不会缩小网页视口（WebView 只按 View 尺寸布局，忽略 padding） | 改为给容器 `FrameLayout` 设 padding，WebView 实际变矮 → `visualViewport` 同步缩小（`MainActivity.applyEdgeToEdge`） |
| 2 | **渲染进程崩溃后白屏/整个 App 被杀** | 未实现 `onRenderProcessGone`；默认行为是让宿主一起结束 | 实现回调：摘掉死 WebView → `recreate()`；实测 1 次崩溃后 8 秒内恢复可用界面，草稿与会话都在 |
| 3 | **反复崩溃会变成"重建→再崩溃"死循环** | `recreate()` 无条件执行 | 3 秒去重 + 60 秒内第 3 次崩溃则 `finish()`，实测第 3 次崩溃后回到桌面而不是循环 |
| 4 | 崩溃重建后状态栏一条蓝带 | Activity 重建瞬间露出 `windowBackground`（启动图蓝色） | `applyChrome` 同时设置窗口背景为画布色 |
| 5 | **草稿只在内存**，安卓进程一被回收就没了 | `drafts.ts` 明确注释"只保存在本次页面的内存中" | 草稿文本落 `localStorage`（400ms 防抖 + `pagehide`/`visibilitychange` 立即落盘），单条 20k 字符、最多 30 条；附件仍只在内存（`File` 无法序列化） |
| 6 | **没有清除缓存入口**，Chromium 的 4 MB 指标缓冲 + HTTP 缓存永久累积 | 壳只实现了安全相关能力 | 新增桥方法 `cacheSize`/`clearCache` + 设置「清除缓存」行：清 `cache/`、WebView HTTP/Code/GPU 缓存、`BrowserMetrics-spare.pma`；实测 `4.0 MB → 0 B` |
| 7 | 上下文超限只显示服务端英文原文 | `classifyStatus` 没有此类分支 | 新增 `isContextOverflow()`（400 且命中 context length / too many tokens 等），映射为中文提示"超出上下文上限，请开启新对话" |
| 8 | **长会话首屏一次性渲染全部消息**，几百轮时主线程卡数秒 | `MessageList` 直接 `messages.map()` | 窗口化：只挂载最近 60 条，顶部"显示更早的 N 条"按批展开并补偿滚动位置；实测 200 条消息首屏只渲染 30 个代码块 |

### P1：潜在卡顿/泄漏

| # | 问题 | 修复 |
|---|---|---|
| 9 | Keystore 加解密跑在主线程（首次生成密钥几十毫秒） | 桥调用改到单线程 `ExecutorService`，回包再切回主线程 |
| 10 | 清除缓存的"释放量"统计跑在清理之前，永远报 0 | 清理完成后在后台线程重新统计，再回包；RPC 超时从 3s 提到 15s |
| 11 | Activity 销毁时文件选择回调 / 麦克风权限请求未收尾 | `onDestroy` 里 `onReceiveValue(null)` / `deny()`，并 `shutdown()` 线程池 |
| 12 | 每次 `onPageFinished` 都 `postDelayed(hideSplash)` | 加 `splashHidden` 幂等保护 |

---

## 3. 实测证据

### 3.1 键盘（修复前 / 后）

| | 视口高度（CSS px） | 输入框位置 |
|---|---|---|
| 修复前，键盘弹出 | 915（不变） | 被键盘覆盖 |
| 修复后，键盘弹出 | 842 → **530**（缩小 312px ≈ 键盘高度） | 移到键盘上方，完整可见 |

截图：`docs/screenshot-keyboard.png`

### 3.2 渲染进程崩溃

```
E chromium: Renderer process (6129) crash detected (code 5)
W ChatDemoShell: WebView renderer gone (crashed=true), recreating UI
→ 8 秒后界面恢复（截图 docs/screenshot-after-crash.png），草稿与会话完好
第 3 次崩溃 → E ChatDemoShell: renderer crashed repeatedly, closing → 回到桌面
```

### 3.3 删除所有对话后的残留（含 400KB 附件会话）

| 指标 | 删除前 | 删除后 |
|---|---|---|
| `sessions` / `sessionSummaries` / `files` / 暂存表 | 1 / 1 / 1 / 0 | **0 / 0 / 0 / 0** |
| `localStorage` 键 | 草稿 1 个 | **0 个** |
| `navigator.storage.estimate().usage` | 416,572 B | **9,388 B** |
| `cache/` | 252 KB | 可清至 8 KB |

> 说明：删除后仍有约 9 KB 的 origin 占用，是 IndexedDB/LevelDB 的空壳与索引结构，不含任何会话内容。

### 3.4 缓存清理

```
before  = 24,714 B      （cache 目录，指标文件当时未重建）
加载 4 张外网图后 = 4,219,090 B（Chromium 预分配的 BrowserMetrics ≈ 4 MB + HTTP 缓存）
clearCache → cleared = 4,219,090 B
after   = 0 B
```
UI 显示："Web cache and temporary files, 4.0 MB" → 点击 Clear → "Cleared 4.0 MB"。

### 3.5 长会话（200 条消息 / 100 个代码块）

| 指标 | 实测 |
|---|---|
| 首屏渲染 | 1,214 ms（含 30 帧等待），最长大任务 654 ms，只挂载 30 个代码块 |
| 逐次展开 | 30→60：416 ms；60→90：495 ms；90→100：313 ms |
| 若不窗口化 | 一次性挂载 100 个代码块，按每次 400+ ms 估算约 3–4 秒主线程阻塞 |

> 以上均是在**纯软件渲染**的模拟器上；真机通常快 3–5 倍。

### 3.6 其他

| 场景 | 结果 |
|---|---|
| 旋转到横屏 | WebView 未重建，会话与滚动位置保留，自动切到桌面布局 |
| 返回键（键盘打开） | 先收键盘（系统处理） |
| 返回键（根页面） | 退出到桌面，进程保留（再次打开秒开） |
| 强杀进程后重启 | 会话从 IndexedDB 恢复；草稿从 localStorage 恢复（实测 225 字符完整回来） |
| 渲染崩溃后数据 | 会话、草稿、localStorage 全部完好 |

---

## 4. 上下文容量：会发生什么

**现状**：`toRequestMessages()` 把当前分支**全部历史**塞进请求，不做 token 计数、不裁剪、不摘要。

- 模型窗口是硬上限。超出后服务端返回 400（文案含 context length / too many tokens 等）。
- 修复前：界面显示服务端英文原文，用户不知道该怎么办。
- 修复后：显示"这段对话已超出模型的上下文上限，请开启新对话继续（可先导出历史对话）"，重试不会发生。
- **没有做自动裁剪**，这是有意的：静默丢弃最早几轮会改变回答依据，对长文档分析类会话是更坏的体验。需要的话应做成"用户可见的压缩/摘要"。

**建议的使用方式**：一个会话专注一个任务；超长任务用"导出历史 + 开新会话"；附件很多时注意图片也占 token。

---

## 5. 长时间运行会不会丢数据

| 时间点 | 落盘内容 | 进程被杀后损失 |
|---|---|---|
| 发送消息时 | 用户消息 + 空的助手占位（`pending`） | 无 |
| 流式生成中 | **不落盘**（内存按 rAF 合并） | 本轮已显示的部分回答（回前台可"继续生成"） |
| 生成结束 / 停止 / 出错 | 完整回复 | 无 |
| 切后台 / 页面隐藏 / 关闭 | flush 当前流 + 落盘 | 无 |
| 输入框打字 | 400ms 防抖后写 localStorage | 最多最后 0.4s 的输入 |
| 打开会话时 | 发现 `pending`/`streaming` 残留 → 标记为"已停止"并落盘 | 不会卡在"生成中" |

> 注意：`force-stop` 发生在写入后 1 秒内时，localStorage 可能还没刷到 LevelDB，最后几百毫秒的输入仍可能丢（实测复现过一次，正常切后台不会）。这是浏览器存储的固有行为，可接受。

---

## 6. 残留审计：到底"拉"了多少"屎"

| 位置 | 内容 | 是否用户数据 | 怎么清 |
|---|---|---|---|
| `app_webview/Default/IndexedDB/...` | 会话、附件 Blob | ✅ 是 | 设置 → 删除所有对话（实测归零） |
| `app_webview/Default/Local Storage` | 主题/语言/草稿文本 | ✅ 是 | 删除所有对话清草稿；设置本身保留（有意） |
| `shared_prefs/shell_secure.xml` | **API Key 密文** | ✅ 是（密文） | 设置 → 更换/清除 Key |
| `cache/WebView/...` | HTTP 缓存、Crashpad | ❌ 否 | 设置 → 清除缓存 |
| `app_webview/BrowserMetrics-spare.pma` | Chromium 预分配指标缓冲（4 MB） | ❌ 否 | 设置 → 清除缓存 |
| `app_webview/Default/{WebStorage,Session Storage,Web Data,shared_proto_db}` | 结构文件（空库/元数据，约 600 KB） | ❌ 否 | 只能系统"清除存储" |
| `code_cache/`、`app_textures/` | JIT / 纹理 | ❌ 否 | 系统托管 |
| **DeepSeek Files API 上的附件** | 上传过的图片/文档 | ✅ 服务端数据 | **App 内不会删（见下）** |

### 服务端文件不会被删除（已知限制）

chat-demo 的 `deleteFile()`（`DELETE /anthropic/v1/files/{id}`）是**死代码**，从未被调用；删除会话只删本地副本。
后果：Files API 的「文件数上限」和「存储配额」只增不减，长期使用会在服务端积累垃圾。

- 这是上游设计（注释写明"远端文件不删：导入/编辑/重新生成都会复用同一个附件，不维护引用计数"）。
- 要修需要遍历会话里所有 `serverId` 去重后逐个 DELETE，并处理限流与失败重试；建议做成独立的"清理云端附件"动作，而不是塞进"删除所有对话"。
- 当前 App 内的提示语只说了本地会删除，没有误导用户以为云端也删了。

---

## 7. 对系统的干扰

| 维度 | 现状 |
|---|---|
| 后台常驻 | 无 Service、无 JobScheduler、无唤醒锁、无定时器；切后台 `webView.onPause()` |
| CPU | 只在前后台可见时跑；Mermaid 渲染串行且只渲染可见内容 |
| 内存 | 单个 WebView + 最多 5 个会话的 JS 对象缓存；DOM 被窗口化限制在 60 条消息 |
| 崩溃循环 | 有保护：60 秒内 3 次崩溃直接退出，不会一直重启拖垮系统 |
| 权限 | 仅联网 + 麦克风（按需申请），无存储/定位/通讯录 |
| ANR 风险 | 主线程已无加密/磁盘扫描；剩余风险是超长 Markdown/代码高亮/大图 Mermaid 仍在前端主线程渲染（流式有自适应节流，单张超大图仍可能卡几百毫秒） |

---

## 8. 仍需产品决策 / 未做

1. **上下文压缩**：自动摘要 or 用户手动"压缩历史"？目前只提示。
2. **云端附件清理**：是否提供"删除服务端已上传文件"动作（有配额风险与网络成本）。
3. **消息虚拟化**：现在是"窗口 60 条 + 手动展开"，不是真正的列表虚拟化；极长会话展开到几百条时仍会变慢。
4. **后台续写**：仍无前台服务，切后台长回答可能被系统挂起。
5. **API 26–29 未实机验证**：代码里对 <30 走"系统栏自适应"分支，逻辑简单但没跑过老系统。
6. **证书固定**：只依赖系统 CA，未做 pinning。

---

## 附录：复现命令

```powershell
# 构建
.\build.ps1                       # release
.\build.ps1 -Variant debug        # 可被 CDP 调试

# 安装 + 附加 CDP（debug 包）
adb install -r dist\chat-demo-mobile-debug.apk
adb shell am start -n com.chatdemo.mobile.debug/com.chatdemo.mobile.MainActivity
$pid = adb shell pidof com.chatdemo.mobile.debug
adb forward tcp:9222 localabstract:webview_devtools_remote_$pid

# storage / 残留
node device-eval.cjs snippets/inspect-db.js
adb shell run-as com.chatdemo.mobile.debug du -sk /data/data/com.chatdemo.mobile.debug/*

# 键盘
node device-tap.cjs 206 614
adb shell dumpsys input_method | findstr mInputShown

# 渲染进程崩溃
node device-cmd.cjs Page.crash
adb logcat -d | findstr ChatDemoShell

# 长会话
node device-eval.cjs snippets/seed200.js
node device-eval.cjs snippets/measure-open.js
```
---

## 9. 第三轮补充：屏幕适配、语言与本地试用

### 9.1 屏幕适配矩阵

用 db shell wm size / wm density 模拟不同机型（同一套 APK，无单独资源）：

| 宽度 | 分辨率 / 密度 | 布局 | 横向溢出 |
|---|---|---|---|
| 320 dp | 720×1280 / 360 | 手机单栏，深度思考/智能搜索折叠为纯图标 | 0 px |
| 360 dp | 1080×1920 / 480 | 手机单栏 | 0 px |
| 411 dp | 1080×2400 / 420 | 手机单栏（默认） | 0 px |
| 673 dp | 1768×2208 / 420 | 仍单栏（断点在 768） | 0 px |
| 800 dp | 1600×2560 / 320 | 桌面双栏：侧边栏 + 会话区 | 0 px |

结论：断点由 chat-demo 的 `min-width: 768px` 控制；窄屏把开关文案隐藏、只留图标，
没有出现裁切或横向滚动。截图见 `docs/screenshot-320dp.png` / `docs/screenshot-800dp.png`。

### 9.2 语言

默认语言改为**简体中文**（不再跟随系统语言），设置 → 通用设置 → 语言可切 English。
改动在 `web/src/services/settings.ts` 的 `initialLocale()`，已有用户保存的选择优先。

### 9.3 本地试用

`run-emulator.ps1` 启动带窗口的 AVD（鼠标=手指），并自动安装、打开 release APK。
注意：AVD 已存在时脚本不会重建，聊天记录保留。

---

## 10. 启动耗时诊断（第四轮）

### 10.1 现象与结论

"PC 上启动很卡、黑屏好几秒"分两段：

1. **模拟器冷启动 Android**：窗口黑屏 30–60 秒，这是虚拟机在引导系统，与 App 无关。
2. **App 冷启动**：从点图标到可见聊天界面，优化后中位 **1.6 s**（模拟器）。

### 10.2 实测时间线（release，logcat 时间戳）

| 阶段 | 耗时 |
|---|---|
| Activity START → WebView 创建完成、发出 loadUrl | 650–760 ms |
| loadUrl → 首帧（启动图出现） | 约 1.0 s（含 WebView 初始化） |
| 首帧 → 网页可交互（启动图淡出） | +0.6–0.9 s |
| **点图标 → 可用界面（合计）** | **1.6 s（中位，3 次）** |

基线对比：同一台模拟器上**系统「设置」冷启动首帧 1.24 s** —— 说明这台模拟器本身就慢，
我们的 App 首帧（0.95–1.1 s）比系统应用还快一点。

### 10.3 找到并修掉的"空转"

main.tsx 在启动时无条件 ensureKatex()，会立刻加载 KaTeX 的 JS（约 55 KB）与样式，
而聊天首屏根本用不到公式。KaTeX 组件本身支持按需异步加载，所以这属于纯浪费。

移除后冷启动到可用界面 **2.9 s → 1.6 s**（模拟器实测，提升约 44%）。
首个含公式的回答会多花几十毫秒按需加载，之后缓存复用。

其它检查：

- 空闲 CPU：	op 采样 com.chatdemo.mobile 为 **0.0%**，无轮询、无定时器空转
- 无前台服务/唤醒锁，切后台 webView.onPause()
- 启动图有 8 s 兜底，不会永久停留

### 10.4 真机会是什么样

模拟器是软件渲染 + 虚拟化开销，WebView 初始化和 JS 解析通常比真机慢 3–5 倍。
按同比例推算，中端手机冷启动约 **0.6–1.0 s**；热启动（进程存活）几乎是瞬间
（实测 HOT 启动直接 bringToFront，无重建）。
