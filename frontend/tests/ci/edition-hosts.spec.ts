import { readFileSync } from 'node:fs'

import { expect, test, type APIRequestContext } from '@playwright/test'

/**
 * Host map read by the running server (ADR 0025, GOU-4379): NUXT_PUBLIC_EDITION_HOSTS of playwright.ci.config.ts,
 * which the build does not know.
 */
const get = (request: APIRequestContext, host: string, path: string) =>
  request.get(path, {
    headers: {
      host,
      'x-forwarded-host': host,
      'x-forwarded-proto': 'https',
    },
    maxRedirects: 0,
  })

for (const host of ['nudger.fr', 'beta.nudger.fr', 'unknown.example']) {
  test(`${host} is served in French, without redirect`, async ({ request }) => {
    const response = await get(request, host, '/')

    expect(response.status()).toBe(200)
    expect(await response.text()).toMatch(/<html[^>]* lang="fr"/)
  })
}

test('a host added at run time gets its edition', async ({ request }) => {
  const response = await get(request, 'nudger.at', '/')

  expect(response.status()).toBe(200)
  expect(await response.text()).toMatch(/<html[^>]* lang="de"/)
})

test('a text missing in the language of the edition is not served in French', async ({
  request,
}) => {
  const path = '/api/pages/webpages:default:legal-notice:WebHome'
  const french = await get(request, 'nudger.fr', path)
  const german = await get(request, 'nudger.at', path)

  expect(await french.text()).toContain('Présentation du site')
  expect(await german.text()).not.toContain('Présentation du site')
})

/** Slugs of the pages, translated per edition (ADR 0025, D16): each host answers on its own ones only. */
const SLUGS: [french: string, german: string][] = [
  ['/rechercher', '/suche'],
  ['/comparer', '/vergleich'],
  ['/categories', '/kategorien'],
  ['/classement-et-referencement', '/ranking-und-listung'],
  ['/mentions-legales', '/impressum'],
  ['/televiseurs/ecoscore', '/televiseurs/umweltbewertung'],
]

for (const [french, german] of SLUGS) {
  test(`${french} is ${german} in the de-AT edition`, async ({ request }) => {
    const status = async (host: string, path: string) =>
      (await get(request, host, path)).status()

    expect(await status('nudger.fr', french)).toBe(200)
    expect(await status('nudger.at', german)).toBe(200)
    expect(await status('nudger.fr', german)).toBe(404)
    expect(await status('nudger.at', french)).toBe(404)
  })
}

test('the noindex rules follow the slugs of the edition', async ({
  request,
}) => {
  const isNoindex = async (host: string, path: string) =>
    /<meta name="robots" content="noindex, follow"/.test(
      await (await get(request, host, path)).text()
    )

  expect(await isNoindex('nudger.at', '/vergleich')).toBe(true)
  expect(await isNoindex('nudger.at', '/suche?q=tv')).toBe(true)
  expect(await isNoindex('nudger.at', '/suche')).toBe(false)
  expect(await isNoindex('nudger.fr', '/comparer')).toBe(true)
  expect(await isNoindex('nudger.fr', '/rechercher')).toBe(false)
})

/** Data of front-api, in French in the recorded answers whatever the edition: category names, labels of the subsets. */
const FRONT_API_DATA = ['category-list', 'category-navigation', 'category-tv']
  .map(name =>
    readFileSync(new URL(`fixtures/${name}.json`, import.meta.url), 'utf8')
  )
  .join('')

/** Texts of the French catalogue long enough not to be found by chance, without placeholder nor plural. */
const FRENCH_TEXTS = (() => {
  const texts: string[] = []
  const collect = (node: unknown) => {
    if (typeof node === 'string') {
      if (node.length > 24 && !/[{}|@<>&"'’]/.test(node)) texts.push(node)
    } else if (node && typeof node === 'object') {
      Object.values(node).forEach(collect)
    }
  }
  collect(
    JSON.parse(
      readFileSync(
        new URL('../../i18n/locales/fr-FR.json', import.meta.url),
        'utf8'
      )
    )
  )
  return texts.filter(text => !FRONT_API_DATA.includes(text))
})()

for (const path of [
  '/',
  '/suche',
  '/kategorien',
  '/televiseurs/umweltbewertung',
]) {
  test(`${path} of the de-AT edition has no text of the French catalogue`, async ({
    request,
  }) => {
    const html = await (await get(request, 'nudger.at', path)).text()

    expect(FRENCH_TEXTS.filter(text => html.includes(text))).toEqual([])
  })
}

test('the French pages do have texts of the French catalogue', async ({
  request,
}) => {
  const html = await (await get(request, 'nudger.fr', '/')).text()

  expect(
    FRENCH_TEXTS.filter(text => html.includes(text)).length
  ).toBeGreaterThan(5)
})

test('the client keeps the routes and the language of the edition', async ({
  page,
  baseURL,
}) => {
  const errors: string[] = []
  page.on('console', message => {
    if (/hydration/i.test(message.text())) errors.push(message.text())
  })

  await page.goto(`http://nudger.at:${new URL(baseURL!).port}/suche`, {
    waitUntil: 'networkidle',
  })

  await expect(page.locator('html')).toHaveAttribute('lang', 'de')
  // Navigation on the client only: the router of the browser knows the German table.
  await page.evaluate(() =>
    (
      window as unknown as {
        useNuxtApp: () => {
          $router: { push: (path: string) => Promise<unknown> }
        }
      }
    )
      .useNuxtApp()
      .$router.push('/vergleich')
      .then(() => undefined)
  )
  await expect(page).toHaveURL(/\/vergleich$/)
  await expect(page.locator('html')).toHaveAttribute('lang', 'de')
  expect(errors).toEqual([])
})
