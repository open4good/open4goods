import { inspect } from 'node:util'

import { describe, expect, it, vi } from 'vitest'

import {
  prepareBetaContext,
  SERVICE_LOGIN_URL,
  type BetaBrowserContext,
} from './beta-session'

const BETA_PAGE = 'https://beta.nudger.fr/metriks'
const ENV = {
  BETA_ACCESS_TOKEN: 'access-secret',
  NUDGER_BETA_SERVICE_TOKEN: 'service-secret',
}

const fakeContext = (
  post: BetaBrowserContext['request']['post'] = async () => ({
    status: () => 204,
  })
) => ({
  route: vi.fn<BetaBrowserContext['route']>(async () => {}),
  request: { post: vi.fn(post) },
})

describe('prepareBetaContext', () => {
  it('opens the service session on the beta, without following a redirect', async () => {
    const context = fakeContext()
    await prepareBetaContext(context, BETA_PAGE, ENV)

    expect(context.request.post).toHaveBeenCalledExactlyOnceWith(
      SERVICE_LOGIN_URL,
      {
        headers: {
          'X-Nudger-Beta-Access': 'access-secret',
          'X-Service-Token': 'service-secret',
        },
        maxRedirects: 0,
      }
    )
  })

  it('sends the service token nowhere for another origin, nor without the variable', async () => {
    const context = fakeContext()
    await prepareBetaContext(context, 'https://nudger.fr/metriks', ENV)
    await prepareBetaContext(context, 'https://beta.nudger.fr.evil.test/', ENV)
    await prepareBetaContext(context, BETA_PAGE, { BETA_ACCESS_TOKEN: 'a' })

    expect(context.request.post).not.toHaveBeenCalled()
  })

  it('adds the access header, never the service token, to the beta requests only', async () => {
    const context = fakeContext()
    await prepareBetaContext(context, BETA_PAGE, ENV)

    const [matches, handler] = context.route.mock.calls[0]!
    expect(matches(new URL(BETA_PAGE))).toBe(true)
    expect(matches(new URL('https://plausible.io/js'))).toBe(false)
    const proceed = vi.fn(async () => {})
    await handler({
      request: () => ({ headers: () => ({ accept: '*/*' }) }),
      continue: proceed,
    })
    expect(proceed).toHaveBeenCalledWith({
      headers: { accept: '*/*', 'X-Nudger-Beta-Access': 'access-secret' },
    })
  })

  it.each([
    ['a refusal', async () => ({ status: () => 401 }), 'HTTP 401'],
    [
      'a Playwright error, which lists the request headers',
      async () => {
        throw new Error(
          'connect ECONNREFUSED\n  - X-Service-Token: service-secret'
        )
      },
      'no response',
    ],
  ])('fails on %s without the token', async (_label, post, message) => {
    const error = await prepareBetaContext(
      fakeContext(post),
      BETA_PAGE,
      ENV
    ).catch((e: unknown) => e)

    expect(error).toMatchObject({
      message: `Beta service login failed: ${message}`,
    })
    expect(inspect(error)).not.toMatch(/service-secret|access-secret/)
  })
})
