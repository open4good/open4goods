import type { H3Event } from 'h3'

import { authService } from '~~/shared/api-client/services/auth.services'

import {
  clearSessionCookies,
  fetchRefreshedTokens,
  setSessionCookies,
} from '../utils/auth-session'
import { isOfetchError } from '../utils/ofetch-error'

/** Case-insensitive, as the routes of the pages. */
const ADMIN_PAGE = /^\/admin(?:[/?]|$)/i

/**
 * Renews an expired session before an admin page renders (GOU-4906). The page answers 403 from the roles of the access
 * token and its first calls need a valid one, whereas `auth-refresh.client.ts` only renews it after the hydration.
 * `useCookie` applies the `Set-Cookie` of the response to the render that follows, so the page sees the new session.
 * A refusal of front-api (4xx) drops the session; an outage keeps it, and the page renders with what it has.
 */
export default defineEventHandler(async (event: H3Event) => {
  if (
    (event.method !== 'GET' && event.method !== 'HEAD') ||
    !ADMIN_PAGE.test(event.path)
  ) {
    return
  }

  const config = useRuntimeConfig(event)
  const { tokenCookieName, refreshCookieName } = config.public
  const refreshToken = getCookie(event, refreshCookieName)
  if (
    !refreshToken ||
    !authService.isExpired(
      authService.resolveSessionState(getCookie(event, tokenCookieName), true)
    )
  ) {
    return
  }

  try {
    const tokens = await fetchRefreshedTokens(config.apiUrl, refreshToken)
    setSessionCookies(event, config.public, tokens)
  } catch (err) {
    // The FetchError carries the request headers, so the refresh token: only its status leaves this block.
    const status = isOfetchError(err) ? err.response?.status : undefined
    console.error('[admin-session] front-api call failed', { status })
    if (status !== undefined && status >= 400 && status < 500) {
      clearSessionCookies(event, config.public)
    }
  }
})
