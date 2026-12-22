import { createHmac } from 'node:crypto'
import { IncomingMessage, ServerResponse } from 'node:http'
import { Socket } from 'node:net'

import type { EventHandler } from 'h3'
import * as h3 from 'h3'
import { vi } from 'vitest'

/**
 * Helpers of the `/_beta-access/*` and service login specs: real h3 events on node's
 * IncomingMessage/ServerResponse, so the specs read the status, Location
 * and Set-Cookie headers the route actually writes.
 */
export const JWT_SECRET = 'test-jwt-secret-at-least-32-characters-long'

/** Signs an access token of front-api; `token_use: undefined` makes it a refresh token. */
export const signAccessToken = (
  payload: Record<string, unknown>,
  secret = JWT_SECRET
): string => {
  const encode = (value: object) =>
    Buffer.from(JSON.stringify(value)).toString('base64url')
  const header = encode({ alg: 'HS256', typ: 'JWT' })
  const body = encode({ token_use: 'access', ...payload })
  const signature = createHmac('sha256', secret)
    .update(`${header}.${body}`)
    .digest('base64url')
  return `${header}.${body}.${signature}`
}

export const inOneHour = () => Math.floor(Date.now() / 1000) + 3600
export const oneHourAgo = () => Math.floor(Date.now() / 1000) - 3600

export const createRuntimeConfig = () => ({
  public: {
    tokenCookieName: 'access_token',
    refreshCookieName: 'refresh_token',
  },
  apiUrl: 'http://front-api.test',
  jwtSecret: JWT_SECRET,
  betaAccessEnabled: true as unknown,
  betaAccessRoles: 'ROLE_BETA_ACCESS' as unknown,
})

/** Nitro auto-imports used by the routes, bound to the real h3 helpers. */
export const stubRouteGlobals = (
  runtimeConfig: ReturnType<typeof createRuntimeConfig>,
  fetchMock: (...args: unknown[]) => unknown
) => {
  vi.stubGlobal('defineEventHandler', h3.defineEventHandler)
  vi.stubGlobal('useRuntimeConfig', () => runtimeConfig)
  vi.stubGlobal('createError', h3.createError)
  vi.stubGlobal('getCookie', h3.getCookie)
  vi.stubGlobal('getQuery', h3.getQuery)
  vi.stubGlobal('getRequestHeader', h3.getRequestHeader)
  vi.stubGlobal('setResponseHeader', h3.setResponseHeader)
  vi.stubGlobal('sendNoContent', h3.sendNoContent)
  vi.stubGlobal('sendRedirect', h3.sendRedirect)
  vi.stubGlobal('$fetch', fetchMock)
}

export interface RouteResponse {
  status: number
  location?: string
  setCookie: string[]
  cacheControl?: string
  /** What the route threw, to check that it carries no secret. */
  error?: unknown
}

export const callRoute = async (
  handler: EventHandler,
  url: string,
  headers: Record<string, string> = {},
  method = 'GET'
): Promise<RouteResponse> => {
  const req = new IncomingMessage(new Socket())
  req.method = method
  req.url = url
  req.headers = Object.fromEntries(
    Object.entries(headers).map(([name, value]) => [name.toLowerCase(), value])
  )
  const res = new ServerResponse(req)
  const event = h3.createEvent(req, res)

  let status: number
  let error: unknown
  try {
    await handler(event)
    status = res.statusCode
  } catch (err) {
    error = err
    status = (err as { statusCode?: number }).statusCode ?? 500
  }

  const setCookie = res.getHeader('set-cookie')
  return {
    status,
    location: res.getHeader('location') as string | undefined,
    setCookie: Array.isArray(setCookie) ? setCookie : [],
    cacheControl: res.getHeader('cache-control') as string | undefined,
    error,
  }
}
