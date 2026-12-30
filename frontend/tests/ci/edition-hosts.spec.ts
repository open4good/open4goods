import { readFileSync } from 'node:fs'

import {
  expect,
  test,
  type APIRequestContext,
  type Page,
} from '@playwright/test'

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

/**
 * Nuxt starts after the first paint, sometimes after `load`: until then, `window.useNuxtApp` and `$router` do not exist
 * (GOU-5300).
 */
const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

for (const host of ['nudger.fr', 'beta.nudger.fr', 'unknown.example']) {
  test(`${host} is served in French, without redirect`, async ({ request }) => {
    const response = await get(request, host, '/')

    expect(response.status()).toBe(200)
    expect(await response.text()).toMatch(/<html[^>]* lang="fr-FR"/)
  })
}

for (const [host, edition] of [
  ['nudger.at', 'de-AT'],
  ['nudger.be', 'fr-BE'],
] as const) {
  test(`${host}, added at run time, gets the ${edition} edition`, async ({
    request,
  }) => {
    const response = await get(request, host, '/')

    expect(response.status()).toBe(200)
    expect(await response.text()).toContain(` lang="${edition}"`)
  })
}

test('a legal text is the one of its edition', async ({ request }) => {
  const path = '/api/pages/webpages:default:legal-notice:WebHome'
  const text = async (host: string) => (await get(request, host, path)).text()

  expect(await text('nudger.fr')).toContain('https://nudger.fr/contact')
  expect(await text('nudger.be')).toContain('https://nudger.be/contact')
  expect(await text('nudger.at')).toContain('https://nudger.at/kontakt')
})

/** Slugs of the pages, translated per edition (ADR 0025, D16): each host answers on its own ones only. */
const SLUGS: [french: string, german: string][] = [
  ['/rechercher', '/suche'],
  ['/comparer', '/vergleich'],
  ['/categories', '/kategorien'],
  ['/classement-et-referencement', '/ranking-und-listung'],
  ['/mentions-legales', '/impressum'],
  ['/politique-confidentialite', '/datenschutz'],
  ['/televiseurs/ecoscore', '/televiseurs/umweltbewertung'],
]

