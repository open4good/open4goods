import type { CookieSerializeOptions } from 'cookie-es'
import type { H3Event } from 'h3'
import { deleteCookie, setCookie } from 'h3'

/**
 * Session cookies issued by front-api (access and refresh tokens), shared by
 * `POST /auth/refresh` and the beta gate (`/_beta-access/refresh`, GOU-3900).
 */
export interface SessionTokens {
  accessToken: string
  refreshToken: string
}

interface SessionCookieNames {
  tokenCookieName: string
  refreshCookieName: string
}

/**
 * Refresh token cookie read by front-api (`AuthController.refresh`). Not the browser cookie, whose name
 * (`refreshCookieName`) is a setting of the frontend (GOU-4887).
 */
const FRONT_API_REFRESH_COOKIE = 'refresh-token'

/** A page render waits for this call (GOU-4906). */
const REFRESH_TIMEOUT_MS = 5000

/**
 * Calls front-api's `POST /auth/refresh` with the refresh token cookie. Past the timeout, the error carries no status:
 * an outage for the callers, which keep the session.
 */
export const fetchRefreshedTokens = (
  apiUrl: string,
  refreshToken: string
): Promise<SessionTokens> =>
  $fetch<SessionTokens>(`${apiUrl}/auth/refresh`, {
    method: 'POST',
    headers: {
      cookie: `${FRONT_API_REFRESH_COOKIE}=${refreshToken}`,
    },
    signal: AbortSignal.timeout(REFRESH_TIMEOUT_MS),
  })

const sessionCookieOptions = (): CookieSerializeOptions => {
  const secure = process.env.NODE_ENV === 'production'
  return {
    httpOnly: true,
    sameSite: secure ? 'none' : 'lax',
    secure,
    path: '/',
  }
}

export const setSessionCookies = (
  event: H3Event,
  names: SessionCookieNames,
  tokens: SessionTokens
): void => {
  const cookieOptions = sessionCookieOptions()
  setCookie(event, names.tokenCookieName, tokens.accessToken, cookieOptions)
  setCookie(event, names.refreshCookieName, tokens.refreshToken, cookieOptions)
}

/** Session without refresh token (`POST /auth/service`): the refresh cookie of a previous session goes. */
export const setAccessOnlySessionCookie = (
  event: H3Event,
  names: SessionCookieNames,
  accessToken: string
): void => {
  setCookie(event, names.tokenCookieName, accessToken, sessionCookieOptions())
  deleteCookie(event, names.refreshCookieName, { path: '/' })
}

export const clearSessionCookies = (
  event: H3Event,
  names: SessionCookieNames
): void => {
  deleteCookie(event, names.tokenCookieName, { path: '/' })
  deleteCookie(event, names.refreshCookieName, { path: '/' })
}
