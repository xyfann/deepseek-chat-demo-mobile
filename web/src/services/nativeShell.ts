/**
 * Android 壳桥接（唯一入口）。
 *
 * 为什么不是直接读写 localStorage：
 *  - localStorage / IndexedDB 是明文落盘的，任何人拿到设备备份或 root 后即可读出 API Key；
 *  - 壳在原生侧用 Android Keystore（AES-GCM，密钥不可导出）加密保存，网页只在内存里持有明文。
 *
 * 通道优先级：
 *  1. `window.DeepSeekShell`：WebViewCompat.addWebMessageListener 注入，原生侧锁定
 *     `https://appassets.androidplatform.net` 这个 origin，第三方页面拿不到该对象；
 *  2. `window.__DeepSeekShellNative`：老 WebView（< 82）的回退通道，同步 JS 接口；
 *  3. 都没有（浏览器 / 开发服务器）：返回 null，调用方退回 localStorage。
 *
 * 所有方法都是"尽力而为"：超时、异常、无通道一律返回 null，不阻塞界面。
 */

type ShellReply = { id: number; ok: boolean; result?: string | null }

/** WebMessageListener 注入的 JS 对象：postMessage 上行，onmessage 下行 */
type MessageObject = {
  postMessage(message: string): void
  onmessage: ((event: { data: string }) => void) | null
}

/** addJavascriptInterface 注入的同步对象（回退通道） */
type LegacyShell = {
  getApiKey(): string
  saveApiKey(apiKey: string): void
  clearApiKey(): void
  getCustomApiKey(): string
  saveCustomApiKey(apiKey: string): void
  clearCustomApiKey(): void
  cacheSize(): string
  clearCache(): string
  version(): string
  ready(): void
}

const globalWindow = window as unknown as {
  DeepSeekShell?: MessageObject
  __DeepSeekShellNative?: LegacyShell
}

const messageObject = globalWindow.DeepSeekShell
const legacyShell = globalWindow.__DeepSeekShellNative

/** 是否运行在 Android 壳内；浏览器/桌面开发时为 false */
export const hasNativeShell = messageObject !== undefined || legacyShell !== undefined

const pending = new Map<number, (reply: ShellReply) => void>()
let sequence = 0

if (messageObject) {
  messageObject.onmessage = (event) => {
    let reply: ShellReply
    try {
      reply = JSON.parse(String(event.data)) as ShellReply
    } catch {
      return
    }
    const settle = pending.get(reply.id)
    if (settle) {
      pending.delete(reply.id)
      settle(reply)
    }
  }
}

/** 发一条 RPC；没有通道、超时或原生报错都返回 null，调用方按"没有"处理 */
const request = (method: string, params?: string): Promise<string | null> => {
  if (legacyShell) {
    switch (method) {
      case 'getApiKey':
        return Promise.resolve(legacyShell.getApiKey() || null)
      case 'setApiKey':
        legacyShell.saveApiKey(params ?? '')
        return Promise.resolve(null)
      case 'clearApiKey':
        legacyShell.clearApiKey()
        return Promise.resolve(null)
      case 'getCustomApiKey':
        return Promise.resolve(legacyShell.getCustomApiKey() || null)
      case 'setCustomApiKey':
        legacyShell.saveCustomApiKey(params ?? '')
        return Promise.resolve(null)
      case 'clearCustomApiKey':
        legacyShell.clearCustomApiKey()
        return Promise.resolve(null)
      case 'cacheSize':
        return Promise.resolve(legacyShell.cacheSize())
      case 'clearCache':
        return Promise.resolve(legacyShell.clearCache())
      case 'version':
        return Promise.resolve(legacyShell.version())
      case 'ready':
        legacyShell.ready()
        return Promise.resolve(null)
      default:
        return Promise.resolve(null)
    }
  }
  const port = messageObject
  if (!port) {
    return Promise.resolve(null)
  }
  const id = ++sequence
  // 清理缓存要遍历/删除目录，比普通调用慢，给更长的超时
  const timeout = method === 'clearCache' ? 15000 : 3000
  return new Promise<string | null>((resolve) => {
    const timer = window.setTimeout(() => {
      pending.delete(id)
      resolve(null)
    }, timeout)
    pending.set(id, (reply) => {
      window.clearTimeout(timer)
      resolve(reply.ok ? (reply.result ?? null) : null)
    })
    port.postMessage(JSON.stringify({ id, method, params }))
  })
}

/** API Key 的存取：只在原生侧加密保存，网页侧不落盘 */
export const nativeKeyStore = {
  read: () => request('getApiKey'),
  save: (apiKey: string) => request('setApiKey', apiKey),
  clear: () => request('clearApiKey'),
  readCustom: () => request('getCustomApiKey'),
  saveCustom: (apiKey: string) => request('setCustomApiKey', apiKey),
  clearCustom: () => request('clearCustomApiKey'),
}

/** 通知原生壳：首屏已渲染，可以收起启动图 */
export const notifyShellReady = () => {
  void request('ready')
}

/** 把网页当前主题同步给原生壳：状态栏图标与系统栏底色跟随应用内主题 */
export const notifyTheme = (theme: 'light' | 'dark') => {
  if (!hasNativeShell) {
    return
  }
  void request('theme', theme)
}

/** 读取原生侧的 versionName（设置里的「关于」用）；浏览器环境返回 null */
export const nativeVersion = async (): Promise<string | null> => {
  const value = await request('version')
  return value && value.trim() ? value.trim() : null
}

/** 网页缓存（HTTP 缓存 / 图片 / 代码缓存）的占用与清理；浏览器环境下不可用 */
export const nativeCache = {
  size: async (): Promise<number | null> => {
    const raw = await request('cacheSize')
    if (raw === null) {
      return null
    }
    const value = Number.parseInt(raw, 10)
    return Number.isFinite(value) ? value : null
  },
  clear: async (): Promise<number | null> => {
    const raw = await request('clearCache')
    if (raw === null) {
      return null
    }
    const value = Number.parseInt(raw, 10)
    return Number.isFinite(value) ? value : 0
  },
}