import { authService } from '~~/shared/api-client/services/auth.services'
import { useAuthStore } from '~/stores/useAuthStore'

/**
 * Hydrates the authentication store on app startup using the session cookies. The page receives the expiry of the
 * access token, never a token: `auth-refresh.client.ts` renews the session from it.
 */
export default defineNuxtPlugin(() => {
  const config = useRuntimeConfig()
  const readonly = { readonly: true } as const
  const token = useCookie<string | null>(
    config.public.tokenCookieName,
    readonly
  )
  const refreshToken = useCookie<string | null>(
    config.public.refreshCookieName,
    readonly
  )

  useAuthStore().$patch(
    authService.resolveSessionState(token.value, Boolean(refreshToken.value))
  )
})
