import {
  authService,
  type AuthStatePayload,
} from '~~/shared/api-client/services/auth.services'
import { defineStore } from 'pinia'
import { useAuthCookies } from '~/utils/authCookies'

export const useAuthStore = defineStore('auth', {
  state: (): AuthStatePayload => ({
    roles: [],
    isLoggedIn: false,
    username: null,
    expiresAt: null,
  }),
  getters: {
    hasRole: state => (role: string) => state.roles.includes(role),
  },
  actions: {
    async logout() {
      const { tokenCookie, refreshCookie } = useAuthCookies()

      try {
        await authService.logout()
      } finally {
        this.$reset()
        tokenCookie.value = null
        refreshCookie.value = null
      }
    },
  },
})
