import { get, post, put } from './request'

/** 字段类型（与后端 FieldMeta.Type 对应）：驱动表单控件渲染 */
export type SettingsFieldType =
  | 'BOOL' | 'INT' | 'LONG' | 'DECIMAL' | 'TEXT' | 'SECRET' | 'ENUM' | 'LIST_TEXT' | 'LIST_LONG'

export interface SettingsField {
  name: string
  label: string
  type: SettingsFieldType
  description: string
  options: string[]
  min: number | null
  max: number | null
  /** 启动期装配/构造期缓存：保存后需重启生效 */
  restart: boolean
  /** 密钥：读回掩码，保存留空保持原值 */
  secret: boolean
  defaultValue: unknown
  value: unknown
}

export interface SettingsDomain {
  key: string
  title: string
  description: string
  /** 有重启生效项与当前运行值不一致（保存后待重启） */
  pendingRestart: boolean
  fields: SettingsField[]
}

export interface SettingsSaveResult {
  /** 本次变更且需重启的字段显示名 */
  restartFields: string[]
  /** 已热生效的变更项数 */
  hotFields: number
}

export function getSettingsSchema(): Promise<SettingsDomain[]> {
  return get<{ domains: SettingsDomain[] }>('/settings/schema').then(r => r.domains)
}

export function saveSettings(domain: string, values: Record<string, unknown>): Promise<SettingsSaveResult> {
  return put(`/settings/${domain}`, { values })
}

export function resetSettings(domain: string): Promise<SettingsSaveResult> {
  return post(`/settings/${domain}/reset`)
}