for (const [french, german] of SLUGS) {
  test(`${french} is ${german} in the de-AT edition only`, async ({
    request,
  }) => {
    const status = async (host: string, path: string) =>
      (await get(request, host, path)).status()

    expect(await status('nudger.fr', french)).toBe(200)
    expect(await status('nudger.at', german)).toBe(200)
    expect(await status('nudger.fr', german)).toBe(404)
    expect(await status('nudger.at', french)).toBe(404)
    expect(await status('nudger.be', french)).toBe(200)
    expect(await status('nudger.be', german)).toBe(404)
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

/** Settings of each host, read at run time (docs/internationalisation.md, « Per-host settings »). */
const SETTINGS = [
  {
    host: 'nudger.fr',
    lang: 'fr-FR',
    ogLocale: 'fr_FR',
    manifest: '/site.webmanifest',
    manifestLang: 'en',
    search: '/rechercher',
    offline: 'Vous êtes hors ligne',
  },
  {
    host: 'nudger.at',
    lang: 'de-AT',
    ogLocale: 'de_AT',
    manifest: '/site.de-AT.webmanifest',
    manifestLang: 'de-AT',
    search: '/suche',
    offline: 'Sie sind offline',
  },
  {
    host: 'nudger.be',
    lang: 'fr-BE',
    ogLocale: 'fr_BE',
    manifest: '/site.fr-BE.webmanifest',
    manifestLang: 'fr-BE',
    search: '/rechercher',
    offline: 'Vous êtes hors ligne',
  },
]

for (const settings of SETTINGS) {
  const { host } = settings

  test(`${host} has the settings of its edition`, async ({ request }) => {
    const textOf = async (path: string) =>
      (await get(request, host, path)).text()

    // `error.vue` replaces `app.vue` on an error: both carry the tags (GOU-5182).
    for (const [path, status] of [
      ['/', 200],
      ['/unknown-page-gou5182', 404],
    ] as const) {
      const response = await get(request, host, path)
      const html = await response.text()

      expect(response.status()).toBe(status)
      expect(html.match(/<html[^>]*>/)?.[0].match(/ lang="[^"]*"/g)).toEqual([
        ` lang="${settings.lang}"`,
      ])
      expect(html.match(/<meta property="og:locale"[^>]*>/g)).toEqual([
        `<meta property="og:locale" content="${settings.ogLocale}">`,
      ])
      expect(html.match(/<link rel="manifest"[^>]*>/g)).toEqual([
        `<link rel="manifest" href="${settings.manifest}">`,
      ])
    }
    expect(JSON.parse(await textOf(settings.manifest)).lang).toBe(
      settings.manifestLang
    )
    expect(await textOf('/robots.txt')).toContain(
      `Sitemap: https://${host}/sitemap_index.xml`
    )
    expect(await textOf('/offline')).toContain(settings.offline)

    const redirect = await get(request, host, '/search?q=t%C3%A9l%C3%A9&a=1')
    expect(redirect.status()).toBe(301)
    expect(redirect.headers().location).toBe(
      `${settings.search}?q=t%C3%A9l%C3%A9&a=1`
    )
  })
}

test('the browser counts each edition in its own Plausible site', async ({
  page,
  baseURL,
}) => {
  const domainOf = async (host: string) => {
    await page.goto(`http://${host}:${new URL(baseURL!).port}/`)
    await waitForHydration(page)
    return page.evaluate(
      () =>
        (
          window as unknown as {
            useNuxtApp: () => {
              $config: { public: { plausible: { domain: string } } }
            }
          }
        ).useNuxtApp().$config.public.plausible.domain
    )
  }

  expect(await domainOf('127.0.0.1')).toBe('nudger.fr')
  expect(await domainOf('nudger.at')).toBe('nudger.at')
  expect(await domainOf('nudger.be')).toBe('nudger.be')
})

test('the blog of an edition has no post in another language', async ({
  request,
}) => {
  const posts = async (host: string) =>
    (await (await get(request, host, '/api/blog/articles')).json()).page
      .totalElements

  expect(await posts('nudger.fr')).toBeGreaterThan(0)
  expect(await posts('nudger.at')).toBe(0)
})

/** Data of front-api, in French in the recorded answers whatever the edition: category names, labels of the subsets. */
const FRONT_API_DATA = ['category-list', 'category-navigation', 'category-tv']
  .map(name =>
    readFileSync(new URL(`fixtures/${name}.json`, import.meta.url), 'utf8')
  )
  .join('')

const readCatalogue = (locale: string) =>
  JSON.parse(
    readFileSync(
      new URL(`../../i18n/locales/${locale}.json`, import.meta.url),
      'utf8'
    )
  )

/**
 * Texts of the French catalogue long enough not to be found by chance, without placeholder, plural
 * nor URL: a URL is the same in every language.
 */
const FRENCH_TEXTS = (() => {
  const texts: string[] = []
  const collect = (node: unknown) => {
    if (typeof node === 'string') {
      if (node.length > 24 && !/[{}|@<>&"'’]|^https?:/.test(node))
        texts.push(node)
    } else if (node && typeof node === 'object') {
      Object.values(node).forEach(collect)
    }
  }
  collect(readCatalogue('fr-FR'))
  return texts.filter(text => !FRONT_API_DATA.includes(text))
})()

for (const path of [
  '/',
  '/suche',
  '/kategorien',
  '/opendata',
  '/team',
  '/televiseurs/umweltbewertung',
  '/blog',
  '/vergleich',
  '/ranking-und-listung',
  '/impressum',
  '/datenschutz',
  '/kontakt',
  '/auth/login',
]) {
  test(`${path} of the de-AT edition has no text of the French catalogue`, async ({
    request,
  }) => {
    const html = await (await get(request, 'nudger.at', path)).text()

    expect(FRENCH_TEXTS.filter(text => html.includes(text))).toEqual([])
  })
}

for (const host of ['nudger.fr', 'nudger.be']) {
  test(`${host} does have texts of the French catalogue`, async ({
    request,
  }) => {
    const html = await (await get(request, host, '/')).text()

    expect(
      FRENCH_TEXTS.filter(text => html.includes(text)).length
    ).toBeGreaterThan(5)
  })
}

const PRODUCT = '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

/** Text that a visitor reads, scripts and attributes left out. */
const visibleText = (html: string) =>
  html
    .replace(/<(script|style)\b[\s\S]*?<\/\1\s*>/gi, ' ')
    .replace(/<[^>]*>/g, ' ')
    .replace(/\s+/g, ' ')

for (const path of [
  '/',
  '/rechercher',
  '/categories',
  '/opendata',
  '/equipe',
  '/televiseurs',
  '/televiseurs/ecoscore',
  '/impact-score',
  '/classement-et-referencement',
  '/contact',
  '/auth/login',
  PRODUCT,
]) {
  test(`${path} of the fr-BE edition is in French, without a missing text nor nudger.fr`, async ({
    request,
  }) => {
    const text = visibleText(
      await (await get(request, 'nudger.be', path)).text()
    )
    const groups = Object.keys(readCatalogue('fr-FR')).join('|')

    // A text that is missing is rendered as its key: `home.hero.title`.
    expect(
      text.match(new RegExp(`\\b(?:${groups})(?:\\.[a-zA-Z_]\\w*){2,}`, 'g'))
    ).toBeNull()
    // Only the sentence on the mirrors names nudger.fr: the reference files of the open data are there.
    expect(
      text
        .replace('La version de référence, sur nudger.fr, est sous ODbL.', '')
        .match(/.{0,40}(?:nudger\.fr|en France).{0,40}/gi)
    ).toBeNull()
    // The French code is named as such: Belgium has its own.
    expect(text).not.toMatch(/Code de la consommation(?! français)/)
  })
}

test('the texts of the market replace the French ones on nudger.be only', async ({
  request,
}) => {
  const footerOf = async (host: string) =>
    visibleText(await (await get(request, host, '/contact')).text())

  expect(await footerOf('nudger.fr')).toContain(
    'Nudger.fr est un comparateur de prix'
  )
  expect(await footerOf('nudger.be')).toContain(
    'Nudger est un comparateur de prix'
  )
})

test('the JSON-LD and the canonical of a product are those of nudger.be', async ({
  request,
}) => {
  const html = await (await get(request, 'nudger.be', PRODUCT)).text()

  expect(html).toContain('"inLanguage":"fr-BE"')
  expect(html).not.toContain('"inLanguage":"fr-FR"')
  expect(html).toContain(
    `<link rel="canonical" href="https://nudger.be${PRODUCT}">`
  )
})

for (const [host, lang, search, compare] of [
  ['nudger.at', 'de-AT', '/suche', '/vergleich'],
  ['nudger.be', 'fr-BE', '/rechercher', '/comparer'],
] as const) {
  test(`the client keeps the routes and the language of ${host}`, async ({
    page,
    baseURL,
  }) => {
    const errors: string[] = []
    page.on('console', message => {
      if (/hydration/i.test(message.text())) errors.push(message.text())
    })

    await page.goto(`http://${host}:${new URL(baseURL!).port}${search}`, {
      waitUntil: 'networkidle',
    })

    await expect(page.locator('html')).toHaveAttribute('lang', lang)
    await waitForHydration(page)
    // Navigation on the client only: the router of the browser knows the table of the edition.
    await page.evaluate(
      target =>
        (
          window as unknown as {
            useNuxtApp: () => {
              $router: { push: (path: string) => Promise<unknown> }
            }
          }
        )
          .useNuxtApp()
          .$router.push(target)
          .then(() => undefined),
      compare as string
    )
    await expect(page).toHaveURL(new RegExp(`${compare}$`))
    await expect(page.locator('html')).toHaveAttribute('lang', lang)
    expect(errors).toEqual([])
  })
}

test('a visit started on a 404 keeps the head tags of the edition on the home page', async ({
  page,
  baseURL,
}) => {
  await page.goto(
    `http://nudger.at:${new URL(baseURL!).port}/unknown-page-gou5182`,
    { waitUntil: 'networkidle' }
  )
  // Lost if the page reloads.
  await page.evaluate(() => {
    document.body.dataset.sameDocument = 'true'
  })
  await page.locator('header a[href="/"]').first().click()

  await expect(page).toHaveURL(/nudger\.at:\d+\/$/)
  await expect(page.locator('.error-app')).toHaveCount(0)
  await expect(page.locator('body')).toHaveAttribute(
    'data-same-document',
    'true'
  )
  await expect(page.locator('html')).toHaveAttribute('lang', 'de-AT')
  await expect(page.locator('link[rel="manifest"]')).toHaveCount(1)
  await expect(page.locator('meta[property="og:locale"]')).toHaveCount(1)
})
