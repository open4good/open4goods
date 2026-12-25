import { expect, test, type APIRequestContext } from '@playwright/test'

import { crawlPage, validateHreflang } from './hreflang-validator'

/**
 * hreflang and indexing of each edition (ADR 0025, GOU-4382) on the production build. The main server has the de-AT
 * edition open; the other one has no NUXT_PUBLIC_EDITION_STATUSES, so de-AT is closed, as on nudger.fr today.
 */
const CLOSED_URL = `http://127.0.0.1:${process.env.CI_REFINE_APP_PORT ?? 4103}`

const get = (request: APIRequestContext, url: string, server = '') => {
  const { host, pathname, search } = new URL(url)

  return request.get(`${server}${pathname}${search}`, {
    headers: {
      host,
      'x-forwarded-host': host,
      'x-forwarded-proto': 'https',
    },
    maxRedirects: 0,
  })
}

const crawl = async (
  request: APIRequestContext,
  url: string,
  server?: string
) => {
  const response = await get(request, url, server)
  expect(response.status(), url).toBe(200)

  return crawlPage(url, await response.text())
}

const PRODUCT = '/televiseurs/8718863041000-television-philips-40pfs600912-2024'
const PRODUCT_WITHOUT_AUSTRIAN_OFFER =
  '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025'

/** Pages of both editions: static with and without a translated slug, then from the `alternates` of front-api. */
const CLUSTERS: [french: string, german: string][] = [
  ['/', '/'],
  ['/categories', '/kategorien'],
  ['/classement-et-referencement', '/ranking-und-listung'],
  ['/rechercher', '/suche'],
  ['/impact-score', '/impact-score'],
  ['/televiseurs', '/televiseurs'],
  ['/televiseurs/ecoscore', '/televiseurs/umweltbewertung'],
  [PRODUCT, PRODUCT],
]

for (const [french, german] of CLUSTERS) {
  test(`${french} and ${german} have valid hreflang links`, async ({
    request,
  }) => {
    const pages = [
      await crawl(request, `https://nudger.fr${french}`),
      await crawl(request, `https://nudger.at${german}`),
    ]

    expect(validateHreflang(pages)).toEqual([])
    for (const page of pages) {
      expect(page.alternates).toEqual([
        { hreflang: 'fr-FR', href: `https://nudger.fr${french}` },
        { hreflang: 'de-AT', href: `https://nudger.at${german}` },
        { hreflang: 'x-default', href: `https://nudger.fr${french}` },
      ])
    }
  })
}

for (const [french, german] of [
  ['/blog', '/blog'],
  ['/mentions-legales', '/impressum'],
] as const) {
  test(`${french} exists in French only: no alternate, noindex elsewhere`, async ({
    request,
  }) => {
    const page = await crawl(request, `https://nudger.fr${french}`)
    const other = await crawl(request, `https://nudger.at${german}`)

    expect([page.alternates, page.isNoindex]).toEqual([[], false])
    expect([other.alternates, other.isNoindex]).toEqual([[], true])
  })
}

test('a noindex page and the second page of a list have no alternate', async ({
  request,
}) => {
  for (const path of ['/comparer', '/rechercher?q=tv', '/televiseurs?page=2']) {
    const page = await crawl(request, `https://nudger.fr${path}`)
    expect(page.alternates, path).toEqual([])
  }
})

test('a product without Austrian offer is noindex in the de-AT edition only', async ({
  request,
}) => {
  const path = PRODUCT_WITHOUT_AUSTRIAN_OFFER
  const french = await crawl(request, `https://nudger.fr${path}`)
  const german = await crawl(request, `https://nudger.at${path}`)

  expect([french.isNoindex, french.alternates]).toEqual([false, []])
  expect([german.isNoindex, german.alternates]).toEqual([true, []])
})

