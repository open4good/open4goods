import { inspect } from 'node:util'

import { FetchError } from 'ofetch'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  callRoute,
  createRuntimeConfig,
  stubRouteGlobals,
} from '~~/tests/server/beta-access-helpers'

type ServiceHandler = (typeof import('./service.post'))['default']

const TOKEN = 'service-token-that-must-not-leak'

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

/** As ofetch builds it: the request headers, so the token, travel with the error. */
const frontApiError = (status?: number) => {
  const error = new FetchError(`front-api answered ${status}`)
  Object.defineProperty(error, 'options', {
    value: { headers: { 'X-Service-Token': TOKEN } },
    enumerable: true,
  })
  if (status) {
    Object.defineProperty(error, 'response', {
      value: new Response(null, { status }),
    })
  }
  return error
}

describe('POST /auth/service', () => {
  let handler: ServiceHandler
  const consoleError = vi.spyOn(console, 'error')

  const login = (headers: Record<string, string> = {}) =>
    callRoute(handler, '/auth/service', headers, 'POST')

  beforeEach(async () => {
    vi.resetModules()
    vi.unstubAllGlobals()
    fetchMock.mockReset()
    consoleError.mockReset().mockImplementation(() => {})
    Object.assign(runtimeConfig, createRuntimeConfig())
    stubRouteGlobals(
      runtimeConfig as ReturnType<typeof createRuntimeConfig>,
      fetchMock
    )
    handler = (await import('./service.post')).default
  })

  it('sets the access token cookie alone and drops a previous refresh cookie', async () => {
    fetchMock.mockResolvedValue({ accessToken: 'service-access' })

    const response = await login({
      'X-Service-Token': TOKEN,
      cookie: 'refresh_token=previous-session',
    })

    expect(fetchMock).toHaveBeenCalledExactlyOnceWith(
      'http://front-api.test/auth/service',
      { method: 'POST', headers: { 'X-Service-Token': TOKEN } }
    )
    // 204: no body, so no token in it.
    expect(response.status).toBe(204)
    expect(response.cacheControl).toBe('no-store')
    expect(response.setCookie).toEqual([
      'access_token=service-access; Path=/; HttpOnly; SameSite=Lax',
      'refresh_token=; Max-Age=0; Path=/',
    ])
  })

  it('lets front-api answer a call without token', async () => {
    fetchMock.mockRejectedValue(frontApiError(401))

    expect((await login()).status).toBe(401)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith(
      'http://front-api.test/auth/service',
      { method: 'POST', headers: undefined }
    )
  })

  it.each([
    [401, 401],
    [404, 404],
    [500, 502],
    [undefined, 502],
  ])(
    'relays front-api %s as %s, without cookie nor token',
    async (upstream, expected) => {
      fetchMock.mockRejectedValue(frontApiError(upstream))

      const response = await login({ 'X-Service-Token': TOKEN })

      expect(response.status).toBe(expected)
      expect(response.setCookie).toEqual([])
      expect(response.cacheControl).toBe('no-store')
      expect(
        inspect([response.error, consoleError.mock.calls], { depth: 10 })
      ).not.toContain(TOKEN)
    }
  )
})
