import type { H3Event } from 'h3'

import {
  clearSessionCookies,
  fetchRefreshedTokens,
  setSessionCookies,
} from '../../utils/auth-session'
import {
  buildGoogleLoginLocation,
  isBetaAccessEnabled,
  resolveBetaAccessTarget,
} from '../../utils/beta-access'
import { isOfetchError } from '../../utils/ofetch-error'

/**
 * Renews an expired session for the beta gate (GOU-3900): `check` sends the
 * browser here, which cannot call `POST /auth/refresh` itself before the page
 * loads. Success returns to the page, failure starts a Google login.
 */
export default defineEventHandler(async (event: H3Event) => {
  const config = useRuntimeConfig()

  if (!isBetaAccessEnabled(config)) {
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  setResponseHeader(event, 'Cache-Control', 'no-store')

  const query = getQuery(event)
  const target = resolveBetaAccessTarget(
    Array.isArray(query.redirect) ? query.redirect[0] : query.redirect
  )

  const refreshToken = getCookie(event, config.public.refreshCookieName)
  if (refreshToken) {
    try {
      const tokens = await fetchRefreshedTokens(
        config.apiUrl,
        config.public.refreshCookieName,
        refreshToken
      )
      setSessionCookies(event, config.public, tokens)
      return sendRedirect(event, target, 302)
    } catch (err) {
      const statusCode = isOfetchError(err) ? err.response?.status : undefined
      console.error('[beta-access] Refresh failed', { statusCode })
      // A refresh token rejected by front-api would send every page back
      // here: drop it. An outage (5xx, network) keeps the session.
      if (statusCode !== undefined && statusCode >= 400 && statusCode < 500) {
        clearSessionCookies(event, config.public)
      }
    }
  }

  return sendRedirect(event, buildGoogleLoginLocation(target), 302)
})
