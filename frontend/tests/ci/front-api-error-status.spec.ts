import { spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'

import { expect, test, type APIRequestContext } from '@playwright/test'

// The production build holds two copies of ofetch (GOU-4888): Nitro's, and the one of the Vue server bundle.
// `app/plugins/csrf-fetch.ts` puts a client of the second one on `globalThis.$fetch` at the first page render: from
// then on, the errors read by the server routes are no instance of the `FetchError` a route imports. Vitest cannot see
// it (one copy, `$fetch` mocked), hence this check on the build. Own app server: one worker, so that the page and the
// routes share the same process, and the beta gate and Google SSO switched on.
const APP_PORT = Number(process.env.CI_ERROR_STATUS_APP_PORT ?? 4109)
const APP_URL = `http://127.0.0.1:${APP_PORT}`
const STATUSES = [401, 404, 500]
const SESSION = 'access_token=old-access; refresh_token=old-refresh'

/** Sends the code exchange with Google, whose URL is a constant, to the stub. */
const googleTokenRedirect = (stubUrl: string) =>
  `data:text/javascript,${encodeURIComponent(`
    const realFetch = globalThis.fetch
    globalThis.fetch = (input, init) =>
      realFetch(
        String(input) === 'https://oauth2.googleapis.com/token' ? '${stubUrl}/google-token' : input,
        init
      )
  `)}`

let stub: Server
let app: ChildProcess
let appLog = ''
let frontApiStatus = 500
let googleStatus = 200

const answers = async (url: string) => {
  try {
    await fetch(url)
    return true
  } catch {
    return false
  }
}

test.describe('status of a front-api error in the server routes', () => {
  test.beforeAll(async ({ request }) => {
    stub = createServer((req, res) => {
      const isGoogle = req.url === '/google-token'
      const isAuth = req.url?.startsWith('/auth/')
      res.writeHead(isGoogle ? googleStatus : isAuth ? frontApiStatus : 404, {
        'content-type': 'application/json',
      })
      res.end(JSON.stringify(isGoogle ? { id_token: 'id-token' } : {}))
    })
    await new Promise<void>(resolve =>
      stub.listen(0, '127.0.0.1', () => resolve())
    )
    const stubUrl = `http://127.0.0.1:${(stub.address() as AddressInfo).port}`

    expect(
      await answers(APP_URL),
      `port ${APP_PORT} is taken: set CI_ERROR_STATUS_APP_PORT`
    ).toBe(false)
    app = spawn(
      process.execPath,
      ['--import', googleTokenRedirect(stubUrl), '.output/server/index.mjs'],
      {
        // Own process group: the cluster primary does not pass the signal to its worker.
        detached: true,
        env: {
          ...process.env,
          HOST: '127.0.0.1',
          PORT: String(APP_PORT),
          NODE_ENV: 'production',
          // Playwright turns colours on: they would split the log lines read below.
          FORCE_COLOR: '0',
          NITRO_CLUSTER_WORKERS: '1',
          NUXT_API_URL: stubUrl,
          NUXT_BETA_ACCESS_ENABLED: 'true',
          NUXT_PUBLIC_GOOGLE_SSO_ENABLED: 'true',
          NUXT_GOOGLE_OAUTH_CLIENT_ID: 'client-id',
          NUXT_GOOGLE_OAUTH_CLIENT_SECRET: 'client-secret',
          NUXT_GOOGLE_OAUTH_REDIRECT_URI: `${APP_URL}/auth/google/callback`,
        },
      }
    )
    app.stdout?.on('data', chunk => (appLog += chunk))
    app.stderr?.on('data', chunk => (appLog += chunk))
    await expect
      .poll(() => answers(`${APP_URL}/robots.txt`), { timeout: 25000 })
      .toBe(true)

    // The render that replaces `globalThis.$fetch`: without it, the routes read every status.
    expect((await request.get(`${APP_URL}/contact`)).status()).toBe(200)
  })

  test.afterAll(async () => {
    if (app?.pid && app.exitCode === null) {
      const exited = once(app, 'exit')
      process.kill(-app.pid, 'SIGTERM')
      await exited
    }
    stub?.close()
  })

  test.beforeEach(() => {
    appLog = ''
    googleStatus = 200
  })

  const googleCallback = (request: APIRequestContext) => {
    const pending = JSON.stringify({
      state: 'state',
      nonce: 'nonce',
      codeVerifier: 'verifier',
      redirect: '/',
    })
    return request.get(
      `${APP_URL}/auth/google/callback?state=state&code=code`,
      {
        headers: {
          cookie: `google_sso_pending=${encodeURIComponent(pending)}`,
        },
        maxRedirects: 0,
      }
    )
  }

  for (const status of STATUSES) {
    test(`${status} from front-api`, async ({ request }) => {
      frontApiStatus = status

      await test.step('POST /auth/refresh and /auth/logout relay it', async () => {
        for (const path of ['/auth/refresh', '/auth/logout']) {
          const response = await request.post(`${APP_URL}${path}`, {
            headers: { cookie: SESSION },
          })
          expect.soft(response.status(), path).toBe(status)
        }
      })

      await test.step('POST /auth/service relays a refusal, 502 otherwise', async () => {
        const response = await request.post(`${APP_URL}/auth/service`)
        expect.soft(response.status()).toBe(status === 500 ? 502 : status)
        if (status === 500) {
          await expect
            .poll(() => appLog, { timeout: 2000 })
            .toContain('[service-login] front-api call failed { status: 500 }')
        }
      })

      await test.step('GET /_beta-access/refresh drops a refused session only', async () => {
        const response = await request.get(
          `${APP_URL}/_beta-access/refresh?redirect=/`,
          { headers: { cookie: SESSION }, maxRedirects: 0 }
        )
        expect.soft(response.status()).toBe(302)
        const dropped = response
          .headersArray()
          .filter(
            ({ name, value }) =>
              name.toLowerCase() === 'set-cookie' &&
              /^(access|refresh)_token=;/.test(value)
          )
        expect.soft(dropped).toHaveLength(status < 500 ? 2 : 0)
      })

      await test.step('GET /auth/google/callback: 404 stays 404, the rest is a 401', async () => {
        const response = await googleCallback(request)
        expect.soft(response.status()).toBe(status === 404 ? 404 : 401)
      })
    })
  }

  test('404 from Google', async ({ request }) => {
    googleStatus = 404
    expect((await googleCallback(request)).status()).toBe(404)
  })
})
