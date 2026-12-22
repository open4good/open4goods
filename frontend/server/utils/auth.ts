import { createHmac, timingSafeEqual } from 'node:crypto'

import type { H3Event } from 'h3'
import { createError, getCookie } from 'h3'
import { useRuntimeConfig } from '#imports'

import { hasAdminAccess, hasAdminReadAccess } from '~~/shared/utils/_roles'

import { isBetaAccessEnabled } from './beta-access'

/**
 * Server-side verification of the HS256 access tokens issued by front-api
 * (front.security.jwt-secret). The frontend only ever decoded this token
 * client-side without checking its signature; routes gating admin-only data
 * must verify it themselves instead of trusting an unverified payload.
 */
interface AccessTokenPayload {
  roles?: string[]
  exp?: number
  /** How the session was opened (front-api `JwtService`): `pwd`, `google-sso` or `service`. */
  amr?: string
  /** `access` on the access tokens alone: front-api signs the refresh tokens with the same key and the same roles. */
  token_use?: string
}

/** `amr` of the read-only service session, issued by front-api on the beta only (GOU-4879). */
const SERVICE_SESSION_AMR = 'service'

const ACCESS_TOKEN_USE = 'access'

const READ_METHODS = new Set(['GET', 'HEAD'])

const base64UrlDecode = (value: string): Buffer =>
  Buffer.from(value, 'base64url')

/**
 * Outcome of an access token check, without throwing: `expired` is only
 * returned for a correctly signed token whose `exp` has passed, so a caller
 * can renew it with the refresh token instead of starting a new login. A
 * token without `token_use=access`, a refresh token above all, is `invalid`
 * whatever its expiry (GOU-4893).
 */
export type AccessTokenCheck =
  | { status: 'valid'; payload: AccessTokenPayload }
  | { status: 'expired' }
  | { status: 'missing' }
  | { status: 'invalid' }

export const checkAccessToken = (
  token: string | undefined,
  secret: string
): AccessTokenCheck => {
  if (!token) return { status: 'missing' }
  if (!secret) return { status: 'invalid' }

  const parts = token.split('.')
  if (parts.length !== 3) return { status: 'invalid' }
  const [headerB64, payloadB64, signatureB64] = parts
  if (!headerB64 || !payloadB64 || !signatureB64) return { status: 'invalid' }

  try {
    const header = JSON.parse(base64UrlDecode(headerB64).toString('utf-8')) as {
      alg?: string
    }
    if (header.alg !== 'HS256') return { status: 'invalid' }

    const expectedSignature = createHmac('sha256', secret)
      .update(`${headerB64}.${payloadB64}`)
      .digest()
    const actualSignature = base64UrlDecode(signatureB64)

    if (
      expectedSignature.length !== actualSignature.length ||
      !timingSafeEqual(expectedSignature, actualSignature)
    ) {
      return { status: 'invalid' }
    }

    const payload = JSON.parse(
      base64UrlDecode(payloadB64).toString('utf-8')
    ) as AccessTokenPayload

    if (payload.token_use !== ACCESS_TOKEN_USE) return { status: 'invalid' }

    if (typeof payload.exp === 'number' && payload.exp * 1000 <= Date.now()) {
      return { status: 'expired' }
    }

    return { status: 'valid', payload }
  } catch {
    return { status: 'invalid' }
  }
}

export const verifyAccessToken = (
  token: string,
  secret: string
): AccessTokenPayload | null => {
  const result = checkAccessToken(token, secret)
  return result.status === 'valid' ? result.payload : null
}

/**
 * `config.jwtSecret` is baked in at build time (process.env.FRONT_SECURITY_JWT_SECRET
 * read in nuxt.config.ts) and Nuxt only overrides it at runtime via NUXT_JWT_SECRET,
 * which frontend-ssr's deployment does not set. Re-read FRONT_SECURITY_JWT_SECRET here
 * so the secret present in the container's runtime env is actually used (GOU-438 review).
 */
export const resolveJwtSecret = (config: { jwtSecret?: string }): string =>
  config.jwtSecret || process.env.FRONT_SECURITY_JWT_SECRET || ''

interface RequireAdminAccessOptions {
  cookieName?: string
  secret?: string
  /**
   * Also accepts a read-only admin session (`ROLE_ADMIN_READ`), for `GET` and `HEAD` only. Off by default: a route
   * opens itself to it one by one (docs/operations/beta-service-login.md).
   */
  allowReadOnlySession?: boolean
}

/** Throws 401/403 unless the request carries a signature-verified admin access token. */
export const requireAdminAccess = (
  event: H3Event,
  options?: RequireAdminAccessOptions
): void => {
  const config = useRuntimeConfig()
  const cookieName =
    options?.cookieName ?? config.public.tokenCookieName ?? 'access_token'
  const secret = options?.secret ?? resolveJwtSecret(config)

  const token = getCookie(event, cookieName)
  if (!token) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Authentication required',
    })
  }

  if (!secret) {
    console.error(
      '[metriks-auth] FRONT_SECURITY_JWT_SECRET is not set: cannot verify admin access tokens'
    )
    throw createError({
      statusCode: 500,
      statusMessage: 'Server misconfiguration',
    })
  }

  const payload = verifyAccessToken(token, secret)
  if (!payload) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Invalid or expired session',
    })
  }

  // A service session is worth nothing outside the beta, even signed with the right key, and never edits, whatever
  // its roles.
  const isServiceSession = payload.amr === SERVICE_SESSION_AMR
  if (isServiceSession && !isBetaAccessEnabled(config)) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Invalid or expired session',
    })
  }

  const canEdit =
    !isServiceSession &&
    hasAdminAccess(payload.roles, { allowedRoles: config.public.editRoles })
  const canRead =
    options?.allowReadOnlySession === true &&
    READ_METHODS.has(event.method) &&
    hasAdminReadAccess(payload.roles)

  if (!canEdit && !canRead) {
    throw createError({
      statusCode: 403,
      statusMessage: 'Forbidden',
    })
  }
}
