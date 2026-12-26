import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

import { expect, test, type APIRequestContext } from '@playwright/test'

import { crawlPage } from './hreflang-validator'

/**
 * A buying guide belongs to one edition, given by its folder (ADR 0025, GOU-5255). The German guide is a trial one, in
 * tests/ci/fixtures/guides: the build must have CI_TEST_GUIDES=true. The other server has the de-AT edition closed.
 */
const CLOSED_URL = `http://127.0.0.1:${process.env.CI_FORMER_APP_PORT ?? 4103}`

const GERMAN = '/televiseurs/oled-oder-qled-testratgeber'
const FRENCH = '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'

const get = (
  request: APIRequestContext,
  host: string,
  path: string,
  server = ''
) =>
  request.get(`${server}${path}`, {
    headers: {
      host,
      'x-forwarded-host': host,
      'x-forwarded-proto': 'https',
    },
    maxRedirects: 0,
  })

for (const { host, lang, path, title } of [
  {
    host: 'nudger.fr',
    lang: 'fr-FR',
    path: FRENCH,
    title: 'OLED, QLED ou LED : quelle dalle de TV choisir ?',
  },
  {
    host: 'nudger.at',
    lang: 'de-AT',
    path: GERMAN,
    title: 'OLED oder QLED: Testratgeber',
  },
]) {
  test(`${host} serves its guide, indexable and without alternate`, async ({
    request,
  }) => {
    const response = await get(request, host, path)
    const html = await response.text()
    const url = `https://${host}${path}`

    expect(response.status()).toBe(200)
    expect(response.headers()['x-robots-tag']).toBeUndefined()
    expect(html).toContain(` lang="${lang}"`)
    expect(html.match(/<h1[^>]*>(.*?)<\/h1>/s)?.[1]).toContain(title)
    expect(crawlPage(url, html)).toEqual({
      url,
      canonical: url,
      isNoindex: false,
      alternates: [],
    })
  })
}

// The shipped German guides (GOU-5286), for the verticals recorded in tests/ci/fixtures. The stub keeps the French
// address of a vertical in every edition.
for (const [verticalId, address] of [
  ['dishwasher', '/lave-vaisselles'],
  ['refrigerator', '/frigos'],
  ['tv', '/televiseurs'],
] as const) {
  test(`nudger.at alone serves the German guides of ${verticalId}`, async ({
    request,
  }) => {
    const folder = join(
      process.cwd(),
      '../verticals/src/main/resources/guides',
      verticalId,
      'de'
    )
    const files = readdirSync(folder)
    expect(files.length).toBeGreaterThan(0)

    for (const file of files) {
      const path = `${address}/${file.replace(/\.md$/, '')}`
      const title = readFileSync(join(folder, file), 'utf8').match(
        /^title: "(.+)"$/m
      )?.[1]
      const german = await get(request, 'nudger.at', path)

      expect(german.status(), path).toBe(200)
      expect(
        (await german.text()).match(/<h1[^>]*>(.*?)<\/h1>/s)?.[1],
        path
      ).toContain(title)
      expect((await get(request, 'nudger.fr', path)).status(), path).toBe(404)
    }
  })
}

for (const [host, path] of [
  ['nudger.fr', GERMAN],
  ['nudger.be', GERMAN],
  ['nudger.at', FRENCH],
  // The folder of the language is not an address.
  ['nudger.fr', '/guides/de/oled-oder-qled-testratgeber'],
] as const) {
  test(`${host} answers 404 on ${path}`, async ({ request }) => {
    expect((await get(request, host, path)).status()).toBe(404)
  })
}

test('a French guide stays out of the index of nudger.be', async ({
  request,
}) => {
  const response = await get(request, 'nudger.be', FRENCH)

  expect(response.status()).toBe(200)
  expect(crawlPage('', await response.text()).isNoindex).toBe(true)
})

test('each edition lists its own guides only', async ({ request }) => {
  const guidesOf = async (host: string, path: string) => {
    const html = await (await get(request, host, path)).text()
    return [GERMAN, FRENCH].filter(guide => html.includes(`href="${guide}"`))
  }

  for (const [french, german] of [
    ['/categories', '/kategorien'],
    ['/televiseurs', '/televiseurs'],
  ] as const) {
    expect(await guidesOf('nudger.fr', french), french).toEqual([FRENCH])
    expect(await guidesOf('nudger.at', german), german).toEqual([GERMAN])
    expect(await guidesOf('nudger.be', french), french).toEqual([])
  }
})

for (const [host, titles] of [
  [
    '127.0.0.1',
    [
      'Combien de ports HDMI faut-il sur une TV ?',
      'OLED, QLED ou LED : quelle dalle de TV choisir ?',
    ],
  ],
  ['nudger.at', ['OLED oder QLED: Testratgeber']],
] as const) {
  test(`the category page of ${host} shows the titles of its guides, served then hydrated`, async ({
    page,
    request,
  }) => {
    const served = await (await get(request, host, '/televiseurs')).text()
    const servedTitles = [
      ...served.matchAll(/category-doc-rail__link[^>]*>([^<]*)</g),
    ].map(([, title]) => title)
    expect(servedTitles).toEqual(expect.arrayContaining([...titles]))

    const listCalls: string[] = []
    page.on('request', sent => {
      if (new URL(sent.url()).pathname === '/api/categories') {
        listCalls.push(sent.url())
      }
    })
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto(
      `http://${host}:${process.env.CI_APP_PORT ?? 4108}/televiseurs`
    )
    await page.waitForLoadState('networkidle')

    await expect(page.locator('.category-doc-rail__link')).toHaveText(
      servedTitles
    )
    expect(listCalls).toEqual([])
  })
}

test('the German guide is noindex while de-AT is closed', async ({
  request,
}) => {
  const response = await get(request, 'nudger.at', GERMAN, CLOSED_URL)

  expect(response.status()).toBe(200)
  expect(response.headers()['x-robots-tag']).toBe('noindex, follow')
  expect(crawlPage('', await response.text()).isNoindex).toBe(true)
})

test('the German guide hydrates without error', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (/hydration/i.test(message.text())) {
      errors.push(message.text())
    }
  })

  const port = process.env.CI_APP_PORT ?? 4108
  await page.goto(`http://nudger.at:${port}${GERMAN}`)
  await page.waitForLoadState('networkidle')

  await expect(page.locator('h1')).toHaveText('OLED oder QLED: Testratgeber')
  await expect(page.locator('.error-page')).toHaveCount(0)
  expect(errors).toEqual([])
})
