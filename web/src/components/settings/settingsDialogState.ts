import { create } from 'zustand'
import { activeApiKey } from '../../services/settings.js'
import { showToast } from '../base/toastState.js'

/** 设置弹窗的分组：通用设置 / 数据管理 / 关于 */
export type SettingsSection = 'general' | 'data' | 'about'

/** 设置弹窗：侧边栏底部、没有 API Key 时的操作与 401 提示都可以打开；section 为打开时选中的分组 */
export const useSettingsDialog = create(() => ({
  open: false,
  section: 'general' as SettingsSection,
}))

export const openSettings = (section: SettingsSection) =>
  useSettingsDialog.setState({ open: true, section })

export const closeSettings = () => useSettingsDialog.setState({ open: false })

/** 没有 API Key 时打开设置并选中 API Key 所在的「数据管理」，返回是否已有 Key */
export const ensureApiKey = () => {
  if (activeApiKey()) {
    return true
  }
  // 说明为什么弹设置，避免用户以为点错按钮
  showToast({ key: 'apiKeyRequired', type: 'error' })
  openSettings('data')
  return false
}
