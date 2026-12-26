import type { CookieSerializeOptions } from 'cookie-es'
import type { H3Event } from 'h3'

import { isSafeRedirectTarget } from '~~/shared/utils/_safe-redirect'

import {
  GOOGLE_SSO_PENDING_COOKIE,
  GOOGLE_TOKEN_ENDPOINT,
  parsePendingState,
  resolveGoogleRedirectUri,
} from '../../../utils/google-sso'
import { isOfetchError } from '../../../utils/ofetch-error'

interface GoogleTokenResponse {
  id_token?: string
}

interface AuthTokensResponse {
  accessToken: string
  refreshToken: string
}

/**
 * Completes the Google SSO flow (GOU-317): checks the anti-CSRF state bound
 * in google.get.ts, exchanges the authorization code with the confidential
 * "Web" OAuth client (client_secret + PKCE as defense in depth), then
 * forwards the resulting Google ID token to front-api's /auth/google for
 * verification against the role allowlist before issuing session cookies.
 */
export default defineEventHandler(async (event: H3Event) => {
  const config = useRuntimeConfig()

  if (
    !config.public.googleSsoEnabled ||
    !config.googleOauthClientId ||
    !config.googleOauthRedirectUri
  ) {
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  if (!config.googleOauthClientSecret) {
    console.error(
      'Google SSO is misconfigured: missing NUXT_GOOGLE_OAUTH_CLIENT_SECRET'
    )
    throw createError({
      statusCode: 500,
      statusMessage: 'Google SSO is misconfigured',
    })
  }

  const pendingRaw = getCookie(event, GOOGLE_SSO_PENDING_COOKIE)
  deleteCookie(event, GOOGLE_SSO_PENDING_COOKIE, { path: '/' })
  const pending = parsePendingState(pendingRaw)

  if (!pending) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Missing or expired Google SSO attempt',
    })
  }

  const query = getQuery(event)
  const state = typeof query.state === 'string' ? query.state : undefined
  const code = typeof query.code === 'string' ? query.code : undefined

  if (!state || state !== pending.state) {
    throw createError({ statusCode: 401, statusMessage: 'Invalid state' })
  }

  if (query.error || !code) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Google authorization failed',
    })
  }

  // Bound to the same allowlist as the original redirect query parameter:
  // the pending cookie only ever carries a value already validated in
  // google.get.ts, this re-check guards against a tampered cookie.
  const redirectTarget = isSafeRedirectTarget(pending.redirect)
    ? pending.redirect
    : '/'

  let tokenResponse: GoogleTokenResponse
  try {
    tokenResponse = await $fetch<GoogleTokenResponse>(GOOGLE_TOKEN_ENDPOINT, {
      method: 'POST',
      body: new URLSearchParams({
        client_id: config.googleOauthClientId,
        client_secret: config.googleOauthClientSecret,
        redirect_uri: resolveGoogleRedirectUri(event, config),
        code,
        code_verifier: pending.codeVerifier,
        grant_type: 'authorization_code',
      }).toString(),
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
    })
  } catch (err) {
    // FetchError.options carries the request body (so the client_secret):
    // never attach it, via `cause` or otherwise, to the error we throw.
    const statusCode = isOfetchError(err) ? err.response?.status : undefined
    const payload = isOfetchError(err) ? err.data : undefined
    console.error('Google SSO token exchange failed', { statusCode, payload })
    throw createError({
      statusCode: statusCode === 404 ? 404 : 401,
      statusMessage: 'Google SSO authentication failed',
    })
  }

  try {
    const idToken = tokenResponse.id_token
    if (!idToken) {
      throw createError({
        statusCode: 401,
        statusMessage: 'Google did not return an ID token',
      })
    }

    const tokens = await $fetch<AuthTokensResponse>(
      `${config.apiUrl}/auth/google`,
      {
        method: 'POST',
        body: { idToken, nonce: pending.nonce },
      }
    )

    const secure = process.env.NODE_ENV === 'production'
    const sameSite: 'lax' | 'none' = secure ? 'none' : 'lax'
    const cookieOptions: CookieSerializeOptions = {
      httpOnly: true,
      sameSite,
      secure,
      path: '/',
    }
    setCookie(
      event,
      config.public.tokenCookieName,
      tokens.accessToken,
      cookieOptions
    )
    setCookie(
      event,
      config.public.refreshCookieName,
      tokens.refreshToken,
      cookieOptions
    )

    return sendRedirect(event, redirectTarget, 302)
  } catch (err) {
    if (isOfetchError(err)) {
      // FetchError.options carries the request body (so the ID token and the
      // nonce): never attach it, via `cause` or otherwise, to the error we throw.
      const statusCode = err.response?.status ?? 401
      console.error('Google SSO fetch error', {
        statusCode,
        payload: err.data,
      })
      throw createError({
        statusCode: statusCode === 404 ? 404 : 401,
        statusMessage: 'Google SSO authentication failed',
      })
    }

    throw err
  }
})
