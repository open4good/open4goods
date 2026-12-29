import { expect, test, type APIRequestContext } from '@playwright/test'

import { crawlPage, validateHreflang } from './hreflang-validator'

/**
 * hreflang and indexing of each edition (ADR 0025, GOU-4382) on the production build. The main server has the de-AT
 * and fr-BE editions open; the other one has no NUXT_PUBLIC_EDITION_STATUSES, so they are closed, as on nudger.fr today.
 */
const CLOSED_URL = `http://127.0.0.1:${process.env.CI_FORMER_APP_PORT ?? 4103}`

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
const PRODUCT_WITH_FRENCH_OFFERS_ONLY =
  '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025'

/** Pages of every edition, nudger.be with the paths of nudger.fr: static with and without a translated slug, then from the `alternates` of front-api. */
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
  test(`${french} and ${german} of the three editions have valid hreflang links`, async ({
    request,
  }) => {
    const pages = [
      await crawl(request, `https://nudger.fr${french}`),
      await crawl(request, `https://nudger.at${german}`),
      await crawl(request, `https://nudger.be${french}`),
    ]

    expect(validateHreflang(pages)).toEqual([])
    for (const page of pages) {
      expect(page.alternates).toEqual([
        { hreflang: 'fr-FR', href: `https://nudger.fr${french}` },
        { hreflang: 'de-AT', href: `https://nudger.at${german}` },
        { hreflang: 'fr-BE', href: `https://nudger.be${french}` },
        { hreflang: 'x-default', href: `https://nudger.fr${french}` },
      ])
    }
  })
}

for (const [french, german] of [
  ['/blog', '/blog'],
  ['/versions', '/versionen'],
] as const) {
  test(`${french} is a page of nudger.fr only: no alternate, noindex elsewhere`, async ({
    request,
  }) => {
    const page = await crawl(request, `https://nudger.fr${french}`)
    const others = [
      await crawl(request, `https://nudger.at${german}`),
      await crawl(request, `https://nudger.be${french}`),
    ]

    expect([page.alternates, page.isNoindex]).toEqual([[], false])
    for (const other of others) {
      expect([other.alternates, other.isNoindex], other.url).toEqual([[], true])
    }
  })
}

test('a legal page links the two French editions, noindex on nudger.at without its text', async ({
  request,
}) => {
  for (const path of ['/mentions-legales', '/politique-confidentialite']) {
    const pages = [
      await crawl(request, `https://nudger.fr${path}`),
      await crawl(request, `https://nudger.be${path}`),
    ]

    expect(validateHreflang(pages), path).toEqual([])
    for (const page of pages) {
      expect(page.isNoindex, page.url).toBe(false)
      expect(page.alternates, page.url).toEqual([
        { hreflang: 'fr-FR', href: `https://nudger.fr${path}` },
        { hreflang: 'fr-BE', href: `https://nudger.be${path}` },
        { hreflang: 'x-default', href: `https://nudger.fr${path}` },
      ])
    }
  }

  const austrian = await crawl(request, 'https://nudger.at/impressum')
  expect([austrian.alternates, austrian.isNoindex]).toEqual([[], true])
})

test('a noindex page and the second page of a list have no alternate', async ({
  request,
}) => {
  for (const path of ['/comparer', '/rechercher?q=tv', '/televiseurs?page=2']) {
    const page = await crawl(request, `https://nudger.fr${path}`)
    expect(page.alternates, path).toEqual([])
  }
})

test('a product with French offers only is noindex in the other editions', async ({
  request,
}) => {
  const path = PRODUCT_WITH_FRENCH_OFFERS_ONLY
  const french = await crawl(request, `https://nudger.fr${path}`)

  expect([french.isNoindex, french.alternates]).toEqual([false, []])
  for (const host of ['nudger.at', 'nudger.be']) {
    const other = await crawl(request, `https://${host}${path}`)
    expect([other.isNoindex, other.alternates], host).toEqual([true, []])
  }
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
  const belgian = await pathsOf('https://nudger.be')

  expect(french).toEqual(
    expect.arrayContaining(['/', '/categories', '/blog', '/mentions-legales'])
  )
  expect(german).toEqual(expect.arrayContaining(['/', '/kategorien']))
  for (const path of ['/blog', '/impressum', '/categories']) {
    expect(german).not.toContain(path)
  }
  expect(belgian).toEqual(
    expect.arrayContaining([
      '/',
      '/categories',
      '/mentions-legales',
      '/politique-confidentialite',
    ])
  )
  for (const path of ['/blog', '/versions']) {
    expect(french).toContain(path)
    expect(belgian).not.toContain(path)
  }

  for (const origin of ['https://nudger.at', 'https://nudger.be']) {
    const index = await (
      await get(request, `${origin}/sitemap_index.xml`)
    ).text()
    expect(index).toContain(`${origin}/`)
    expect(index).not.toMatch(/nudger\.fr|blog-posts|brand-pages|\/fr\//)
    expect(
      (await get(request, `${origin}/sitemap/fr/product-pages.xml`)).status()
    ).toBe(404)
  }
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
  for (const host of ['nudger.at', 'nudger.be']) {
    expect((await get(request, `https://${host}/llms.txt`)).status()).toBe(404)
  }
})

test.describe('de-AT and fr-BE editions closed', () => {
  for (const [french] of CLUSTERS) {
    test(`${french} of nudger.fr has no link to another edition`, async ({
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
      expect(html).not.toMatch(/<(?:a|link)\b[^>]*nudger\.(?:at|be)/)
      expect(response.headers()['x-robots-tag']).toBeUndefined()
    })
  }

  for (const url of [
    ...CLUSTERS.flatMap(([french, german]) => [
      `https://nudger.at${german}`,
      `https://nudger.be${french}`,
    ]),
    `https://nudger.at${PRODUCT_WITH_FRENCH_OFFERS_ONLY}`,
    `https://nudger.be${PRODUCT_WITH_FRENCH_OFFERS_ONLY}`,
    'https://nudger.at/blog',
    'https://nudger.at/impressum',
    'https://nudger.be/blog',
    'https://nudger.be/mentions-legales',
  ]) {
    test(`${url} is noindex, without alternate`, async ({ request }) => {
      const response = await get(request, url, CLOSED_URL)
      const html = await response.text()

      expect(response.status()).toBe(200)
      expect(response.headers()['x-robots-tag']).toBe('noindex, follow')
      expect(html.match(/<meta name="robots"[^>]*>/g)).toEqual([
        '<meta name="robots" content="noindex, follow">',
      ])
      expect(crawlPage('', html).alternates).toEqual([])
    })
  }

  for (const host of ['nudger.at', 'nudger.be']) {
    test(`${host} has no sitemap and can be crawled`, async ({ request }) => {
      const robots = await (
        await get(request, `https://${host}/robots.txt`, CLOSED_URL)
      ).text()

      expect(robots).not.toContain('Sitemap:')
      expect(robots).not.toMatch(/^Disallow: \/$/m)
      for (const path of ['/sitemap_index.xml', '/sitemap/main-pages.xml']) {
        expect(
          (await get(request, `https://${host}${path}`, CLOSED_URL)).status(),
          path
        ).toBe(404)
      }
      expect(
        (
          await get(request, 'https://nudger.fr/sitemap_index.xml', CLOSED_URL)
        ).status()
      ).toBe(200)
    })
  }
})
