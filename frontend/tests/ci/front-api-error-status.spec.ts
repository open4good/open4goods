import { spawn, type ChildProcess } from 'node:child_process'
import { createHmac } from 'node:crypto'
import { once } from 'node:events'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'

import {
  expect,
  test,
  type APIRequestContext,
  type APIResponse,
  type BrowserContext,
  type Page,
} from '@playwright/test'

// The production build holds two copies of ofetch (GOU-4888): Nitro's, and the one of the Vue server bundle. The
// errors of a `$fetch` client of the second one are no instance of the `FetchError` a route imports. Vitest cannot see
// it (one copy, `$fetch` mocked), hence this check on the build. Own app server: one worker, so that the page and the
// routes share the same process, and the beta gate and Google SSO switched on.
const APP_PORT = Number(process.env.CI_ERROR_STATUS_APP_PORT ?? 4109)
const APP_URL = `http://127.0.0.1:${APP_PORT}`
const STATUSES = [401, 404, 500]
/** `frontApiStatus` of a front-api that closes the connection without an answer. */
const NETWORK_FAILURE = 0
const SESSION = 'access_token=old-access; refresh_token=old-refresh'
const MINUTE = 60_000

/** Ends every session token below: no response, page or log may hold it. */
const TOKEN_MARK = 'signature-of-a-session-token'

/** Token as front-api signs them; the page render reads it without checking its signature. */
const sessionToken = (username: string, expiresIn: number) =>
  [
    { alg: 'HS256' },
    {
      sub: username,
      roles: ['ROLE_BETA_ACCESS'],
      exp: Math.floor((Date.now() + expiresIn) / 1000),
    },
  ]
    .map(part => Buffer.from(JSON.stringify(part)).toString('base64url'))
    .concat(TOKEN_MARK)
    .join('.')

const JWT_SECRET = 'jwt-secret-of-this-spec'
const JWT = /eyJ[\w-]+\.eyJ/

/** Access token that the server routes accept too: they check its signature and its use. */
const signedAccessToken = (roles: string[], expiresIn: number) => {
  const content = [
    { alg: 'HS256' },
    {
      sub: 'signed',
      roles,
      token_use: 'access',
      exp: Math.floor((Date.now() + expiresIn) / 1000),
    },
  ]
    .map(part => Buffer.from(JSON.stringify(part)).toString('base64url'))
    .join('.')
  const signature = createHmac('sha256', JWT_SECRET).update(content)
  return `${content}.${signature.digest('base64url')}`
}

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
/** Cookie header of each `POST /auth/refresh` received by front-api. */
let refreshCookies: string[] = []
let renewedTokens = {}
/** Holds the answers of front-api to a refresh while pending. */
let refreshHold = Promise.resolve()
/** Status of front-api for the editor questions: 404 when the feature is off. */
let questionsStatus = 200
/** Authorization header of each editor call received by front-api. */
let editorTokens: string[] = []

const QUESTION = {
  id: 'q1',
  question: 'Quelle taille pour mon salon ?',
  verticalId: 'tv',
  status: 'awaiting_review',
}

