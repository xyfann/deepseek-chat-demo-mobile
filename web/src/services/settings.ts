import { create } from 'zustand'
import type { TtsVoice } from './api/speech.js'
import { normalizeLocation, type UserLocation } from './location.js'
import { hasNativeShell, nativeKeyStore } from './nativeShell.js'

export type Locale = 'zh-CN' | 'en-US'

/** 主题偏好；默认跟随系统 */
export type ThemePreference = 'light' | 'dark' | 'system'

/** 可选模型：默认 flash，可切 pro */
export type ChatModelId = 'deepseek-flash' | 'deepseek-v4-pro'

/** 官方 API 地址；自定义模型默认也用它 */
export const DEFAULT_BASE_URL = 'https://api.deepseek.com'

/** 本机设置，存 localStorage：API Key、语言、主题、位置、朗读音色、开关、自定义模型 */
type Settings = {
  apiKey: string | null
  locale: Locale
  themePreference: ThemePreference
  location: UserLocation | null
  ttsVoice: TtsVoice
  thinking: boolean
  search: boolean
  siderCollapsed: boolean
  /** 自定义模型总开关：关闭时一律走官方地址 + deepseek-flash */
  customModelEnabled: boolean
  /** 自定义 API 地址（不含结尾斜杠） */
  customBaseUrl: string
  /** 自定义模型 */
  customModel: ChatModelId
  /** 自定义 API Key；为空表示沿用上面的主 Key */
  customApiKey: string | null
}

const KEYS = {
  apiKey: 'chat-demo:api-key',
  locale: 'chat-demo:locale',
  location: 'chat-demo:location',
  themePreference: 'chat-demo:theme-preference',
  ttsVoice: 'chat-demo:tts-voice',
  thinking: 'chat-demo:thinking',
  search: 'chat-demo:search',
  siderCollapsed: 'chat-demo:sider-collapsed',
  customModelEnabled: 'chat-demo:custom-model-enabled',
  customBaseUrl: 'chat-demo:custom-base-url',
  customModel: 'chat-demo:custom-model',
  customApiKey: 'chat-demo:custom-api-key',
} as const

