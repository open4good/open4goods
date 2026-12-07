import type { H3Event } from 'h3'
import { getRequestHeader } from 'h3'

import { isSafeRedirectTarget } from '~~/shared/utils/_safe-redirect'

/**
 * Gate of beta.nudger.fr (GOU-3897, method D2 of GOU-3820): Caddy's
 * `forward_auth` calls `/_beta-access/check` with the visitor's cookies and
 * the original URI in `X-Forwarded-Uri`. Both `/_beta-access/*` routes answer
 * 404 unless `betaAccessEnabled` is on (server-only runtime config).
 */
export const BETA_ACCESS_REFRESH_PATH = '/_beta-access/refresh'
export const GOOGLE_LOGIN_PATH = '/auth/google'

/** `NUXT_BETA_ACCESS_ENABLED=true` reaches the runtime config as `true`. */
export const isBetaAccessEnabled = (config: {
  betaAccessEnabled?: unknown
}): boolean => String(config.betaAccessEnabled) === 'true'

/** Comma separated list (`NUXT_BETA_ACCESS_ROLES`) or array; empty grants nobody. */
export const parseBetaAccessRoles = (value: unknown): string[] =>
  (Array.isArray(value) ? value : String(value ?? '').split(','))
    .map(role => String(role).trim())
    .filter(Boolean)

export const hasBetaAccessRole = (
  roles: unknown,
  allowedRoles: readonly string[]
): boolean =>
  Array.isArray(roles) &&
  roles.some(
    role => typeof role === 'string' && allowedRoles.includes(role.trim())
  )

/** Same-origin path to return to after the login, `/` for any unsafe value. */
export const resolveBetaAccessTarget = (candidate: unknown): string =>
  isSafeRedirectTarget(candidate) ? candidate : '/'

export const buildGoogleLoginLocation = (target: string): string =>
  `${GOOGLE_LOGIN_PATH}?redirect=${encodeURIComponent(target)}`

/**
 * Caddy always calls the check with `GET`: the visitor's method comes in
 * `X-Forwarded-Method`. Only a browser navigation is sent to Google; a
 * `fetch` or JSON call gets a 401.
 */
export const isHtmlNavigation = (event: H3Event): boolean => {
  const method = (
    getRequestHeader(event, 'x-forwarded-method') ?? event.method
  ).toUpperCase()
  const accept = getRequestHeader(event, 'accept') ?? ''
  return method === 'GET' && accept.toLowerCase().includes('text/html')
}
