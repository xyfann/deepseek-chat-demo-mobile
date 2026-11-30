# DS鱼聊

<img src="docs/icon.png" width="96" align="right" alt="icon" />

> ⚠️ **非官方客户端**
> 本项目是个人开发的第三方客户端，与 DeepSeek（深度求索）**没有任何官方关系**，未获其授权或背书。
> API Key 由使用者自备，调用费用由你自己的 DeepSeek 账户承担。请勿将其当作官方 App 的替代品对外分发。

把官方开源的 [deepseek-ai/chat-demo](https://github.com/deepseek-ai/chat-demo)（MIT）装进一个 **Android 原生壳**：
一个 `WebView` + 一条按 origin 锁定的 JS 桥 + Android Keystore 存 Key。没有自有后端，浏览器/壳直接连 `api.deepseek.com`。

## 三个特点

| | |
|---|---|
| 📱 **安卓手机原生 App** | 不是"浏览器套壳网页"。单 Activity、边到边、返回键、状态栏/手势条/键盘避让、Keystore 存 Key、崩溃自愈、后台冻结算已知限制，都按原生 App 处理 |
| 🎯 **与官方 App 同源同体感** | Web 层直接 fork 官方开源项目 chat-demo，交互、文案、思考过程、联网引用、附件读图、朗读都是官方那套；我们只改「手机端该改的」19 个文件（见[差异表](#与上游-chat-demo-的差异)） |
| 🔧 **支持自定义模型** | 设置里可开启自定义：Base URL、独立 API Key、模型（flash / v4-pro）。默认仍是官方地址 + `deepseek-flash`，不折腾也能直接用 |
| 💳 **给小白的两块拼图** | 没有 Key？设置里就有 4 步申请教程 + 一键打开开放平台；有 Key？自动显示**账户余额**（可手动刷新），余额不足一眼就知道 |

## 截图

| 欢迎页 | 输入框与上传菜单 |
|---|---|
| <img src="docs/screenshot-welcome.png" width="260" /> | <img src="docs/screenshot-upload.png" width="260" /> |

| 自定义模型 | 关于（版本 / 检查更新 / 非官方声明） |
|---|---|
| <img src="docs/screenshot-custom-model.png" width="260" /> | <img src="docs/screenshot-about.png" width="260" /> |

首次打开就有引导，不用去外面找教程：<img src="docs/screenshot-firstrun.png" width="220" />

## 使用场景

- **手机上随手问**：通勤、走路、躺床上，长按说话直接问，回答可以朗读出来
- **长文写作/整理**：草稿自动保存（进程被杀也不丢），长会话只挂载最近 60 条 + 「显示更早」，不卡
- **发图提问**：＋ 菜单里 **拍照 / 相册 / 文件** 三个入口，图片走视觉模型，PDF/Office/文本走文件解析
- **自带 Key 的隐私敏感用户**：Key 只存在手机的系统密钥库，不经过任何第三方服务器，也没有埋点/统计 SDK
- **自定义端点**：公司代理、自建网关、兼容 Anthropic Messages 协议的服务，填 Base URL 就能用
- **没有 Google 服务的国产 ROM**：不依赖 GMS，装完即用
- **想审计或自己签名的人**：原生壳约 1000 行 Java，全部在本仓库，能看懂、能改、能自己签

## 轻量在哪

| 方案 | 原生层 | 安装包 | 能复用官方 Web 层 | 代价 |
|---|---|---|---|---|
| **本方案**（WebView + 桥） | 3 个 Java 文件，约 1000 行 | **2.76 MB** | ✅ 直接 fork | 依赖系统 WebView；没有原生控件 |
| Capacitor | 生成的壳 + 插件体系 | 8–15 MB | ✅ | 多一层运行时与桥，插件越多越重 |
| React Native / Expo | JS 运行时 + 原生模块 | 15–40 MB | ❌ 得重写 UI | 官方那套交互要重做一遍 |
| 浏览器"添加到主屏" | 无 | 0 | ✅ | 存不了 Key（没有 Keystore）、无全屏、无返回键/主题/更新检查 |

具体到数字：

- **安装包 2.76 MB**，原生侧唯一依赖是 `androidx.webkit:webkit:1.12.1`
- **冷启动 1.6 s**（模拟器软件渲染实测；同机系统「设置」是 1.24 s，真机预计 0.6–1.0 s）
- **首屏主包 ~470 KB**，KaTeX / Mermaid 全部按需加载
- **零第三方 SDK**：没有统计、没有广告、没有推送，权限只有 `INTERNET` / `RECORD_AUDIO` / `MODIFY_AUDIO_SETTINGS`
- **攻击面小**：CSP 只放行 `api.deepseek.com`（自定义模型开启时才放宽到 https）、只加载本地资产、release 关闭 WebView 调试
- **可审计**：~1000 行 Java + 154 个静态文件，没有黑盒

## 下载安装

- 最新 APK：<https://github.com/xyfann/deepseek-chat-demo-mobile/releases/latest>
- 需要允许「安装未知应用」；升级**覆盖安装**即可，聊天记录和 Key 都保留
- 当前版本 **1.3.0**（versionCode 7），包名 `com.dswhale.chat`

## 首次使用

1. 打开 App → 自动弹「设置 → 数据管理」
2. 粘贴你的 API Key → 点「确定」（会先用 `GET /models` 校验，不产生费用）
3. 保存后下方会自动显示**账户余额**（`GET /user/balance`），点右边的刷新可以重查；余额不足或 Key 失效会直接提示
4. 回到欢迎页就能聊了；Key 加密存进 Android Keystore，网页侧不落盘

> 没有 Key？设置里就有 4 步教程（注册 → 创建 API key → 复制 `sk-` 字符串 → 粘贴），点「打开 DeepSeek 开放平台」直接跳转。
> API 按用量计费，和 App 会员是两套计费，余额在开放平台充值。

> 想让模型能联网，输入框底部打开「智能搜索」；想看思考过程，打开「深度思考」。

## 自定义模型

设置 → 数据管理 → 输入 API Key 下方的「自定义模型」：

| 开关 | 行为 |
|---|---|
| 关闭（默认） | 一律用官方地址 `https://api.deepseek.com` + `deepseek-flash` |
| 开启 | 展开三项：**Base URL**（默认官方地址）、**自定义 API Key**（可选，留空沿用主 Key）、**模型**（`deepseek-flash` / `deepseek-v4-pro`） |

- 自定义 Key 与主 Key **分开加密**存在 Keystore（`custom_api_key` 字段），不写 localStorage
- Base URL 会做规范化（去空格与结尾斜杠，只接受 http/https，非法回退官方地址）
- 自定义模式把 CSP 的 `connect-src` 放宽到任意 https（否则打不开自建端点）；默认模式仍只放行 DeepSeek 与 GitHub
- 语音（ASR/TTS）始终走官方地址，不跟随自定义 Base URL

## 与官方 App 的关系

**相同**：交互、文案、思考过程展示、联网引用、附件读图、朗读、深浅色，都来自官方开源项目 chat-demo，所以"手感"和官方 App 是同一套。

**不同**：

| 项 | 官方 App | DS鱼聊 |
|---|---|---|
| 账号 | 手机号登录、云端同步 | 无账号，BYO Key |
| 多端 | 手机 / 网页 / 桌面互通 | 单机，聊天记录只在本地 |
| 额度 | 官方套餐 | 你自己账户的 API 计费 |
| 模型 | 官方分配 | 默认 flash，可自定义 |
| 通知 | 有 | 无 |

这也是它**不可能、也不应该**冒充官方的根本原因：它没有账号体系，只有你自己的 Key。

## 构建

前置：Node 22+、JDK 17、Android SDK（`platforms;android-35`、`build-tools;35.0.0`）、Gradle 8.9。

```powershell
.\build.ps1                 # release APK（默认，推荐）
.\build.ps1 -Variant debug  # 调试 APK
.\build.ps1 -SkipWebBuild   # 只重打包原生层
```

SDK / Gradle 位置可用 `-AndroidSdk` / `-Gradle` 指定，或设 `ANDROID_HOME`。

首次构建会生成 `android/keystore/sideload.jks` 与 `android/keystore.properties`（随机密码）。
**这两个文件务必自行备份**：丢了就无法覆盖安装升级，只能卸载重装（聊天记录会丢）。

产物：`dist/chat-demo-mobile-release.apk`（`adb install -r dist/chat-demo-mobile-release.apk`）。

### 在 PC 上用鼠标试用

```powershell
.\run-emulator.ps1            # 启动模拟器（窗口模式）+ 安装并打开 release APK
.\run-emulator.ps1 -NoInstall # 只开模拟器
```

- 鼠标点击 = 手指点击，拖动 = 滑动，滚轮 = 滚动
- 中文输入：最省事是在 PC 上复制、模拟器里 `Ctrl+V` 粘贴
- AVD 名为 `dsh`（API 35 / x86_64 / Pixel 6），首次自动创建，**已存在时不会重建**，记录保留

## 与上游 chat-demo 的差异

我们的代码在 `web/` 子目录，直接 `git merge` 会因目录不同冲突，所以用脚本做**文件级同步**：

```powershell
.\sync-upstream.ps1 -DryRun   # 先看会改什么，不写任何文件
.\sync-upstream.ps1           # 应用更新，并自动跑 tsc + build
```

| 情况 | 处理 |
|---|---|
| 上游新增 / 我们没改过的文件 | 直接覆盖（统一按 LF 写入） |
| 我们改过的文件（见下表） | **不覆盖**，打印对照命令，人工合并 |
| 上游删掉的文件 | 只提示，不自动删 |

### 改动的 19 个文件

| 文件 | 改动 | 原因 |
|---|---|---|
| `src/services/nativeShell.ts` | 新增 | 桥接：消息通道 / 同步回退 / 缓存统计与清理 / 主题同步 / 版本号 |
| `src/services/updates.ts` | 新增 | 读 GitHub Releases 最新版本并比较 |
| `src/services/balance.ts` | 新增 | 查询账户余额（`GET /user/balance`，8 秒超时，失败只说失败） |
| `src/services/settings.ts` | 默认中文；`apiKey` 走 Keystore；自定义模型（Base URL / Key / 模型） | Key 不写 localStorage；支持自建端点 |
| `src/services/chat/drafts.ts` | 草稿落 localStorage | 进程被回收不丢已输入文字 |
| `src/services/api/errors.ts` / `chat/store.ts` | 上下文超限映射为中文提示 | 给出可执行建议 |
| `src/components/messages/MessageList.tsx` + `.module.css` | 只挂载最近 60 条 + 「显示更早」 | 长会话首屏不卡 |
| `src/components/settings/SettingsDialog.tsx` | 清除缓存 / 关于 / 自定义模型 | 可维护、可自查、可换端点 |
| `src/components/settings/ApiKeyField.tsx` | 固定长度掩码 + 保存反馈 | 不暴露 Key 长度 |
| `src/components/settings/settingsDialogState.ts` | 增加「关于」分组 | 同上 |
| `src/components/base/icons.tsx` | 新增 `IconInfoOutline16`、`＋`/相机/相册图标 | 新 UI |
| `src/components/chatInput/ChatInput.tsx` + `.module.css` | ＋ 菜单（拍照/相册/文件）；开关文字不再被隐藏 | 对齐官方入口；360dp 也显示文字 |
| `src/utils/format.ts` | 新增 `formatBytes()` | 缓存占用展示 |
| `src/app/App.tsx` | 启动 await `hydrateApiKey()`；注册 `__shellBack`；首屏 `notifyShellReady()` | 避免误判无 Key、返回键、收起启动图 |
| `src/app/theme.ts` | `applyTheme` 后 `notifyTheme()` | 状态栏跟随应用内主题 |
| `src/main.tsx` | 去掉启动时 KaTeX 预加载 | 冷启动 2.9 s → 1.6 s |
| `src/index.html` / `rspack.config.ts` | `viewport-fit`、CSP、`publicPath: ''` | WebView 安全上下文与相对资源 |
| `src/icon.svg` | 换成蓝底白鲸 | 与新图标一致 |
| `src/i18n/{zh,en}.ts` | 新增文案（关于、更新、安全、缓存、上传）、`appName` | 产品名与新能力 |
| `package.json` | 名称改为 `deepseek-chat-demo-mobile-web` | 与仓库区分 |

其余 150+ 文件与上游一致。

## API Key 安全模型

### 数据流

```
用户输入 Key
  → GET /models 校验（不产生费用）
  → 桥：setApiKey
  → Android Keystore 生成 AES-256 密钥（不可导出）
  → AES/GCM 加密（随机 IV）→ 私有 SharedPreferences
  → 网页侧只保留内存副本，localStorage 不留痕
```

启动时反向：`getApiKey` → 解密 → 交还网页内存。解密失败（换机、系统清密钥、密文损坏）一律丢弃密文要求重输，**绝不回退明文**。

### 威胁模型

| 威胁 | 处置 | 残余风险 |
|---|---|---|
| 反编译 APK 拿到 Key | Key 从不进 APK；只有用户运行时输入 | 无 |
| 设备落盘读到明文 | Keystore 加密 + 网页不写 localStorage | root 后内存 dump 无法防（任何客户端同理） |
| 云备份泄漏 | `allowBackup=false` + `dataExtractionRules` 排除全部域 | 无 |
| XSS 把 Key 发到第三方 | CSP `script-src 'self'`、`connect-src` 仅官方域名（自定义模式放宽到 https） | 依赖 Markdown/Mermaid/KaTeX 无脚本执行漏洞 |
| 恶意页面接管 WebView | 只允许本 App origin 在 WebView 内导航；外链交系统浏览器 | 无 |
| 桥被非本页调用 | `addWebMessageListener` 显式限定 `https://appassets.androidplatform.net` | WebView < 82 回退同步接口（同样只可能是本地资产） |
| 中间人 | 仅 https，`usesCleartextTraffic=false` | 未做证书固定 |
| 调试接口泄露 | release 关闭 `WebContentsDebuggingEnabled` | 无 |

权限只有 `INTERNET` / `RECORD_AUDIO` / `MODIFY_AUDIO_SETTINGS`；录音权限首次使用时申请，原生侧只放行音频采集。

## 流畅度

| 手段 | 效果 |
|---|---|
| 单 Activity + 完整 `configChanges` | 旋转、深浅色、字体缩放、键盘都不重建 WebView |
| 三级启动图（系统 splash → 原生 overlay → fade） | 无白屏；JS 异常时 8 s 兜底 |
| 静态资源走 `WebViewAssetLoader` | 本地读取，零网络往返 |
| 主包 ~470 KB，KaTeX/Mermaid 按需 chunk | 首屏只加载必要代码 |
| 边到边 + insets 直接给容器加 padding | 状态栏/手势条/键盘三处不重叠 |
| 主题双向同步 | 状态栏跟随应用内主题 |

## 验证记录

**产物**：`dist/chat-demo-mobile-release.apk`，2.76 MB，v1.2.1。

第二轮复查（稳定性 / 性能 / 数据 / 清理）的完整结论与复现命令见 [docs/review-round2.md](docs/review-round2.md)。

**静态校验**（aapt2 / apksigner）：包名 `com.dswhale.chat`、`minSdk 26`、`targetSdk 35`、权限恰好 3 个、APK 内无 keystore/local.properties。

**Android 15 模拟器**（API 35 / x86_64 / 1080×2400，软件渲染）：

| 项 | 结果 |
|---|---|
| 冷启动 | 1.6 s 可用（优化前 2.9 s） |
| 键盘遮挡 | 已修：视口 842 → 530 px，输入框完整可见（[截图](docs/screenshot-keyboard.png)） |
| 渲染进程崩溃 | 8 秒内自愈，数据完好；60 秒内 3 次崩溃则退出（[截图](docs/screenshot-after-crash.png)） |
| 200 条消息会话 | 首屏 1.2 s，只挂载 30 个代码块（[截图](docs/screenshot-long-session.png)） |
| 删除所有对话 | IndexedDB 5 张表全 0、localStorage 无残留、占用 416 KB → 9 KB |
| 清除缓存 | 4.0 MB → 0 B（[截图](docs/screenshot-cache.png)） |
| 草稿持久化 | 强杀进程后重启，225 字符草稿完整恢复 |
| Key 落盘取证 | `shell_secure.xml` 只有 Base64 密文；全目录 grep 明文 Key 无命中 |

**屏幕适配矩阵**：320 / 360 / 411 / 673 / 800 dp 下横向溢出均为 0 px，≥768 dp 自动切桌面双栏
（[320dp](docs/screenshot-320dp.png) / [800dp](docs/screenshot-800dp.png)）。

## 已知限制

1. **后台会被冻结**：没有前台服务，切后台后 SSE 可能被挂起，长回答会中断（回前台可「继续生成」）
2. **无通知**：回答完成不发通知
3. **上下文有硬上限**：客户端不裁剪历史，超过窗口时服务端报错（已换中文提示，但不会自动摘要）
4. **云端附件不会删除**：删除会话只删本地副本，Files API 上已上传的文件会占配额
5. **流式中的半截回答可能丢**：进程在生成中被杀只保留最后一次落盘内容
6. **长会话只是窗口化**：展开到几百条后滚动仍会变慢
7. **API 26–29 未实机验证**：只跑了 API 35
8. **BYO Key 模式**：没有账号与多端同步
9. **首次录音**会弹系统权限框

## 发布注意

- 不要使用 DeepSeek 的名称/Logo 暗示官方合作；本仓库图标为 AI 生成草图后处理，不含官方元素
- **Key 不得内置**：设计前提就是用户自备 Key
- `keystore.properties` 泄漏等于他人可发布冒名更新，务必备份好
- `targetSdk` 当前 35，随 Play 要求跟进

## 许可

`web/` 继承上游 chat-demo 的 MIT 许可（见 `web/LICENSE`），构建产物中会附带一份；原生壳代码同样以 MIT 发布。
图标为 AI 生成草图（Seedream）后处理，主题图标为另一版扁平卡片的矢量化剪影。