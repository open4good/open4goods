import type { FetchError } from 'ofetch'
import { authService } from '~~/shared/api-client/services/auth.services'
import { useAuthStore } from '~/stores/useAuthStore'

const CHECK_INTERVAL_MS = 60_000

/**
 * A 4xx ends the session; an outage (5xx, network) does not. Neither does a redirected answer: on the beta, the gate
 * sends the call to `/_beta-access/refresh`, which renews the cookies, and it ends on a 404. The next check passes.
 */
const isRefusal = (err: unknown): boolean => {
  const response = (err as FetchError | undefined)?.response
  return (
    response !== undefined &&
    !response.redirected &&
    response.status >= 400 &&
    response.status < 500
  )
}

/**
 * Renews the session once its access token has expired. The cookies are httpOnly: the expiry comes from the state
 * rendered by the server, then from each renewal (GOU-4887).
 */
export default defineNuxtPlugin(() => {
  const authStore = useAuthStore()
  let isRenewing = false

  const renewExpiredSession = async () => {
    if (isRenewing || !authService.isExpired(authStore)) return

    isRenewing = true
    try {
      authStore.$patch(await authService.refresh())
    } catch (err) {
      if (isRefusal(err)) {
        authStore.$reset()
      }
    } finally {
      isRenewing = false
    }
  }

  // After the hydration, which needs the state of the server HTML.
  onNuxtReady(renewExpiredSession)
  setInterval(renewExpiredSession, CHECK_INTERVAL_MS)
})