/** Session cookies deleted by a response. */
const droppedCookies = (response: APIResponse) =>
  response
    .headersArray()
    .filter(
      ({ name, value }) =>
        name.toLowerCase() === 'set-cookie' &&
        /^(access|refresh)_token=;/.test(value)
    )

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
    stub = createServer(async (req, res) => {
      const isGoogle = req.url === '/google-token'
      const isAuth = req.url?.startsWith('/auth/')
      const isRefresh = req.url === '/auth/refresh'
      if (isRefresh) {
        refreshCookies.push(req.headers.cookie ?? '')
        await refreshHold
      }
      if (isAuth && frontApiStatus === NETWORK_FAILURE) {
        req.socket.destroy()
        return
      }
      // No category: a page that does not exist is a 404, as with the real API.
      if (req.url?.split('?')[0] === '/category') {
        res.writeHead(200, { 'content-type': 'application/json' })
        res.end('[]')
        return
      }
      if (req.url?.startsWith('/questions/editor')) {
        editorTokens.push(req.headers.authorization ?? '')
        res.writeHead(questionsStatus, { 'content-type': 'application/json' })
        res.end(
          JSON.stringify(
            questionsStatus !== 200
              ? {}
              : req.url.startsWith('/questions/editor/')
                ? QUESTION
                : { data: [QUESTION] }
          )
        )
        return
      }
      res.writeHead(isGoogle ? googleStatus : isAuth ? frontApiStatus : 404, {
        'content-type': 'application/json',
      })
      res.end(
        JSON.stringify(
          isGoogle
            ? { id_token: 'id-token' }
            : isRefresh && frontApiStatus === 200
              ? renewedTokens
              : {}
        )
      )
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
          NUXT_JWT_SECRET: JWT_SECRET,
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

    // A page render first: it must not change the client of the routes (GOU-4961).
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
    refreshCookies = []
    refreshHold = Promise.resolve()
    questionsStatus = 200
    editorTokens = []
  })

  test.afterEach(() => {
    expect(appLog).not.toContain(TOKEN_MARK)
    expect(appLog).not.toMatch(JWT)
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
          // A refused session goes, an outage keeps it (GOU-4887); a logout always drops it.
          expect
            .soft(droppedCookies(response), path)
            .toHaveLength(path === '/auth/refresh' && status === 500 ? 0 : 2)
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
        expect.soft(droppedCookies(response)).toHaveLength(status < 500 ? 2 : 0)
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

  // Renewal of a session in the browser, without reload (GOU-4887): the cookies are httpOnly, so the page only knows
  // the expiry rendered by the server.
  test.describe('session renewal in the browser', () => {
    let refreshRequests = 0

    test.beforeEach(async ({ page }) => {
      frontApiStatus = 200
      renewedTokens = {
        accessToken: sessionToken('renewed', 120 * MINUTE),
        refreshToken: sessionToken('renewed', 7 * 24 * 60 * MINUTE),
      }
      refreshRequests = 0
      page.on('request', request => {
        if (
          request.method() === 'POST' &&
          new URL(request.url()).pathname === '/auth/refresh'
        ) {
          refreshRequests++
        }
      })
      await page.clock.install()
    })

    const account = (page: Page) =>
      page.getByTestId('hero-account-menu-activator')

    /** Opens a page with these session cookies, and marks it to detect a reload. */
    const open = async (
      page: Page,
      context: BrowserContext,
      cookies: { access_token?: string; refresh_token?: string }
    ) => {
      const session = Object.entries(cookies).map(([name, value]) => ({
        name,
        value,
        url: APP_URL,
        httpOnly: true,
      }))
      if (session.length) {
        await context.addCookies(session)
      }
      const response = await page.goto(`${APP_URL}/contact`)
      const html = (await response?.text()) ?? ''
      expect(html).toContain('</html>')
      expect(html).not.toContain(TOKEN_MARK)
      await page.evaluate(() => document.body.setAttribute('data-kept', ''))
      return response?.headers()['cache-control']
    }

    const expectNoReload = (page: Page) =>
      expect(page.locator('body[data-kept]')).toHaveCount(1)

    const sessionCookies = async (context: BrowserContext) =>
      Object.fromEntries(
        (await context.cookies())
          .filter(({ name }) => /^(access|refresh)_token$/.test(name))
          .map(({ name, value }) => [name, value])
      )

    const oldRefreshToken = sessionToken('before', 24 * 60 * MINUTE)
    const renewedCookies = () => ({
      access_token: (renewedTokens as { accessToken: string }).accessToken,
      refresh_token: (renewedTokens as { refreshToken: string }).refreshToken,
    })

    test('access token expired before the page opens', async ({
      page,
      context,
    }) => {
      let answer = () => {}
      refreshHold = new Promise(resolve => (answer = resolve))
      const refreshed = page.waitForResponse('**/auth/refresh')
      const cacheControl = await open(page, context, {
        access_token: sessionToken('before', -MINUTE),
        refresh_token: oldRefreshToken,
      })
      expect(cacheControl).toBe('private, no-store')
      await expect(account(page)).toHaveText('before')

      // The next checks do not send a second call while the first one is pending.
      await expect.poll(() => refreshCookies.length).toBe(1)
      await page.clock.runFor(5 * MINUTE)
      answer()

      await expect(account(page)).toHaveText('renewed')
      const body = await (await refreshed).text()
      expect(body).not.toContain(TOKEN_MARK)
      expect(Object.keys(JSON.parse(body)).sort()).toEqual([
        'expiresAt',
        'isLoggedIn',
        'roles',
        'username',
      ])
      expect(refreshCookies).toEqual([`refresh-token=${oldRefreshToken}`])
      expect(await sessionCookies(context)).toEqual(renewedCookies())

      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(1)
      await expectNoReload(page)
    })

    test('access token expiring while the page is open', async ({
      page,
      context,
    }) => {
      await open(page, context, {
        access_token: sessionToken('before', 10 * MINUTE),
        refresh_token: oldRefreshToken,
      })
      await expect(account(page)).toHaveText('before')
      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(0)

      await page.clock.runFor(6 * MINUTE)
      await expect(account(page)).toHaveText('renewed')
      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(1)
      expect(await sessionCookies(context)).toEqual(renewedCookies())
      await expectNoReload(page)
    })

    test('refresh token alone', async ({ page, context }) => {
      const cacheControl = await open(page, context, {
        refresh_token: oldRefreshToken,
      })
      expect(cacheControl).toBe('private, no-store')
      await expect(account(page)).toHaveText('renewed')
      expect(refreshRequests).toBe(1)
      await expectNoReload(page)
    })

    test('outage, then renewal at the next tick', async ({ page, context }) => {
      frontApiStatus = NETWORK_FAILURE
      const session = {
        access_token: sessionToken('before', -MINUTE),
        refresh_token: oldRefreshToken,
      }
      const statuses: number[] = []
      page.on('response', response => {
        if (response.url() === `${APP_URL}/auth/refresh`) {
          statuses.push(response.status())
        }
      })
      await open(page, context, session)
      await expect.poll(() => statuses).toEqual([502])

      frontApiStatus = 503
      await page.clock.runFor(MINUTE)
      await expect.poll(() => statuses).toEqual([502, 503])
      await expect(account(page)).toHaveText('before')
      expect(await sessionCookies(context)).toEqual(session)

      frontApiStatus = 200
      await page.clock.runFor(MINUTE)
      await expect(account(page)).toHaveText('renewed')
      expect(refreshRequests).toBe(3)
      await expectNoReload(page)
    })

    test('refresh token refused', async ({ page, context }) => {
      frontApiStatus = 401
      await open(page, context, {
        access_token: sessionToken('before', -MINUTE),
        refresh_token: oldRefreshToken,
      })
      await expect.poll(() => refreshRequests).toBe(1)
      await expect(account(page)).toHaveCount(0)
      expect(await sessionCookies(context)).toEqual({})

      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(1)
      await expectNoReload(page)
    })

    test('session without refresh token (POST /auth/service)', async ({
      page,
      context,
    }) => {
      await open(page, context, {
        access_token: sessionToken('service', 2 * MINUTE),
      })
      await expect(account(page)).toHaveText('service')
      await page.clock.runFor(3 * MINUTE)
      await expect(account(page)).toHaveCount(0)
      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(1)
      expect(refreshCookies).toEqual([])

      // Opened again once expired: nothing can renew it, so no call at all.
      await context.clearCookies()
      await open(page, context, {
        access_token: sessionToken('service', -MINUTE),
      })
      await page.clock.runFor(5 * MINUTE)
      await expect(account(page)).toHaveCount(0)
      expect(refreshRequests).toBe(1)
    })

    test('beta gate, which sends the call to /_beta-access/refresh', async ({
      page,
      context,
    }) => {
      // As Caddy with the answer of `/_beta-access/check` while the access token is expired. The browser ends on
      // `GET /auth/refresh`, a 404, with renewed cookies: no refusal.
      await page.route(
        '**/auth/refresh',
        route =>
          route.fulfill({
            status: 302,
            headers: {
              location: '/_beta-access/refresh?redirect=%2Fauth%2Frefresh',
            },
          }),
        { times: 1 }
      )
      const redirected = page.waitForResponse(
        response =>
          response.url() === `${APP_URL}/auth/refresh` &&
          response.request().method() === 'GET'
      )
      await open(page, context, {
        access_token: sessionToken('before', -MINUTE),
        refresh_token: oldRefreshToken,
      })
      expect((await redirected).status()).toBe(404)
      expect(await sessionCookies(context)).toEqual(renewedCookies())
      await expect(account(page)).toHaveText('before')

      await page.clock.runFor(MINUTE)
      await expect(account(page)).toHaveText('renewed')
      await expectNoReload(page)
    })

    test('anonymous visitor', async ({ page, context }) => {
      const cacheControl = await open(page, context, {})
      expect(cacheControl).toMatch(/^public, /)
      // Without the hydration, neither the state nor « no call » below would mean anything.
      await expect
        .poll(() =>
          page.evaluate(
            () =>
              (
                document.querySelector('#__nuxt') as unknown as {
                  __vue_app__?: { $nuxt?: { isHydrating?: boolean } }
                } | null
              )?.__vue_app__?.$nuxt?.isHydrating
          )
        )
        .toBe(false)
      const authState = await page.evaluate(() => {
        const root = document.querySelector('#__nuxt') as unknown as {
          __vue_app__: {
            config: {
              globalProperties: {
                $pinia: { state: { value: { auth: unknown } } }
              }
            }
          }
        }
        return root.__vue_app__.config.globalProperties.$pinia.state.value.auth
      })
      expect(authState).toEqual({
        roles: [],
        isLoggedIn: false,
        username: null,
        expiresAt: null,
      })
      await page.clock.runFor(5 * MINUTE)
      expect(refreshRequests).toBe(0)
      await expect(account(page)).toHaveCount(0)
    })
  })

  // The page answers 403 from the session read by the server, hence `/admin/**` rendered there (GOU-4906).
  test.describe('/admin/questions opened directly', () => {
    const EDITOR = ['ROLE_SITEEDITOR']
    const refresh_token = sessionToken('editor', 24 * 60 * MINUTE)
    const HTML = { accept: 'text/html' }

    const renewAs = (roles: string[]) => {
      frontApiStatus = 200
      renewedTokens = {
        accessToken: signedAccessToken(roles, 15 * MINUTE),
        refreshToken: sessionToken('renewed', 7 * 24 * 60 * MINUTE),
      }
    }

    const cookieHeader = (cookies: Record<string, string>) =>
      Object.entries(cookies)
        .map(([name, value]) => `${name}=${value}`)
        .join('; ')

    /** Never in a shared cache nor in an index, whoever opens it. */
    const expectPrivatePage = (
      headers: Record<string, string>,
      html: string
    ) => {
      expect.soft(headers['cache-control']).toMatch(/^(private, )?no-store$/)
      expect.soft(headers['cloudflare-cdn-cache-control']).toBeUndefined()
      expect.soft(html).toMatch(/<meta name="robots" content="noindex/)
      expect.soft(html).not.toMatch(JWT)
      expect.soft(html).not.toContain(TOKEN_MARK)
    }

    const collectErrors = (page: Page) => {
      const errors: string[] = []
      page.on('pageerror', error => errors.push(error.message))
      page.on('console', message => {
        if (/hydration/i.test(message.text())) errors.push(message.text())
      })
      return errors
    }

    /** The page as the server sent it, then its list once loaded in the browser. */
    const expectEditorPage = async (
      page: Page,
      response: Awaited<ReturnType<Page['goto']>>
    ) => {
      expect(response?.status()).toBe(200)
      const html = (await response?.text()) ?? ''
      expectPrivatePage(response?.headers() ?? {}, html)
      expect(html).toContain('data-test="questions-editor"')
      // The list loads in the browser: until then the server HTML must not say that no question is waiting.
      expect(html).not.toContain('Aucune question en attente')
      await expect(page.getByText(QUESTION.question)).toBeVisible()
      await expect(page.getByRole('alert')).toHaveCount(0)
    }

    const openWith = async (
      page: Page,
      context: BrowserContext,
      cookies: Record<string, string>
    ) => {
      await context.addCookies(
        Object.entries(cookies).map(([name, value]) => ({
          name,
          value,
          url: APP_URL,
          httpOnly: true,
        }))
      )
      return page.goto(`${APP_URL}/admin/questions`)
    }

    test('editor: opened, then reloaded', async ({ page, context }) => {
      const errors = collectErrors(page)
      const access_token = signedAccessToken(EDITOR, 15 * MINUTE)
      await expectEditorPage(
        page,
        await openWith(page, context, { access_token, refresh_token })
      )
      await expectEditorPage(page, await page.reload())
      expect(new Set(editorTokens)).toEqual(new Set([`Bearer ${access_token}`]))
      expect(refreshCookies).toEqual([])
      expect(errors).toEqual([])
    })

    for (const [name, expired] of [
      ['expired', { access_token: signedAccessToken(EDITOR, -MINUTE) }],
      ['missing', {}],
    ] as const) {
      test(`editor, access token ${name}: renewed before the render`, async ({
        page,
        context,
      }) => {
        renewAs(EDITOR)
        const errors = collectErrors(page)
        await expectEditorPage(
          page,
          await openWith(page, context, { ...expired, refresh_token })
        )
        const { accessToken } = renewedTokens as { accessToken: string }
        expect(refreshCookies).toEqual([`refresh-token=${refresh_token}`])
        expect(new Set(editorTokens)).toEqual(
          new Set([`Bearer ${accessToken}`])
        )
        expect(errors).toEqual([])
      })
    }

    for (const [name, cookies] of [
      ['anonymous', {}],
      [
        'other role',
        { access_token: signedAccessToken(['ROLE_BETA_ACCESS'], 15 * MINUTE) },
      ],
      [
        'read-only session',
        { access_token: signedAccessToken(['ROLE_ADMIN_READ'], 15 * MINUTE) },
      ],
      [
        'editor expired, no refresh token',
        { access_token: signedAccessToken(EDITOR, -MINUTE) },
      ],
    ] as const) {
      test(`403: ${name}`, async ({ request }) => {
        const response = await request.get(`${APP_URL}/admin/questions`, {
          headers: { ...HTML, cookie: cookieHeader(cookies) },
        })
        expect(response.status()).toBe(403)
        const html = await response.text()
        expectPrivatePage(response.headers(), html)
        expect(html).not.toContain('data-test="questions-editor"')
        expect(refreshCookies).toEqual([])
      })
    }

    test('403: session renewed without the editor role', async ({
      request,
    }) => {
      renewAs(['ROLE_BETA_ACCESS'])
      const response = await request.get(`${APP_URL}/admin/questions`, {
        headers: {
          ...HTML,
          cookie: cookieHeader({
            access_token: signedAccessToken(EDITOR, -MINUTE),
            refresh_token,
          }),
        },
      })
      expect(response.status()).toBe(403)
      expectPrivatePage(response.headers(), await response.text())
    })

    for (const [status, page, dropped] of [
      [401, 403, 2],
      [503, 200, 0],
    ] as const) {
      test(`renewal answered ${status}: ${page}`, async ({ request }) => {
        frontApiStatus = status
        const response = await request.get(`${APP_URL}/admin/questions`, {
          headers: {
            ...HTML,
            cookie: cookieHeader({
              access_token: signedAccessToken(EDITOR, -MINUTE),
              refresh_token,
            }),
          },
        })
        expect(response.status()).toBe(page)
        expect(droppedCookies(response)).toHaveLength(dropped)
        const html = await response.text()
        expectPrivatePage(response.headers(), html)
        expect(html.includes('data-test="questions-editor"')).toBe(page === 200)
      })
    }

    test('path in another case, which opens the page too: renewed', async ({
      request,
    }) => {
      renewAs(EDITOR)
      const response = await request.get(`${APP_URL}/Admin/questions`, {
        headers: { ...HTML, cookie: cookieHeader({ refresh_token }) },
      })
      expect(response.status()).toBe(200)
      expect(refreshCookies).toEqual([`refresh-token=${refresh_token}`])
      const html = await response.text()
      expectPrivatePage(response.headers(), html)
      expect(html).toContain('data-test="questions-editor"')
    })

    // The three callers of `fetchRefreshedTokens`: without a limit, each waits the 300 s of undici.
    test('renewal without an answer: an outage after 5 s, the session is kept', async ({
      request,
    }) => {
      let release = () => {}
      refreshHold = new Promise(resolve => (release = resolve))
      const options = {
        headers: {
          ...HTML,
          cookie: cookieHeader({
            access_token: signedAccessToken(EDITOR, -MINUTE),
            refresh_token,
          }),
        },
        maxRedirects: 0,
        timeout: 15000,
      }
      try {
        const [page, route, gate] = await Promise.all([
          request.get(`${APP_URL}/admin/questions`, options),
          request.post(`${APP_URL}/auth/refresh`, options),
          request.get(`${APP_URL}/_beta-access/refresh?redirect=/`, options),
        ])
        expect(refreshCookies).toHaveLength(3)
        expect.soft(page.status()).toBe(200)
        expect.soft(await page.text()).toContain('data-test="questions-editor"')
        expect.soft(route.status()).toBe(502)
        expect.soft(gate.status()).toBe(302)
        for (const response of [page, route, gate]) {
          expect.soft(droppedCookies(response), response.url()).toHaveLength(0)
        }
      } finally {
        release()
      }
    })

    test('questions switched off: the page opens with the error of front-api', async ({
      page,
      context,
    }) => {
      questionsStatus = 404
      const response = await openWith(page, context, {
        access_token: signedAccessToken(EDITOR, 15 * MINUTE),
      })
      expect(response?.status()).toBe(200)
      await expect(page.getByRole('alert')).toBeVisible()
    })
  })
})
