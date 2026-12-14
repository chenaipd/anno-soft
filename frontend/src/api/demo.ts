import { get } from './request'

export interface HelloResult {
  message: string
  userId: number
  time: string
}

/** 演示接口（需要登录） */
export function helloApi() {
  return get<HelloResult>('/demo/hello')
}
