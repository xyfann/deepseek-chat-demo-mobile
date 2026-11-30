import { activeApiKey, activeBaseUrl } from './settings.js'

/** GET /user/balance 的返回（官方扩展接口，非 Anthropic 兼容层） */
export type Balance = {
  available: boolean
  currency: string
  total: string
  granted: string
  toppedUp: string
}

const TIMEOUT_MS = 8000

/**
 * 查询当前 Key 的余额。任何失败（无 Key、401、网络、非官方端点 404）都返回 null，
 * 由调用方决定显示"查询失败"还是隐藏。
 */
export const fetchBalance = async (): Promise<Balance | null> => {
  const apiKey = activeApiKey()
  if (!apiKey) {
    return null
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS)
  try {
    const response = await fetch(`${activeBaseUrl()}/user/balance`, {
      headers: { Authorization: `Bearer ${apiKey}`, Accept: 'application/json' },
      signal: controller.signal,
    })
    if (!response.ok) {
      return null
    }
    const data = (await response.json()) as {
      is_available?: boolean
      balance_infos?: Array<{
        currency?: string
        total_balance?: string
        granted_balance?: string
        topped_up_balance?: string
      }>
    }
    const info = Array.isArray(data.balance_infos) ? data.balance_infos[0] : undefined
    if (!info) {
      return null
    }
    return {
      available: data.is_available !== false,
      currency: info.currency ?? 'CNY',
      total: info.total_balance ?? '',
      granted: info.granted_balance ?? '',
      toppedUp: info.topped_up_balance ?? '',
    }
  } catch {
    return null
  } finally {
    clearTimeout(timer)
  }
}

/** CNY → ¥，USD → $，其余原样加空格 */
export const currencySymbol = (currency: string): string => {
  if (currency === 'CNY') {
    return '¥'
  }
  if (currency === 'USD') {
    return '$'
  }
  return `${currency} `
}