# DS鱼聊

> **非官方客户端**：本项目由个人开发，与 DeepSeek（深度求索）**没有任何官方关系**，
> 未获其授权或背书。API Key 由使用者自备，费用由使用者自己的 DeepSeek 账户承担。

把 [deepseek-ai/chat-demo](https://github.com/deepseek-ai/chat-demo)（MIT）打包成安卓 App 的**极简原生壳**：
一个 `WebView` + 一条按 origin 锁定的 JS 桥 + Android Keystore 存 API Key。

| 项目 | 值 |
|---|---|
| 应用名（中文） | **DS鱼聊** |
| 应用名（英文/工程） | chat-demo-mobile（包名 `com.dswhale.chat`，仓库名保持英文） |
| 版本 | 1.2.1（versionCode 6） |
| 语言 | **默认简体中文**，设置里可切 English |
| 屏幕 | 320–800 dp 实测（见 §5），≥768 dp 自动双栏 |
| 形态 | 纯本地静态资源（无自有后端），直连 `https://api.deepseek.com` |
| 图标 | 蓝底白鲸：AI 生成草图（Seedream）→ 前景位图 + 主题图标矢量化 |

## 下载

- 最新 APK：<https://github.com/xyfann/deepseek-chat-demo-mobile/releases/latest>
- 手机安装后先进「设置」填自己的 API Key（加密保存在系统密钥库）
- 需要「安装未知应用」权限；升级覆盖安装即可，聊天记录保留
- 换版本：设置 → **关于 → 检查更新**，会直接读 GitHub Releases 比较版本

```
deepseek-chat-demo-mobile/
├── web/              # chat-demo 的 fork（改动集中见「与上游的差异」）
├── android/          # 原生壳：1 个 Activity + 2 个辅助类 + 资源（Java 约 860 行）
├── build.ps1         # 一条命令：web 构建 → 同步 assets → 签名 → APK
├── run-emulator.ps1  # 启动带窗口的模拟器，用鼠标操作
├── sync-upstream.ps1 # 跟进上游 chat-demo 的更新
├── docs/             # 实拍截图与复查报告
└── dist/             # 产物 APK
```

| 启动图 | 首次引导（无 Key） | 欢迎页（Key 已存） |
|---|---|---|
| <img src="docs/screenshot-splash.png" width="220" /> | <img src="docs/screenshot-settings.png" width="220" /> | <img src="docs/screenshot-welcome.png" width="220" /> |

---

## 1. 构建

前置：Node 22+、JDK 17、Android SDK（`platforms;android-35`、`build-tools;35.0.0`）、Gradle 8.9。

```powershell
.\build.ps1                 # release APK（默认，推荐）
.\build.ps1 -Variant debug  # 调试 APK
.\build.ps1 -SkipWebBuild   # 只重打包原生层
```

SDK / Gradle 位置可用 `-AndroidSdk` / `-Gradle` 指定，或设 `ANDROID_HOME`；本机默认回退到
`S:\DSH-Workbox\.android-sdk` 与 `S:\DSH-Workbox\.gradle-dist\gradle-8.9`。

首次构建会生成 `android/keystore/sideload.jks` 与 `android/keystore.properties`（随机密码）。
**这两个文件务必自行备份**：丢了就无法覆盖安装升级，只能卸载重装（聊天记录会丢）。

产物：`dist/chat-demo-mobile-release.apk`（安装：`adb install -r dist/chat-demo-mobile-release.apk`）。

### 在 PC 上用鼠标试用（模拟器窗口）

不想装到真机时，可以直接在 PC 上开一个带窗口的模拟器，用鼠标当手指：

```powershell
.\run-emulator.ps1            # 启动模拟器（窗口模式）+ 安装并打开 release APK
.\run-emulator.ps1 -NoInstall # 只开模拟器
```

- 鼠标点击 = 手指点击，拖动 = 滑动，滚轮 = 滚动
- 窗口右侧工具栏：◁ 返回、○ 主页、□ 最近任务、⟳ 旋转
- 中文输入：模拟器内的 Gboard 只有英文键盘，最省事的做法是**在 PC 上复制、在模拟器里 Ctrl+V 粘贴**；或者先用 `adb shell input text` 输 ASCII
- 关闭：直接关窗口，或 `adb emu kill`
- AVD 名为 `dsh`（API 35 / x86_64 / Pixel 6），首次运行 `run-emulator.ps1` 会自动创建；**已存在时不会重建**，聊天记录会保留

---

## 2. 跟进上游 chat-demo 的更新

上游仓库有新提交时，用脚本做**文件级同步**（我们的代码在 `web/` 子目录，直接 `git merge` 会因目录不同而冲突）：

```powershell
.\sync-upstream.ps1 -DryRun   # 先看会改什么，不写任何文件
.\sync-upstream.ps1           # 应用更新，并自动跑 tsc + build
```

规则：

| 情况 | 处理 |
|---|---|
| 上游新增文件 / 我们没改过的文件 | 直接覆盖为上游版本（统一按 LF 写入） |
| 我们改过的 19 个文件（桥接、默认中文、长会话、设置页等） | **不覆盖**，列出上游版本路径，人工合并 |
| 上游删掉了的文件 | 只提示，不自动删 |

手动合并时的对照命令（脚本会在输出里直接打印）：

```powershell
git diff --no-index web/src/app/App.tsx .upstream/src/chat-demo-main/src/app/App.tsx
```

合并完的发布流程：改 `android/app/build.gradle.kts` 的 `versionCode/versionName` → `.\build.ps1` →
`git commit` → `gh release create`。App 内「关于 → 检查更新」会自动读到新版本。

> 脚本用 **规范化后的内容（CRLF→LF）** 比较，避免 Windows 工作区把 148 个文件全部误报为"已修改"。

---

## 3. API Key 安全模型

### 2.1 数据流

```
用户输入 Key
   → GET /models 校验（不产生费用）
   → 桥：setApiKey
   → Android Keystore 生成 AES-256 密钥（不可导出）
   → AES/GCM 加密（随机 IV）→ 私有 SharedPreferences
   → 网页侧只保留内存副本，localStorage 不留痕
```

启动时反向：`getApiKey` → 解密 → 交还网页内存。解密失败（换机、系统清密钥、密文损坏）
一律丢弃密文要求重输，**绝不回退到明文**。

### 2.2 威胁模型

| 威胁 | 处置 | 残余风险 |
|---|---|---|
| 反编译 APK 拿到 Key | Key 从不进 APK / assets；只有用户运行时输入 | 无 |
| 设备落盘读到明文 | Keystore 加密 + 网页不写 localStorage + 启动时清除旧版明文键 | root 后内存 dump 无法防（任何客户端同理） |
| 云备份 / 换机同步泄漏 | `allowBackup=false` + `dataExtractionRules` 排除全部域 | 无 |
| XSS 把 Key 发到第三方 | CSP：`script-src 'self'`、`connect-src` 仅 `api.deepseek.com`；只加载本地资产 | 依赖 Markdown/Mermaid/KaTeX 无脚本执行漏洞 |
| 恶意页面接管 WebView | 只允许本 App origin 在 WebView 内导航；外链一律交系统浏览器；拒绝 `file:`/`content:`/`intent:`/`javascript:` | 无 |
| 桥被非本页调用 | `addWebMessageListener` 显式限定 `https://appassets.androidplatform.net` | WebView < 82 回退到同步接口（无 origin 校验，但页面同样只可能是本地资产） |
| 中间人 | 仅 https，`usesCleartextTraffic=false`，系统 CA 校验 | 未做证书固定（可后续加） |
| 调试接口泄露 | release 关闭 `WebContentsDebuggingEnabled` | 无 |
| 第三方 SDK 上报 | 零广告/统计 SDK；唯一依赖 `androidx.webkit` | 无 |
| 截屏 / 最近任务 | 设置页 Key 固定长度掩码（不暴露长度） | 未加 `FLAG_SECURE`；需要可自行开启 |

### 2.3 权限

只申请 `INTERNET`、`RECORD_AUDIO`、`MODIFY_AUDIO_SETTINGS`。没有存储、摄像头、定位、通讯录权限。
录音权限在首次使用语音输入时申请，且原生侧只放行 `RESOURCE_AUDIO_CAPTURE`，其余（摄像头等）一律拒绝。

---

## 4. 流畅度

| 手段 | 效果 |
|---|---|
| 单 Activity + 完整 `configChanges` | 旋转、深浅色、字体缩放、键盘都不重建 WebView，不重载页面 |
| 三级启动图（系统 splash → 原生 overlay → `ready` 后 180ms 淡出） | 无白屏；JS 异常时 8s 兜底 |
| 静态资源走 `WebViewAssetLoader` | 本地读取，零网络往返；`publicPath: ''` 让异步 chunk 相对解析 |
| 主包 ~470KB，KaTeX/Mermaid 全部按需 chunk | 首屏只加载必要代码 |
| 关闭缩放、回弹、滚动条；`textZoom` 跟随系统字体 | 手势不抖动，符合原生观感 |
| 边到边 + insets 直接给 WebView 加 padding | 状态栏/手势条/键盘三处不重叠，不做运行时布局轮询 |
| 主题双向同步（网页 → 原生 `theme` 消息） | 状态栏图标与系统栏底色跟随应用内主题，不出现色差 |

---

## 5. 与上游 chat-demo 的差异（web/）

| 文件 | 改动 | 原因 |
|---|---|---|
| `src/services/nativeShell.ts` | 新增 | 桥接：消息通道 / 同步回退 / 缓存统计与清理 / 主题同步 / 版本号 |
| `src/services/updates.ts` | 新增 | 读取 GitHub Releases 最新版本并比较 |
| `src/services/settings.ts` | 默认中文；`apiKey` 走 Keystore | Key 不写 localStorage；新增 `hydrateApiKey()` |
| `src/services/chat/drafts.ts` | 草稿文本落 localStorage | 进程被回收不丢已输入文字 |
| `src/services/api/errors.ts` | 新增 `isContextOverflow()` | 上下文超限给出可执行提示 |
| `src/services/chat/store.ts` | 超限错误映射为中文提示 | 同上 |
| `src/components/messages/MessageList.tsx` + `.module.css` | 只挂载最近 60 条 + 「显示更早」 | 长会话首屏不卡 |
| `src/components/settings/SettingsDialog.tsx` | 清除缓存 / 关于 / 自定义模型（Key、Base URL、模型） | 可维护、可自查、可换端点 |
| `src/components/settings/ApiKeyField.tsx` | 固定长度掩码 + 保存反馈 + 确定按钮位置 | 不暴露长度、避免误触「上传」 |
| `src/components/settings/settingsDialogState.ts` | 增加「关于」分组 | 同上 |
| `src/components/base/icons.tsx` | 新增 `IconInfoOutline16` | 关于页图标 |
| `src/utils/format.ts` | 新增 `formatBytes()` | 缓存占用展示 |
| `src/app/App.tsx` | 启动 await `hydrateApiKey()`；注册 `__shellBack`；首屏 `notifyShellReady()` | 避免误判无 Key、返回键、收起启动图 |
| `src/app/theme.ts` | `applyTheme` 后 `notifyTheme()` | 状态栏跟随应用内主题 |
| `src/main.tsx` | 去掉启动时 KaTeX 预加载 | 冷启动 2.9s → 1.6s |
| `src/index.html` / `rspack.config.ts` | `viewport-fit`、CSP（含 `api.github.com`）、`publicPath: ''` | WebView 安全上下文与更新检查 |
| `src/icon.svg` | 换成蓝底白鲸 | 与新图标一致 |
| `src/i18n/{zh,en}.ts` | 新增文案（关于、更新、安全、缓存）、`appName` | 产品名与新能力 |
| `package.json` | 名称改为 `deepseek-chat-demo-mobile-web` | 与仓库区分 |

其余 150+ 文件与上游一致；`sync-upstream.ps1` 依靠这份清单区分"可直接覆盖"与"必须人工合并"。

---

## 6. 验证记录

**产物**：`dist/chat-demo-mobile-release.apk`，2.76 MB，SHA256 `AD86AD6C…3255ED4`（v1.2.1）。

第二轮复查（稳定性 / 性能 / 数据 / 清理）的完整结论、实测数字与复现命令见
[**docs/review-round2.md**](docs/review-round2.md)。

**静态校验**（aapt2 / apksigner）：

- `package com.dswhale.chat`、`versionName 1.1.0`、`minSdk 26`、`targetSdk 35`
- 权限恰好 3 个：`INTERNET`、`RECORD_AUDIO`、`MODIFY_AUDIO_SETTINGS`
- 启动 Activity `com.dswhale.chat.MainActivity`，label `DS鱼聊`
- 签名证书 `CN=chat-demo-mobile`（本地生成，非 debug key）
- APK 内**没有** `.jks` / `keystore.properties` / `local.properties`；`assets/www` 共 154 个文件

**Web 产物**（Chrome headless，13 项断言全过）：

- 两套桥通道（消息通道 / 同步回退）下都不写 `localStorage`
- 无 Key 时打开设置「数据管理」，有 Key 时进欢迎页
- `__shellBack` 只在本 App 内注册，能消费返回键关闭侧边抽屉
- `publicPath: ''` 下所有资源与异步 chunk 都落在 `/assets/www/static/…`
- CSP 生效，无控制台报错

**Android 15 模拟器**（API 35 / x86_64 / 1080×2400，软件渲染）：

- 冷启动 → 启动图 → 首次引导 / 欢迎页，无崩溃
- 用 CDP 直接驱动已安装 App 的 WebView，8 项断言全过：安全 origin、通道注入、
  `setApiKey`/`getApiKey` 往返（Keystore 加解密）、`clearApiKey`、`theme`、返回键处理器
- **磁盘取证**：`shared_prefs/shell_secure.xml` 里只有 Base64 密文（如
  `NlFW3KEwgtEdzvB5JXqmQNFhBuMKQcJSXvs9nCepSHUqCoVn2SDxvYCNEBOlSnb4`）；
  对 `/data/data/<pkg>/` 全目录（含 WebView 的 LevelDB）`grep` 明文 Key 无命中
- 强制停止后重启直接进欢迎页 → Key 从 Keystore 恢复成功

> 模拟器为纯软件渲染，首屏约 8–10 秒；实机为毫秒级，这个数字不代表真机体验。

**第二轮：稳定性与清理**（Android 15 模拟器，细节见 [docs/review-round2.md](docs/review-round2.md)）：

| 项 | 结果 |
|---|---|
| 键盘遮挡 | 已修：容器 padding 使视口 842 → 530 px，输入框完整可见（[截图](docs/screenshot-keyboard.png)） |
| 渲染进程崩溃 | 8 秒内自愈，数据完好（[截图](docs/screenshot-after-crash.png)）；60 秒内 3 次崩溃则退出，不循环 |
| 200 条消息会话 | 首屏 1.2 s、只挂载 30 个代码块；分批展开 416/495/313 ms（[截图](docs/screenshot-long-session.png)） |
| 删除所有对话 | IndexedDB 5 张表全 0、localStorage 无残留、origin 占用 416 KB → 9 KB |
| 清除缓存 | 4.0 MB → 0 B，界面回显 "Cleared 4.0 MB"（[截图](docs/screenshot-cache.png)） |
| 草稿持久化 | 强杀进程后重启，225 字符草稿完整恢复 |
| 旋转 / 返回键 / 强杀重启 | 均正常，WebView 不重建、会话不丢 |

**屏幕适配矩阵**（`wm size` / `wm density` 切换，检查横向溢出与布局切换）：

| 宽度 | 分辨率 / 密度 | 布局 | 横向溢出 |
|---|---|---|---|
| 320 dp | 720×1280 / 360 | 手机单栏，开关折叠为纯图标 | 0 px |
| 360 dp | 1080×1920 / 480 | 手机单栏 | 0 px |
| 411 dp | 1080×2400 / 420 | 手机单栏（默认尺寸） | 0 px |
| 673 dp | 1768×2208 / 420 | 仍是单栏（未到 768 断点） | 0 px |
| 800 dp | 1600×2560 / 320 | 桌面双栏：侧边栏 + 会话区 | 0 px |

截图：`docs/screenshot-320dp.png`、`docs/screenshot-800dp.png`。

## 7. 已知限制

1. **后台会被冻结**：没有前台服务，App 切到后台后 WebView 的 SSE 可能被系统挂起，长回答会中断
   （回前台后 chat-demo 会标记为中断，可「继续生成」）。需要后台续写应加 `dataSync` 前台服务。
2. **无通知**：回答完成时不发通知。
3. **上下文有硬上限**：客户端不裁剪历史，超过模型窗口时服务端报错；已换成中文提示并引导开新对话，
   但不会自动摘要/压缩。
4. **云端附件不会删除**：删除会话只删本地副本，Files API 上已上传的文件会一直占配额
   （上游 `deleteFile()` 是死代码，没有引用计数）。
5. **流式中的半截回答可能丢**：生成过程不落盘，进程在生成中被杀只会保留最后一次落盘内容。
6. **长会话只是窗口化**，不是完整虚拟化；展开到几百条后滚动仍会变慢。
7. **API 26–29 未实机验证**：只跑了 API 35；老系统走"系统栏自适应"分支，逻辑简单但未实测。
8. **BYO Key 模式**：没有账号体系、多端同步；这与官方 App 的账号模式不同，也是它不可能拿到
   "官方身份"的原因（见下）。
9. **WebView < 82**（约 2021 年前未更新的内核）走同步桥，无主题同步；实际设备基本不会遇到。
10. **首次录音**会弹系统权限框；拒绝后 chat-demo 会提示去系统设置开启。

---

## 8. 发布注意

- **商标**：可以对齐交互与视觉，但不要使用 DeepSeek 的名称/Logo/图标，也不要暗示官方合作。
  上架前建议改名换图标（本仓库的图标是自绘的几何气泡，不含官方元素）。
- **Key 不得内置**：本 App 的设计前提就是用户自备 Key。
- **签名**：`keystore.properties` 泄漏等于他人可发布冒名更新，务必妥善保管。
- **targetSdk**：当前 35；随 Play 要求跟进（新版要求 API 36 起）。
- **完整依赖**：Android 侧只有 `androidx.webkit:webkit:1.12.1`；Web 侧依赖与上游 chat-demo 相同。

---

## 9. 许可

`web/` 继承上游 chat-demo 的 MIT 许可（见 `web/LICENSE`），构建产物中会附带一份。
原生壳代码同样以 MIT 发布。
---

## 10. 自定义模型（v1.2.0）

设置 → 数据管理 → 输入 API Key 下方的「自定义模型」：

| 开关状态 | 行为 |
|---|---|
| 关闭（默认） | 一律用官方地址 `https://api.deepseek.com` + `deepseek-flash` |
| 开启 | 展开三项：**Base URL**（默认官方地址）、**自定义 API Key**（可选，留空沿用主 Key）、**模型**（deepseek-flash / deepseek-v4-pro） |

- 自定义 Key 与主 Key 分开加密保存在 Android Keystore（`custom_api_key` 字段），不写 localStorage
- Base URL 会做规范化（去空格与结尾斜杠，只接受 http/https，非法回退官方地址）
- 自定义模式会把 CSP 的 `connect-src` 放宽到任意 https（否则无法访问自建端点）；默认模式仍只放行 DeepSeek 与 GitHub
- 语音（ASR/TTS）始终走官方地址，不跟随自定义 Base URL

---

## 11. 上传菜单与输入框（v1.2.1）

- 输入框右侧由「回形针」改为 **＋**：弹出 拍照 / 相册 / 文件 三个入口
  - 拍照：`<input capture="environment">`，直接调相机
  - 相册：`accept="image/*"` 多选
  - 文件：原有白名单（PDF/Office/文本/代码等）
- 语音输入与上传都依赖 API Key：没有可用 Key 时点击会弹 toast「请先在设置中填写 API Key」并打开设置，
  不再"莫名其妙跳设置"
- 「自定义模型」从通用设置移到 **数据管理 → 输入 API Key 下方**
