import { expect, test, type APIRequestContext } from '@playwright/test'

import { resolveLocalizedRoutePath } from '../../shared/utils/localized-routes'
import type { Edition } from '../../shared/utils/editions'

/**
 * Content of the French market in the server HTML of each edition (GOU-5346): counts of the home page and of the search page
 * without a query, blog, releases and partner merchants are on nudger.fr only.
 */
const open = async (request: APIRequestContext, host: string, path: string) => {
  const response = await request.get(path, {
    headers: { host, 'x-forwarded-host': host, 'x-forwarded-proto': 'https' },
    maxRedirects: 0,
  })
  expect(response.status()).toBe(200)

  return response.text()
}

const linksTo = (html: string, routeName: string, edition: Edition) =>
  html.match(
    new RegExp(
      `href="(?:https?://[^/"]+)?${resolveLocalizedRoutePath(routeName, edition)}[/"?#]`,
      'g'
    )
  ) ?? []

/** Title and text of the three panels of figures of the home page, without their tags. */
const figuresOf = (html: string) =>
  [
    ...html.matchAll(
      /<div class="vitrine-figures__body"[^>]*>([\s\S]*?)<\/div>/g
    ),
  ].map(([, panel]) =>
    [
      ...panel!
        .replace(/<!--[\s\S]*?-->/g, '')
        .replace('</h3>', '</h3> ')
        .matchAll(/(?:^|>)([^<]*)/g),
    ]
      .map(([, text]) => text)
      .join('')
      .replace(/&#39;/g, "'")
      .replace(/\s+/g, ' ')
      .trim()
  )

const OTHER_EDITIONS = [
  {
    host: 'nudger.be',
    edition: 'fr-BE',
    impact:
      /^ImpactScore : une note sur 20 .* publiée pour chaque catégorie notée\.$/,
    mission: 'Nudger est un comparateur de prix',
    price:
      "Prix : l'historique du neuf et de l'occasion Comparez les prix des marchands partenaires. Repérez le bon moment pour acheter avec l'historique du meilleur prix, neuf et occasion.",
  },
  {
    host: 'nudger.at',
    edition: 'de-AT',
    impact:
      /^ImpactScore: eine Note von 0 bis 20 .* für jede bewertete Kategorie veröffentlicht\.$/,
    mission: 'Nudger ist ein Preisvergleich',
    price:
      'Preis: Verlauf für Neu- und Gebrauchtware Vergleichen Sie die Preise der Partnerhändler. Erkennen Sie den richtigen Kaufzeitpunkt mit dem Verlauf des besten Preises, neu und gebraucht.',
  },
] as const

for (const { host, edition, impact, mission, price } of OTHER_EDITIONS) {
  test(`${host} leaves out the content of the French market`, async ({
    request,
  }) => {
    const home = await open(request, host, '/')

    expect(figuresOf(home)).toHaveLength(3)
    expect(figuresOf(home)[0]).toMatch(impact)
    expect(figuresOf(home)[1]).toBe(price)
    expect(home).toContain(mission)
    expect(home).not.toContain('id="home-knowledge-blog"')

    for (const html of [home, await open(request, host, '/opensource')]) {
      expect(linksTo(html, 'blog', edition)).toEqual([])
      expect(linksTo(html, 'releases', edition)).toEqual([])
    }

    const search = await open(
      request,
      host,
      resolveLocalizedRoutePath('search', edition)
    )
    expect(search).toContain('page-banner')
    expect(search).not.toContain('page-banner__meta')
  })
}

const TV = '/televiseurs/8718863041000-television-philips-40pfs600912-2024'
const SIZE_ARTICLE = 'href="/blog/quelle-taille-de-tv-choisir-pour-son-salon"'

test('the size guide of a TV links to its article on nudger.fr only (GOU-5360)', async ({
  request,
}) => {
  const french = await open(request, 'nudger.fr', TV)
  expect(french).toContain('product-size-guide')
  expect(french).toContain(SIZE_ARTICLE)

  for (const host of ['nudger.be', 'nudger.at']) {
    const html = await open(request, host, TV)
    expect(html).toContain('product-size-guide')
    expect(html).not.toContain(SIZE_ARTICLE)
  }
})

test('the links written in the German texts lead to a page (GOU-5360)', async ({
  request,
}) => {
  const team = await open(request, 'nudger.at', '/team')
  expect(team).toContain('href="/partner"')
  expect(team).not.toContain('href="/partenaires"')

  const openData = await open(request, 'nudger.at', '/opendata')
  expect(openData).toContain('href="/kontakt"')
  expect(openData).not.toContain('href="/contact"')
})

const PARTNERS_TEXTS = {
  'nudger.fr': {
    hero: 'Un réseau de commerçants et un écosystème engagés',
    amazon: 'En tant que Partenaire Amazon',
  },
  'nudger.be': {
    hero: 'Un écosystème engagé pour des achats plus responsables.',
    noMerchants: "Nous n'avons pas encore de marchand partenaire en Belgique.",
    amazon: 'En tant que Partenaire Amazon',
  },
  'nudger.at': {
    hero: 'Ein engagiertes Ökosystem für bewusstere Einkäufe.',
    noMerchants: 'Für Österreich haben wir noch keine Partnerhändler.',
    amazon: 'Als Amazon-Partner',
  },
}

test('the partners page lists the merchants of the market only (GOU-5367)', async ({
  request,
}) => {
  for (const [host, edition] of [
    ['nudger.fr', 'fr-FR'],
    ['nudger.be', 'fr-BE'],
    ['nudger.at', 'de-AT'],
  ] as const) {
    const texts: { hero: string; noMerchants?: string; amazon: string } =
      PARTNERS_TEXTS[host]
    const html = (
      await open(request, host, resolveLocalizedRoutePath('partners', edition))
    ).replace(/&#39;/g, "'")

    expect(html).toContain(texts.hero)
    expect(html).toContain(texts.amazon)
    expect(html.includes('href="/contrib/')).toBe(host === 'nudger.fr')
    expect(html.includes('partners-affiliation__search')).toBe(
      host === 'nudger.fr'
    )
    if (texts.noMerchants) {
      expect(html).toContain(texts.noMerchants)
      expect(html).not.toContain('partners-affiliation__card')
    }
  }
})

test('nudger.fr keeps its counts, its articles, and its links', async ({
  request,
}) => {
  const home = await open(request, 'nudger.fr', '/')
  const blogSection = home.slice(home.indexOf('id="home-knowledge-blog"'))

  expect(figuresOf(home)[0]).toMatch(
    /^\d.* produits notés sur 20 .* publiée pour \d+ catégories\.$/
  )
  expect(figuresOf(home)[1]).toMatch(
    /^\d.* marchands partenaires .* pour \d.* produits\.$/
  )
  expect(home).toContain('id="home-knowledge-blog"')
  expect(blogSection).toMatch(/href="\/blog\/[^"]+"/)

  expect(await open(request, 'nudger.fr', '/rechercher')).toMatch(
    /page-banner__meta[^>]*>[^<]*\d[^<]* produits notés · \d[^<]* non notés/
  )

  const openSource = await open(request, 'nudger.fr', '/opensource')
  expect(linksTo(openSource, 'blog', 'fr-FR').length).toBeGreaterThan(0)
  expect(linksTo(openSource, 'releases', 'fr-FR').length).toBeGreaterThan(0)
})
