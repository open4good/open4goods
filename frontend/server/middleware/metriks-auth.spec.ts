import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  callRoute,
  createRuntimeConfig,
  inOneHour,
  oneHourAgo,
  signAccessToken,
  stubRouteGlobals,
} from '~~/tests/server/beta-access-helpers'

type MetriksAuth = (typeof import('./metriks-auth'))['default']

const runtimeConfig = vi.hoisted(() => ({}) as Record<string, unknown>)

vi.mock('#imports', () => ({ useRuntimeConfig: () => runtimeConfig }))
vi.mock('nuxt/app', () => ({ useRuntimeConfig: () => runtimeConfig }))
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const serviceToken = (payload: Record<string, unknown> = {}) =>
  signAccessToken({
    sub: 'qa-service',
    amr: 'service',
    roles: ['ROLE_ADMIN_READ'],
    exp: inOneHour(),
    ...payload,
  })

// Read-only service session of the beta (GOU-4879) on the /metriks data routes.
describe('metriks-auth middleware', () => {
  let middleware: MetriksAuth

  const call = async (method: string, path: string, token?: string) =>
    (
      await callRoute(
        middleware,
        path,
        token ? { cookie: `access_token=${token}` } : {},
        method
      )
    ).status

  beforeEach(async () => {
    vi.resetModules()
    vi.unstubAllGlobals()
    Object.assign(runtimeConfig, createRuntimeConfig())
    stubRouteGlobals(
      runtimeConfig as ReturnType<typeof createRuntimeConfig>,
      vi.fn()
    )
    middleware = (await import('./metriks-auth')).default
  })

  it('lets a service session read, and only read', async () => {
    expect(await call('GET', '/api/metriks/live', serviceToken())).toBe(200)
    expect(await call('HEAD', '/api/metriks/live', serviceToken())).toBe(200)
    for (const method of ['POST', 'PUT', 'PATCH', 'DELETE']) {
      expect(await call(method, '/api/metriks/live', serviceToken())).toBe(403)
    }
  })

  it('answers 401 without a session and with an expired one', async () => {
    expect(await call('GET', '/api/metriks/live')).toBe(401)
    expect(
      await call(
        'GET',
        '/api/metriks/live',
        serviceToken({ exp: oneHourAgo() })
      )
    ).toBe(401)
  })

  it.each([false, 'false', undefined])(
    'refuses a service session signed with the right key when betaAccessEnabled is %s',
    async betaAccessEnabled => {
      runtimeConfig.betaAccessEnabled = betaAccessEnabled

      expect(await call('GET', '/api/metriks/live', serviceToken())).toBe(401)
      // Not even with an editor role, which front-api never gives it.
      expect(
        await call(
          'GET',
          '/api/metriks/live',
          serviceToken({ roles: ['ROLE_SITEEDITOR'] })
        )
      ).toBe(401)
    }
  )

  it('never counts the roles of a service session as editor roles', async () => {
    const token = serviceToken({
      roles: ['ROLE_ADMIN_READ', 'ROLE_SITEEDITOR'],
    })

    expect(await call('GET', '/api/metriks/live', token)).toBe(200)
    expect(await call('POST', '/api/metriks/live', token)).toBe(403)
  })

  it('keeps the editor access, beta or not', async () => {
    runtimeConfig.betaAccessEnabled = false
    const editor = signAccessToken({
      amr: 'google-sso',
      roles: ['ROLE_SITEEDITOR'],
      exp: inOneHour(),
    })

    expect(await call('GET', '/api/metriks/live', editor)).toBe(200)
    expect(await call('POST', '/api/metriks/live', editor)).toBe(200)
  })
})
