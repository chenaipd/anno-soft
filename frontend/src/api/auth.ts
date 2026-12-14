import { post } from './request'
import type { LoginResult } from '@/types/api'

export interface LoginParams {
  username: string
  password: string
}

/** 登录（无需 token） */
export function loginApi(data: LoginParams) {
  return post<LoginResult>('/auth/login', data)
}
