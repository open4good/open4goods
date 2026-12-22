import type { H3Event } from 'h3'

import {
  authService,
  type AuthStatePayload,
} from '~~/shared/api-client/services/auth.services'

import {
  clearSessionCookies,
  fetchRefreshedTokens,
  setSessionCookies,
} from '../../utils/auth-session'
import { isOfetchError } from '../../utils/ofetch-error'

/**
 * Renews the session cookies with front-api and returns the new authentication state, never a token: the cookies are
 * httpOnly (GOU-4887). A refusal of front-api (4xx) drops the session; an outage (5xx, network) keeps it.
 */
export default defineEventHandler(
  async (event: H3Event): Promise<AuthStatePayload> => {
    const config = useRuntimeConfig()
    setResponseHeader(event, 'Cache-Control', 'no-store')

    const refreshToken = getCookie(event, config.public.refreshCookieName)
    if (!refreshToken) {
      throw createError({
        statusCode: 401,
        statusMessage: 'Missing refresh token',
      })
    }

    try {
      const tokens = await fetchRefreshedTokens(config.apiUrl, refreshToken)
      setSessionCookies(event, config.public, tokens)
      return authService.decodeAuthStateFromToken(tokens.accessToken)
    } catch (err) {
      // The FetchError carries the request headers, so the refresh token: only its status leaves this block.
      const status = isOfetchError(err) ? err.response?.status : undefined
      console.error('[auth-refresh] front-api call failed', { status })
      if (status !== undefined && status >= 400 && status < 500) {
        clearSessionCookies(event, config.public)
      }
      throw createError({
        statusCode: status ?? 502,
        statusMessage: 'Refresh failed',
      })
    }
  }
)
