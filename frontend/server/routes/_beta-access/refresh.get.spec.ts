import { FetchError } from 'ofetch'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  callRoute,
  createRuntimeConfig,
  stubRouteGlobals,
} from '~~/tests/server/beta-access-helpers'

type RefreshHandler = (typeof import('./refresh.get'))['default']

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

const refreshUrl = (redirect: string) =>
  `/_beta-access/refresh?redirect=${encodeURIComponent(redirect)}`

const frontApiError = (status: number) => {
  const error = new FetchError(`front-api answered ${status}`)
  Object.defineProperty(error, 'response', {
    value: new Response(null, { status }),
  })
  return error
}

const cookieNamed = (setCookie: string[], name: string) =>
  setCookie.find(cookie => cookie.startsWith(`${name}=`))

describe('GET /_beta-access/refresh', () => {
  let handler: RefreshHandler

  beforeEach(async () => {
    vi.resetModules()
    vi.unstubAllGlobals()
    fetchMock.mockReset()
    Object.assign(runtimeConfig, createRuntimeConfig())
    stubRouteGlobals(
      runtimeConfig as ReturnType<typeof createRuntimeConfig>,
      fetchMock
    )
    handler = (await import('./refresh.get')).default
  })

  it('answers 404 while betaAccessEnabled is off, without calling front-api', async () => {
    runtimeConfig.betaAccessEnabled = false

    const response = await callRoute(handler, refreshUrl('/blog'), {
      cookie: 'refresh_token=refresh-abc',
    })

    expect(response.status).toBe(404)
    expect(response.setCookie).toEqual([])
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('renews the session cookies and returns to the page', async () => {
    fetchMock.mockResolvedValue({
      accessToken: 'new-access',
      refreshToken: 'new-refresh',
    })

    const response = await callRoute(
      handler,
      refreshUrl('/televiseurs?page=2'),
      { cookie: 'refresh_token=refresh-abc' }
    )

    expect(fetchMock).toHaveBeenCalledWith(
      'http://front-api.test/auth/refresh',
      {
        method: 'POST',
        headers: { cookie: 'refresh-token=refresh-abc' },
        signal: expect.any(AbortSignal),
      }
    )
    expect(response.status).toBe(302)
    expect(response.location).toBe('/televiseurs?page=2')
    expect(response.cacheControl).toBe('no-store')
    expect(cookieNamed(response.setCookie, 'access_token')).toMatch(
      /^access_token=new-access; Path=\/; HttpOnly; SameSite=Lax$/u
    )
    expect(cookieNamed(response.setCookie, 'refresh_token')).toMatch(
      /^refresh_token=new-refresh; Path=\/; HttpOnly; SameSite=Lax$/u
    )
  })

  it('keeps the cookie name of front-api when REFRESH_COOKIE_NAME changes', async () => {
    ;(
      runtimeConfig as ReturnType<typeof createRuntimeConfig>
    ).public.refreshCookieName = 'renamed_refresh'
    fetchMock.mockResolvedValue({
      accessToken: 'new-access',
      refreshToken: 'new-refresh',
    })

    const response = await callRoute(handler, refreshUrl('/blog'), {
      cookie: 'renamed_refresh=refresh-abc',
    })

    expect(fetchMock).toHaveBeenCalledWith(
      'http://front-api.test/auth/refresh',
      expect.objectContaining({
        headers: { cookie: 'refresh-token=refresh-abc' },
      })
    )
    expect(cookieNamed(response.setCookie, 'renamed_refresh')).toContain(
      'new-refresh'
    )
  })

  it('sends the browser to the Google login and drops the cookies when front-api rejects the refresh token', async () => {
    fetchMock.mockRejectedValue(frontApiError(401))
    const consoleErrorSpy = vi
      .spyOn(console, 'error')
      .mockImplementation(() => {})

    const response = await callRoute(handler, refreshUrl('/blog'), {
      cookie: 'refresh_token=refresh-abc',
    })

    expect(response.status).toBe(302)
    expect(response.location).toBe('/auth/google?redirect=%2Fblog')
    expect(cookieNamed(response.setCookie, 'access_token')).toMatch(
      /^access_token=; Max-Age=0; Path=\//u
    )
    expect(cookieNamed(response.setCookie, 'refresh_token')).toMatch(
      /^refresh_token=; Max-Age=0; Path=\//u
    )
    expect(consoleErrorSpy.mock.calls.flat().join(' ')).not.toContain(
      'refresh-abc'
    )
    consoleErrorSpy.mockRestore()
  })

  it('keeps the cookies on a front-api outage but still goes to the Google login', async () => {
    fetchMock.mockRejectedValue(frontApiError(503))
    vi.spyOn(console, 'error').mockImplementation(() => {})

    const response = await callRoute(handler, refreshUrl('/blog'), {
      cookie: 'refresh_token=refresh-abc',
    })

    expect(response.status).toBe(302)
    expect(response.location).toBe('/auth/google?redirect=%2Fblog')
    expect(response.setCookie).toEqual([])
    vi.restoreAllMocks()
  })

  it('goes to the Google login without a refresh cookie', async () => {
    const response = await callRoute(handler, refreshUrl('/blog'))

    expect(response.status).toBe(302)
    expect(response.location).toBe('/auth/google?redirect=%2Fblog')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it.each(['//evil.example', 'https://evil.example', '/\\evil.example'])(
    'falls back to / for the unsafe redirect %s',
    async redirect => {
      fetchMock.mockResolvedValueOnce({
        accessToken: 'new-access',
        refreshToken: 'new-refresh',
      })
      const success = await callRoute(handler, refreshUrl(redirect), {
        cookie: 'refresh_token=refresh-abc',
      })
      const failure = await callRoute(handler, refreshUrl(redirect))

      expect(success.location).toBe('/')
      expect(failure.location).toBe('/auth/google?redirect=%2F')
    }
  )
})
