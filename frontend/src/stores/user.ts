import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { UserInfo } from '@/types/api'

const TOKEN_KEY = 'anno_token'
const USER_KEY = 'anno_user'

/**
 * 用户状态：token 与用户信息持久化到 localStorage
 */
export const useUserStore = defineStore('user', () => {
  const token = ref<string>(localStorage.getItem(TOKEN_KEY) ?? '')
  const userInfo = ref<UserInfo | null>(JSON.parse(localStorage.getItem(USER_KEY) ?? 'null'))

  function setLogin(newToken: string, newUser: UserInfo) {
    token.value = newToken
    userInfo.value = newUser
    localStorage.setItem(TOKEN_KEY, newToken)
    localStorage.setItem(USER_KEY, JSON.stringify(newUser))
  }

  function logout() {
    token.value = ''
    userInfo.value = null
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  }

  const isLoggedIn = () => !!token.value

  return { token, userInfo, setLogin, logout, isLoggedIn }
})
