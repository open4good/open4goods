import { expect, test, type APIRequestContext } from '@playwright/test'

import { resolveLocalizedRoutePath } from '../../shared/utils/localized-routes'
import type { Edition } from '../../shared/utils/editions'

/**
 * Content of the French market in the server HTML of each edition (GOU-5346): counts of the price card, blog, releases
 * and Breton flag are on nudger.fr only.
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

/** Texts of the three cards under « Acheter mieux », without their tags. */
const highlightsOf = (html: string) =>
  [
    ...html.matchAll(
      /<p class="home-hero-highlights__description[^>]*>([\s\S]*?)<\/p>/g
    ),
  ].map(([, card]) =>
    [...card!.matchAll(/(?:^|>)([^<]*)/g)]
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
    price:
      "Comparez les prix des marchands partenaires. Repérez le bon moment pour acheter avec l'historique du meilleur prix, neuf et occasion.",
  },
  {
    host: 'nudger.at',
    edition: 'de-AT',
    price:
      'Vergleichen Sie die Preise der Partnerhändler. Erkennen Sie den richtigen Kaufzeitpunkt mit dem Verlauf des besten Preises, neu und gebraucht.',
  },
] as const

for (const { host, edition, price } of OTHER_EDITIONS) {
  test(`${host} leaves out the content of the French market`, async ({
    request,
  }) => {
    const home = await open(request, host, '/')

    expect(highlightsOf(home)).toHaveLength(3)
    expect(highlightsOf(home)[1]).toBe(price)
    expect(home).not.toContain('id="home-knowledge-blog"')
    expect(home).not.toContain('breton-flag')

    for (const html of [home, await open(request, host, '/opensource')]) {
      expect(linksTo(html, 'blog', edition)).toEqual([])
      expect(linksTo(html, 'releases', edition)).toEqual([])
    }
  })
}

test('nudger.fr keeps its counts, its articles, its links and the flag', async ({
  request,
}) => {
  const home = await open(request, 'nudger.fr', '/')
  const blogSection = home.slice(home.indexOf('id="home-knowledge-blog"'))

  expect(highlightsOf(home)[1]).toMatch(
    /^\d.* marchands partenaires\. .* pour \d.* produits\.$/
  )
  expect(home).toContain('id="home-knowledge-blog"')
  expect(blogSection).toMatch(/href="\/blog\/[^"]+"/)
  expect(home).toContain('breton-flag')

  const openSource = await open(request, 'nudger.fr', '/opensource')
  expect(linksTo(openSource, 'blog', 'fr-FR').length).toBeGreaterThan(0)
  expect(linksTo(openSource, 'releases', 'fr-FR').length).toBeGreaterThan(0)
})