const read = (key: string) => {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

const write = (key: string, value: string | null) => {
  try {
    if (value === null) {
      localStorage.removeItem(key)
    } else {
      localStorage.setItem(key, value)
    }
  } catch {
    // 存储不可用时只在内存中生效
  }
}

/** 位置选择模式跟随浏览器语言，与应用内选择的界面语言无关。 */
export const isChineseBrowser = (): boolean =>
  (typeof navigator === 'undefined' ? 'zh' : navigator.language).toLowerCase().startsWith('zh')

/** 未保存过时默认简体中文（设置里仍可切换 English），不跟随系统语言 */
const initialLocale = (): Locale => {
  const saved = read(KEYS.locale)
  if (saved === 'zh-CN' || saved === 'en-US') {
    return saved
  }
  return 'zh-CN'
}

const initialLocation = (): UserLocation | null => {
  try {
    const location = normalizeLocation(JSON.parse(read(KEYS.location) ?? 'null'))
    if (!location) {
      return null
    }
    return isChineseBrowser()
      ? location.region === 'CN' && location.province
        ? location
        : null
      : { region: location.region }
  } catch {
    return null
  }
}

/** 未保存过时跟随系统 */
const initialThemePreference = (): ThemePreference => {
  const saved = read(KEYS.themePreference)
  return saved === 'light' || saved === 'dark' ? saved : 'system'
}

/** 未保存过时使用服务端默认音色 stella（海星） */
const initialTtsVoice = (): TtsVoice => (read(KEYS.ttsVoice) === 'tide' ? 'tide' : 'stella')

/** 规范化自定义地址：去空格与结尾斜杠，只接受 http(s)，非法则回退默认 */
export const normalizeBaseUrl = (value: string): string => {
  const trimmed = value.trim().replace(/\/+$/, '')
  if (!trimmed) {
    return DEFAULT_BASE_URL
  }
  try {
    const url = new URL(trimmed)
    return url.protocol === 'https:' || url.protocol === 'http:' ? trimmed : DEFAULT_BASE_URL
  } catch {
    return DEFAULT_BASE_URL
  }
}

const initialBaseUrl = (): string => normalizeBaseUrl(read(KEYS.customBaseUrl) ?? DEFAULT_BASE_URL)

const initialCustomModel = (): ChatModelId =>
  read(KEYS.customModel) === 'deepseek-v4-pro' ? 'deepseek-v4-pro' : 'deepseek-flash'

/**
 * 原生壳内 API Key 不进 localStorage：启动时由 hydrateApiKey() 从 Android Keystore 解密到内存。
 * 浏览器里保持原有行为，便于本地开发。
 */
const initialApiKey = () => (hasNativeShell ? null : read(KEYS.apiKey))
const initialCustomApiKey = () => (hasNativeShell ? null : read(KEYS.customApiKey))

export const useSettings = create<Settings>(() => ({
  apiKey: initialApiKey(),
  locale: initialLocale(),
  location: initialLocation(),
  themePreference: initialThemePreference(),
  ttsVoice: initialTtsVoice(),
  thinking: read(KEYS.thinking) === 'true',
  search: read(KEYS.search) === 'true',
  siderCollapsed: read(KEYS.siderCollapsed) === 'true',
  customModelEnabled: read(KEYS.customModelEnabled) === 'true',
  customBaseUrl: initialBaseUrl(),
  customModel: initialCustomModel(),
  customApiKey: initialCustomApiKey(),
}))

/** 实际生效的请求地址：自定义开启时用它，否则官方地址 */
export const activeBaseUrl = (): string => {
  const state = useSettings.getState()
  return state.customModelEnabled ? state.customBaseUrl : DEFAULT_BASE_URL
}

/** 实际生效的模型：自定义开启时用它，否则 deepseek-flash */
export const activeModel = (): ChatModelId => {
  const state = useSettings.getState()
  return state.customModelEnabled ? state.customModel : 'deepseek-flash'
}

/** 实际生效的 Key：自定义模式且填了自己的 Key 时优先 */
export const activeApiKey = (): string => {
  const state = useSettings.getState()
  return (state.customModelEnabled && state.customApiKey) || state.apiKey || ''
}

export const setLocale = (locale: Locale) => {
  write(KEYS.locale, locale)
  useSettings.setState({ locale })
}

export const setLocation = (value: UserLocation | null) => {
  const location = normalizeLocation(value)
  write(KEYS.location, location ? JSON.stringify(location) : null)
  useSettings.setState({ location })
}

export const setThemePreference = (themePreference: ThemePreference) => {
  write(KEYS.themePreference, themePreference)
  useSettings.setState({ themePreference })
}

export const setTtsVoice = (ttsVoice: TtsVoice) => {
  write(KEYS.ttsVoice, ttsVoice)
  useSettings.setState({ ttsVoice })
}

export const setApiKey = (apiKey: string | null) => {
  if (hasNativeShell) {
    // 只写给原生加密存储；同时清掉旧版本可能留在 localStorage 里的明文
    if (apiKey) {
      void nativeKeyStore.save(apiKey)
    } else {
      void nativeKeyStore.clear()
    }
    write(KEYS.apiKey, null)
  } else {
    write(KEYS.apiKey, apiKey)
  }
  useSettings.setState({ apiKey })
}

/**
 * 启动时把 API Key 从原生加密存储读进内存。
 * 必须在 ensureApiKey() 之前 await，否则会误判为"没有 Key"而弹出设置。
 */
export const hydrateApiKey = async () => {
  if (!hasNativeShell) {
    return
  }
  write(KEYS.apiKey, null)
  write(KEYS.customApiKey, null)
  const [apiKey, customApiKey] = await Promise.all([
    nativeKeyStore.read(),
    nativeKeyStore.readCustom(),
  ])
  useSettings.setState({ apiKey: apiKey || null, customApiKey: customApiKey || null })
}

export const setCustomModelEnabled = (customModelEnabled: boolean) => {
  write(KEYS.customModelEnabled, String(customModelEnabled))
  useSettings.setState({ customModelEnabled })
}

export const setCustomBaseUrl = (value: string) => {
  const customBaseUrl = normalizeBaseUrl(value)
  write(KEYS.customBaseUrl, customBaseUrl)
  useSettings.setState({ customBaseUrl })
}

export const setCustomModel = (customModel: ChatModelId) => {
  write(KEYS.customModel, customModel)
  useSettings.setState({ customModel })
}

export const setCustomApiKey = (customApiKey: string | null) => {
  if (hasNativeShell) {
    if (customApiKey) {
      void nativeKeyStore.saveCustom(customApiKey)
    } else {
      void nativeKeyStore.clearCustom()
    }
    write(KEYS.customApiKey, null)
  } else {
    write(KEYS.customApiKey, customApiKey)
  }
  useSettings.setState({ customApiKey })
}

export const setThinking = (thinking: boolean) => {
  write(KEYS.thinking, String(thinking))
  useSettings.setState({ thinking })
}

export const setSearch = (search: boolean) => {
  write(KEYS.search, String(search))
  useSettings.setState({ search })
}

export const setSiderCollapsed = (siderCollapsed: boolean) => {
  write(KEYS.siderCollapsed, String(siderCollapsed))
  useSettings.setState({ siderCollapsed })
}
