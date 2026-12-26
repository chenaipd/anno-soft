import axios from 'axios'
import type { AxiosRequestConfig, AxiosResponse } from 'axios'
import type { R } from '@/types/api'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import router from '@/router'

/**
 * axios 实例：统一带上 token、统一解析后端 R<T> 返回体
 */
const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL,
  timeout: 10_000,
})

// 请求拦截器：自动附带 token
request.interceptors.request.use((config) => {
  const userStore = useUserStore()
  if (userStore.token) {
    config.headers.Authorization = `Bearer ${userStore.token}`
  }
  return config
})

// 响应拦截器：解包 R<T>，统一错误提示
request.interceptors.response.use(
  (response: AxiosResponse<R>) => {
    const body = response.data
    if (body.success) {
      // 把 R.data 直接交给业务代码
      return body.data as never
    }
    ElMessage.error(body.message || '请求失败')
    return Promise.reject(new Error(body.message))
  },
  (error) => {
    if (error.response?.status === 401) {
      // 登录过期：清空本地状态并回登录页
      const userStore = useUserStore()
      userStore.logout()
      router.push('/login')
      ElMessage.error('登录已过期，请重新登录')
    } else {
      const message = error.response?.data?.message || error.message || '网络异常'
      ElMessage.error(message)
    }
    return Promise.reject(error)
  },
)

/**
 * 带鉴权头获取二进制资源并转为 object URL（img/audio 标签无法附加 Authorization 头）
 */
export async function fetchApiBlobUrl(path: string): Promise<string> {
  const base = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
  const userStore = useUserStore()
  const headers: Record<string, string> = {}
  if (userStore.token) {
    headers.Authorization = `Bearer ${userStore.token}`
  }
  const url = path.startsWith('http') ? path : `${base}${path.replace(/^\/api/, '')}`
  const resp = await fetch(url, { headers })
  if (!resp.ok) {
    throw new Error(`HTTP ${resp.status}`)
  }
  return URL.createObjectURL(await resp.blob())
}

/**
 * 类型化 GET：返回 Promise<T>（T 为 R.data 的类型）
 */
export function get<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
  return request.get(url, config) as Promise<T>
}

export function post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
  return request.post(url, data, config) as Promise<T>
}

export function put<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
  return request.put(url, data, config) as Promise<T>
}

export function del<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
  return request.delete(url, config) as Promise<T>
}

export default request
