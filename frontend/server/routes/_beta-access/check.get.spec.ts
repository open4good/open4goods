import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  JWT_SECRET,
  callRoute,
  createRuntimeConfig,
  inOneHour,
  oneHourAgo,
  signAccessToken,
  stubRouteGlobals,
} from '~~/tests/server/beta-access-helpers'

type CheckHandler = (typeof import('./check.get'))['default']

const runtimeConfig = vi.hoisted(() => ({}) as Record<string, unknown>)
const fetchMock = vi.hoisted(() => vi.fn())

vi.mock('#imports', async importOriginal => ({
  ...(await importOriginal<Record<string, unknown>>()),
  ...(await import('h3')),
  useRuntimeConfig: () => runtimeConfig,
  $fetch: fetchMock,
}))

vi.mock('nuxt/app', () => ({ useRuntimeConfig: () => runtimeConfig }))
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const CHECK_URL = '/_beta-access/check'
const BROWSER_NAVIGATION = {
  accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
  'x-forwarded-method': 'GET',
  'x-forwarded-uri': '/televiseurs?page=2',
}

const accessCookie = (token: string, withRefresh = false) =>
  `access_token=${token}${withRefresh ? '; refresh_token=refresh-abc' : ''}`

describe('GET /_beta-access/check', () => {
  let handler: CheckHandler

  beforeEach(async () => {
    vi.resetModules()
    vi.unstubAllGlobals()
    Object.assign(runtimeConfig, createRuntimeConfig())
    stubRouteGlobals(
      runtimeConfig as ReturnType<typeof createRuntimeConfig>,
      fetchMock
    )
    handler = (await import('./check.get')).default
  })

  it.each([false, undefined, 'false', ''])(
    'answers 404 while betaAccessEnabled is %s',
    async flag => {
      runtimeConfig.betaAccessEnabled = flag
      const token = signAccessToken({
        roles: ['ROLE_BETA_ACCESS'],
        exp: inOneHour(),
      })

      const response = await callRoute(handler, CHECK_URL, {
        ...BROWSER_NAVIGATION,
        cookie: accessCookie(token),
      })

      expect(response.status).toBe(404)
      expect(response.location).toBeUndefined()
    }
  )

  it('lets a valid session with the beta role through (204, not cached)', async () => {
    const token = signAccessToken({
      roles: ['ROLE_USER', 'ROLE_BETA_ACCESS'],
      exp: inOneHour(),
    })

    const response = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      cookie: accessCookie(token),
    })

    expect(response.status).toBe(204)
    expect(response.location).toBeUndefined()
    expect(response.cacheControl).toBe('no-store')
  })

  it('reads the roles from NUXT_BETA_ACCESS_ROLES (comma separated)', async () => {
    runtimeConfig.betaAccessRoles = 'ROLE_QA, ROLE_TESTER'
    const token = signAccessToken({ roles: ['ROLE_TESTER'], exp: inOneHour() })

    const response = await callRoute(handler, CHECK_URL, {
      cookie: accessCookie(token),
    })

    expect(response.status).toBe(204)
  })

  it('sends an expired session with a refresh cookie to /_beta-access/refresh', async () => {
    const token = signAccessToken({
      roles: ['ROLE_BETA_ACCESS'],
      exp: oneHourAgo(),
    })

    const response = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      cookie: accessCookie(token, true),
    })

    expect(response.status).toBe(302)
    expect(response.location).toBe(
      `/_beta-access/refresh?redirect=${encodeURIComponent('/televiseurs?page=2')}`
    )
  })

  it('sends a refresh cookie without access token to /_beta-access/refresh', async () => {
    const response = await callRoute(handler, CHECK_URL, {
      'x-forwarded-uri': '/blog',
      cookie: 'refresh_token=refresh-abc',
    })

    expect(response.status).toBe(302)
    expect(response.location).toBe('/_beta-access/refresh?redirect=%2Fblog')
  })

  it('sends a browser navigation without session to the Google login', async () => {
    const response = await callRoute(handler, CHECK_URL, BROWSER_NAVIGATION)

    expect(response.status).toBe(302)
    expect(response.location).toBe(
      `/auth/google?redirect=${encodeURIComponent('/televiseurs?page=2')}`
    )
  })

  it('does not renew a token signed with another key', async () => {
    const forged = signAccessToken(
      { roles: ['ROLE_BETA_ACCESS'], exp: inOneHour() },
      'another-secret-at-least-32-characters-long'
    )

    const response = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      cookie: accessCookie(forged, true),
    })

    expect(response.status).toBe(302)
    expect(response.location).toMatch(/^\/auth\/google\?redirect=/u)
  })

  it('refuses a refresh token sent as access token, and does not renew it', async () => {
    const refreshToken = signAccessToken({
      roles: ['ROLE_BETA_ACCESS'],
      token_use: undefined,
      exp: inOneHour(),
    })
    const cookie = accessCookie(refreshToken, true)

    const page = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      cookie,
    })
    const json = await callRoute(handler, CHECK_URL, {
      accept: 'application/json',
      cookie,
    })

    expect(page.status).toBe(302)
    expect(page.location).toMatch(/^\/auth\/google\?redirect=/u)
    expect(json.status).toBe(401)
  })

  it('refuses a valid session without the beta role (403)', async () => {
    const token = signAccessToken({
      roles: ['ROLE_SITEEDITOR', 'XWIKIADMINGROUP'],
      exp: inOneHour(),
    })

    const response = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      cookie: accessCookie(token, true),
    })

    expect(response.status).toBe(403)
    expect(response.location).toBeUndefined()
  })

  it('refuses every role when NUXT_BETA_ACCESS_ROLES is empty (403)', async () => {
    runtimeConfig.betaAccessRoles = ''
    const token = signAccessToken({
      roles: ['ROLE_BETA_ACCESS'],
      exp: inOneHour(),
    })

    const response = await callRoute(handler, CHECK_URL, {
      cookie: accessCookie(token),
    })

    expect(response.status).toBe(403)
  })

  it('answers 401 to an anonymous fetch or JSON call', async () => {
    const response = await callRoute(handler, CHECK_URL, {
      accept: 'application/json',
      'x-forwarded-method': 'GET',
      'x-forwarded-uri': '/api/products/123',
    })

    expect(response.status).toBe(401)
    expect(response.location).toBeUndefined()
  })

  it('answers 401 to an anonymous non-GET request even when it accepts HTML', async () => {
    const response = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      'x-forwarded-method': 'POST',
    })

    expect(response.status).toBe(401)
  })

  it('answers 500 without the JWT secret instead of letting anyone in', async () => {
    runtimeConfig.jwtSecret = ''
    vi.stubEnv('FRONT_SECURITY_JWT_SECRET', '')
    const consoleErrorSpy = vi
      .spyOn(console, 'error')
      .mockImplementation(() => {})
    const token = signAccessToken({
      roles: ['ROLE_BETA_ACCESS'],
      exp: inOneHour(),
    })

    const response = await callRoute(handler, CHECK_URL, {
      cookie: accessCookie(token),
    })

    expect(response.status).toBe(500)
    expect(consoleErrorSpy.mock.calls.flat().join(' ')).not.toContain(
      JWT_SECRET
    )
    consoleErrorSpy.mockRestore()
    vi.unstubAllEnvs()
  })

  it.each([
    '//evil.example',
    'https://evil.example',
    'https://evil.example/televiseurs',
    '/\\evil.example',
    'javascript:alert(1)',
  ])('falls back to / for the unsafe X-Forwarded-Uri %s', async uri => {
    const google = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      'x-forwarded-uri': uri,
    })
    const refresh = await callRoute(handler, CHECK_URL, {
      ...BROWSER_NAVIGATION,
      'x-forwarded-uri': uri,
      cookie: 'refresh_token=refresh-abc',
    })

    expect(google.location).toBe('/auth/google?redirect=%2F')
    expect(refresh.location).toBe('/_beta-access/refresh?redirect=%2F')
  })

  it('falls back to / without X-Forwarded-Uri', async () => {
    const { 'x-forwarded-uri': _uri, ...headers } = BROWSER_NAVIGATION

    const response = await callRoute(handler, CHECK_URL, headers)

    expect(response.location).toBe('/auth/google?redirect=%2F')
  })
})
