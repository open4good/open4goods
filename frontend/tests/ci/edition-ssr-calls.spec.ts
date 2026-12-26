import { spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { readFileSync } from 'node:fs'
import { createServer, request as httpRequest, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'

import { expect, test, type APIRequestContext } from '@playwright/test'

// Every call that a server render makes to front-api carries the edition of the host (GOU-5344): one call that lost it
// put French prices and merchants on the Belgian site. On the build, with an own app server of one worker, whose
// front-api records the calls and relays the shared stub, where no product has an offer in fr-BE.
const STUB_PORT = Number(process.env.STUB_FRONT_API_PORT ?? 4107)
const STUB_URL = `http://127.0.0.1:${STUB_PORT}`
const APP_PORT = Number(process.env.CI_EDITION_CALLS_APP_PORT ?? 4102)
const APP_URL = `http://127.0.0.1:${APP_PORT}`

const PAGES = [
  // First: its only call is the list of the categories, which the Nitro cache answers after any other page (GOU-5337).
  ['impact score', '/impact-score'],
  ['home page', '/'],
  ['category', '/televiseurs'],
  ['subcategory', '/televiseurs/televiseur-120-hz'],
  [
    'product page',
    '/televiseurs/8718863041000-television-philips-40pfs600912-2024',
  ],
  ['guide', '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'],
  ['method page', '/televiseurs/ecoscore'],
  ['search', '/rechercher?q=lave-linge'],
  ['open data', '/opendata'],
] as const

/** Pages whose server HTML shows product cards, hence prices when there are offers. */
const PAGES_WITH_PRICES: readonly string[] = [
  'category',
  'subcategory',
  'product page',
  'guide',
]

/** Calls that front-api answers alike for all the editions: none today. Add one only with its reason. */
const CALLS_WITHOUT_EDITION: readonly string[] = []

const { body: cards } = JSON.parse(
  readFileSync(
    new URL('fixtures/products-cards-tv.json', import.meta.url),
    'utf8'
  )
) as {
  body: {
    products: {
      data: {
        offers: { bestPrice: { datasourceName: string; price: number } }
      }[]
    }
  }
}
const cardOffers = cards.products.data.map(({ offers }) => offers.bestPrice)

/** Text that a visitor reads, scripts and attributes left out. */
const visibleText = (html: string) =>
  html
    .replace(/<(script|style)\b[\s\S]*?<\/\1\s*>/gi, ' ')
    .replace(/<[^>]*>/g, ' ')
    .replace(/\s+/g, ' ')

/** Merchants and prices of the stubbed cards that a page shows. Its own texts may name an amount (« < 500 € »). */
const shownOffers = (html: string) => {
  const text = visibleText(html)
  return cardOffers
    .flatMap(({ datasourceName, price }) => [
      datasourceName,
      `${price.toFixed(2).replace('.', ',')} €`,
    ])
    .filter(value => text.includes(value))
}

let frontApi: Server
let app: ChildProcess
/** Calls received by front-api, as `METHOD path`, with their edition. */
let calls: { call: string; edition: string | null }[] = []

const answers = async (url: string) => {
  try {
    await fetch(url)
    return true
  } catch {
    return false
  }
}

const open = async (request: APIRequestContext, host: string, path: string) => {
  calls = []
  const response = await request.get(`${APP_URL}${path}`, {
    headers: { host, 'x-forwarded-host': host, 'x-forwarded-proto': 'https' },
    maxRedirects: 0,
  })
  expect(response.status()).toBe(200)
  const html = await response.text()
  return { html, calls }
}

test.describe('edition of the calls of a server render', () => {
  test.beforeAll(async () => {
    test.setTimeout(60000)
    frontApi = createServer((req, res) => {
      const { pathname, searchParams } = new URL(req.url ?? '/', STUB_URL)
      calls.push({
        call: `${req.method} ${pathname}`,
        edition: searchParams.get('edition'),
      })
      // The host is fixed: only the path comes from the call.
      const relay = httpRequest(
        {
          host: '127.0.0.1',
          port: STUB_PORT,
          path: req.url,
          method: req.method,
          headers: req.headers,
        },
        answer => {
          res.writeHead(answer.statusCode ?? 502, answer.headers)
          answer.pipe(res)
        }
      )
      relay.on('error', () => res.destroy())
      req.pipe(relay)
    })
    await new Promise<void>(resolve =>
      frontApi.listen(0, '127.0.0.1', () => resolve())
    )

    expect(
      await answers(APP_URL),
      `port ${APP_PORT} is taken: set CI_EDITION_CALLS_APP_PORT`
    ).toBe(false)
    app = spawn(process.execPath, ['.output/server/index.mjs'], {
      // Own process group: the cluster primary does not pass the signal to its worker.
      detached: true,
      stdio: 'ignore',
      env: {
        ...process.env,
        HOST: '127.0.0.1',
        PORT: String(APP_PORT),
        NODE_ENV: 'production',
        NITRO_CLUSTER_WORKERS: '1',
        NUXT_API_URL: `http://127.0.0.1:${(frontApi.address() as AddressInfo).port}`,
        NUXT_PUBLIC_EDITION_HOSTS:
          'nudger.fr=fr-FR,nudger.at=de-AT,nudger.be=fr-BE',
      },
    })
    await expect
      .poll(() => answers(`${APP_URL}/robots.txt`), { timeout: 25000 })
      .toBe(true)
  })

  test.afterAll(async () => {
    if (app?.pid && app.exitCode === null) {
      const exited = once(app, 'exit')
      process.kill(-app.pid, 'SIGTERM')
      await exited
    }
    frontApi?.closeAllConnections()
    frontApi?.close()
  })

  // All the Belgian renders come first: after a French one, a call that lost the edition could be answered by the Nitro
  // cache of the French site and never reach front-api.
  for (const [name, path] of PAGES) {
    test(`${name}: every call has the edition of nudger.be, no offer is shown`, async ({
      request,
    }) => {
      const { html, calls } = await open(request, 'nudger.be', path)

      expect(calls.length).toBeGreaterThan(0)
      expect
        .soft(
          calls.filter(
            ({ call, edition }) =>
              edition !== 'fr-BE' && !CALLS_WITHOUT_EDITION.includes(call)
          )
        )
        .toEqual([])
      expect.soft(shownOffers(html)).toEqual([])
      // Links to the merchants, those of the payload included.
      expect.soft(html).not.toContain('/contrib/')
    })
  }

  for (const [name, path] of PAGES.filter(([name]) =>
    PAGES_WITH_PRICES.includes(name)
  )) {
    test(`${name}: nudger.fr keeps its prices and merchants`, async ({
      request,
    }) => {
      const { html, calls } = await open(request, 'nudger.fr', path)

      expect(calls.filter(({ edition }) => edition !== 'fr-FR')).toEqual([])
      expect(html).toContain('/contrib/')
      for (const { datasourceName, price } of cardOffers.slice(0, 3)) {
        expect(shownOffers(html)).toContain(datasourceName)
        expect(shownOffers(html)).toContain(
          `${price.toFixed(2).replace('.', ',')} €`
        )
      }
    })
  }
})