test('each host lists the pages of its edition in its sitemap', async ({
  request,
}) => {
  const pathsOf = async (origin: string) => {
    const response = await get(request, `${origin}/sitemap/main-pages.xml`)
    expect(response.status()).toBe(200)
    const locations = [
      ...(await response.text()).matchAll(/<loc>([^<]*)<\/loc>/g),
    ].map(([, location]) => new URL(location!))
    expect([...new Set(locations.map(({ origin: found }) => found))]).toEqual([
      origin,
    ])

    return locations.map(({ pathname }) => pathname)
  }
  const french = await pathsOf('https://nudger.fr')
  const german = await pathsOf('https://nudger.at')

  expect(french).toEqual(
    expect.arrayContaining(['/', '/categories', '/blog', '/mentions-legales'])
  )
  expect(german).toEqual(expect.arrayContaining(['/', '/kategorien']))
  for (const path of ['/blog', '/impressum', '/categories']) {
    expect(german).not.toContain(path)
  }

  const index = await (
    await get(request, 'https://nudger.at/sitemap_index.xml')
  ).text()
  expect(index).toContain('https://nudger.at/')
  expect(index).not.toMatch(/nudger\.fr|blog-posts|brand-pages|\/fr\//)
  expect(
    (
      await get(request, 'https://nudger.at/sitemap/fr/product-pages.xml')
    ).status()
  ).toBe(404)
})

test('llms.txt, in French, is on nudger.fr only', async ({ request }) => {
  const french = await get(request, 'https://nudger.fr/llms.txt')

  expect(french.status()).toBe(200)
  expect(french.headers()['content-type']).toContain('text/plain')
  expect(await french.text()).toContain('Nudger')
  expect(
    (
      await request.head('/llms.txt', { headers: { host: 'nudger.fr' } })
    ).status()
  ).toBe(200)
  expect((await get(request, 'https://nudger.at/llms.txt')).status()).toBe(404)
})

test.describe('de-AT edition closed', () => {
  for (const [french] of CLUSTERS) {
    test(`${french} of nudger.fr has no link to nudger.at`, async ({
      request,
    }) => {
      const response = await get(
        request,
        `https://nudger.fr${french}`,
        CLOSED_URL
      )
      const html = await response.text()

      expect(crawlPage('', html).alternates).toEqual([])
      expect(crawlPage('', html).isNoindex).toBe(false)
      expect(html).not.toMatch(/<(?:a|link)\b[^>]*nudger\.at/)
      expect(response.headers()['x-robots-tag']).toBeUndefined()
    })
  }

  for (const path of [
    ...CLUSTERS.map(([, german]) => german),
    PRODUCT_WITHOUT_AUSTRIAN_OFFER,
    '/blog',
    '/impressum',
  ]) {
    test(`${path} of nudger.at is noindex, without alternate`, async ({
      request,
    }) => {
      const response = await get(
        request,
        `https://nudger.at${path}`,
        CLOSED_URL
      )
      const html = await response.text()

      expect(response.status()).toBe(200)
      expect(response.headers()['x-robots-tag']).toBe('noindex, follow')
      expect(html.match(/<meta name="robots"[^>]*>/g)).toEqual([
        '<meta name="robots" content="noindex, follow">',
      ])
      expect(crawlPage('', html).alternates).toEqual([])
    })
  }

  test('nudger.at has no sitemap and can be crawled', async ({ request }) => {
    const robots = await (
      await get(request, 'https://nudger.at/robots.txt', CLOSED_URL)
    ).text()

    expect(robots).not.toContain('Sitemap:')
    expect(robots).not.toMatch(/^Disallow: \/$/m)
    for (const path of ['/sitemap_index.xml', '/sitemap/main-pages.xml']) {
      expect(
        (await get(request, `https://nudger.at${path}`, CLOSED_URL)).status(),
        path
      ).toBe(404)
    }
    expect(
      (
        await get(request, 'https://nudger.fr/sitemap_index.xml', CLOSED_URL)
      ).status()
    ).toBe(200)
  })
})
