/** 与后端 anno-common 的 R<T> 对应的统一返回体 */
export interface R<T = unknown> {
  code: number
  message: string
  data: T
  success: boolean
}

/** 登录用户信息 */
export interface UserInfo {
  userId: number
  username: string
}

/** 登录接口返回 */
export interface LoginResult {
  token: string
  username: string
}
