import type { H3Event } from 'h3'

import { checkAccessToken, resolveJwtSecret } from '../../utils/auth'
import {
  BETA_ACCESS_REFRESH_PATH,
  buildGoogleLoginLocation,
  hasBetaAccessRole,
  isBetaAccessEnabled,
  isHtmlNavigation,
  parseBetaAccessRoles,
  resolveBetaAccessTarget,
} from '../../utils/beta-access'

/**
 * Called by Caddy's `forward_auth` on every request to beta.nudger.fr
 * (GOU-3900): 204 lets the request through, any other response is sent back
 * to the visitor as is.
 */
export default defineEventHandler((event: H3Event) => {
  const config = useRuntimeConfig()

  if (!isBetaAccessEnabled(config)) {
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  setResponseHeader(event, 'Cache-Control', 'no-store')

  const secret = resolveJwtSecret(config)
  if (!secret) {
    console.error(
      '[beta-access] FRONT_SECURITY_JWT_SECRET is not set: cannot verify access tokens'
    )
    throw createError({
      statusCode: 500,
      statusMessage: 'Server misconfiguration',
    })
  }

  const access = checkAccessToken(
    getCookie(event, config.public.tokenCookieName),
    secret
  )

  if (access.status === 'valid') {
    if (
      hasBetaAccessRole(
        access.payload.roles,
        parseBetaAccessRoles(config.betaAccessRoles)
      )
    ) {
      return sendNoContent(event, 204)
    }

    throw createError({ statusCode: 403, statusMessage: 'Forbidden' })
  }

  const target = resolveBetaAccessTarget(
    getRequestHeader(event, 'x-forwarded-uri')
  )

  // A forged, foreign-key or refresh token is not renewed: only a missing or expired
  // one, as front-api's refresh token outlives the 15 min access token.
  if (
    (access.status === 'expired' || access.status === 'missing') &&
    getCookie(event, config.public.refreshCookieName)
  ) {
    return sendRedirect(
      event,
      `${BETA_ACCESS_REFRESH_PATH}?redirect=${encodeURIComponent(target)}`,
      302
    )
  }

  if (isHtmlNavigation(event)) {
    return sendRedirect(event, buildGoogleLoginLocation(target), 302)
  }

  throw createError({
    statusCode: 401,
    statusMessage: 'Authentication required',
  })
})
