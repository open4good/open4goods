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

/** Calls front-api's `POST /auth/refresh` with the refresh token cookie. */
export const fetchRefreshedTokens = (
  apiUrl: string,
  refreshCookieName: string,
  refreshToken: string
): Promise<SessionTokens> =>
  $fetch<SessionTokens>(`${apiUrl}/auth/refresh`, {
    method: 'POST',
    headers: {
      cookie: `${refreshCookieName}=${refreshToken}`,
    },
  })

export const setSessionCookies = (
  event: H3Event,
  names: SessionCookieNames,
  tokens: SessionTokens
): void => {
  const secure = process.env.NODE_ENV === 'production'
  const sameSite: 'lax' | 'none' = secure ? 'none' : 'lax'
  const cookieOptions: CookieSerializeOptions = {
    httpOnly: true,
    sameSite,
    secure,
    path: '/',
  }
  setCookie(event, names.tokenCookieName, tokens.accessToken, cookieOptions)
  setCookie(event, names.refreshCookieName, tokens.refreshToken, cookieOptions)
}

export const clearSessionCookies = (
  event: H3Event,
  names: SessionCookieNames
): void => {
  deleteCookie(event, names.tokenCookieName, { path: '/' })
  deleteCookie(event, names.refreshCookieName, { path: '/' })
}
