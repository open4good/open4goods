import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { scrollThrough } from './scroll-through'
import { readContrastFailures } from './text-contrast'

/**
 * Method page of a category (GOU-5337): the weights add up to 100 % and read the same in the three places of the page,
 * on both sides of `methodPagesV2Enabled`; behind the flag, titles, criteria table and phone layout.
 */
const V2_URL = `http://127.0.0.1:${process.env.CI_FORMER_APP_PORT ?? 4103}`
const V1_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const PATH = '/televiseurs/ecoscore'

const readJson = (path: string) =>
  JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8'))

const CRITERIA_COUNT = Object.keys(
  readJson('./fixtures/category-tv.json').body.impactScoreConfig
    .criteriasPonderation
).length

// Without a service worker, the offline-ready snackbar never opens: read during its fade, its texts fell under AA.
test.use({ serviceWorkers: 'block' })

/** Name and weight of each row of a block. */
const readWeights = (
  page: Page,
  row: string,
  name: string,
  weight: string
): Promise<Record<string, string>> =>
  page
    .locator(row)
    .evaluateAll(
      (rows, [nameSelector, weightSelector]) =>
        Object.fromEntries(
          rows.map(element => [
            element.querySelector(nameSelector)!.textContent!.trim(),
            element.querySelector(weightSelector)!.textContent!.trim(),
          ])
        ),
      [name, weight] as const
    )

for (const { state, url, criteria } of [
  {
    state: 'on',
    url: V2_URL,
    criteria: [
      '[data-test="impact-criteria-row"]',
      'th',
      '.impact-criteria-table__weight',
    ],
  },
  {
    state: 'off',
    url: V1_URL,
    criteria: [
      '[data-test="impact-criteria-card"]',
      'h3',
      '.category-ecoscore__criteria-coefficient',
    ],
  },
] as const) {
  test.describe(`server HTML, flag ${state}`, () => {
    test.use({ javaScriptEnabled: false })

    test('the weights add up to 100 % and are the same in the three places', async ({
      page,
    }) => {
      await page.goto(`${url}${PATH}`)

      const shown = await readWeights(page, ...criteria)
      const labels = Object.values(shown)
      expect(labels).toHaveLength(CRITERIA_COUNT)
      expect(
        labels.reduce((total, label) => total + Number.parseInt(label, 10), 0)
      ).toBe(100)
      // French format: a no-break space before the sign.
      for (const label of labels) expect(label).toMatch(/^\d+[\u00a0\u202f]%$/)

      for (const table of ['criteria-table', 'comparison-table']) {
        expect(
          await readWeights(
            page,
            `[data-test="${table}"] tbody tr`,
            'th',
            'td'
          ),
          table
        ).toEqual(shown)
      }
    })
  })
}

test('the flag off keeps the title of the category and the cards', async ({
  page,
}) => {
  await page.goto(`${V1_URL}${PATH}`)

  await expect(page.locator('h1')).toHaveText('Téléviseurs')
  await expect(page.locator('[data-test="impact-criteria-card"]')).toHaveCount(
    CRITERIA_COUNT
  )
  await expect(page.locator('[data-test="impact-criteria-table"]')).toHaveCount(
    0
  )
})

for (const [host, locale, path, h1] of [
  ['127.0.0.1', 'fr-FR', PATH, 'Impact Score des téléviseurs'],
  ['nudger.be', 'fr-FR', PATH, 'Impact Score des téléviseurs'],
  [
    'nudger.at',
    'de-AT',
    '/televiseurs/umweltbewertung',
    'ImpactScore für Téléviseurs',
  ],
] as const) {
  test(`${host} has its title and its texts`, async ({ request }) => {
    const response = await request.get(`${V2_URL}${path}`, {
      headers: { host, 'x-forwarded-host': host, 'x-forwarded-proto': 'https' },
    })
    expect(response.status()).toBe(200)
    const html = await response.text()
    const text = html
      .slice(html.indexOf('<h1'), html.indexOf('<footer'))
      .replace(/<(script|style)\b[\s\S]*?<\/\1\s*>/gi, ' ')
      .replace(/<[^>]*>/g, ' ')
      .replaceAll('&#39;', "'")
      .replace(/\s+/g, ' ')
    const { hero, criteriaTable } = readJson(
      `../../i18n/locales/${locale}.json`
    ).category.ecoscorePage as Record<string, Record<string, string>>

    expect(html.match(/<h1[^>]*>([\s\S]*?)<\/h1>/)?.[1]?.trim()).toBe(h1)
    expect(text).toContain(hero!.sentence!.split('{category}')[0])
    for (const expected of Object.values(criteriaTable!)) {
      expect(text).toContain(expected)
    }
    expect(text).not.toMatch(/category\.ecoscorePage|components\.impactScore/)
    if (locale === 'de-AT') {
      expect(text).not.toMatch(/Critères|Poids|la note des|Plus c'est/)
    }
  })
}

for (const theme of [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
] as const) {
  for (const width of [390, 1440]) {
    for (const { state, url, path } of [
      { state: 'on', url: V2_URL, path: PATH },
      { state: 'off', url: V1_URL, path: PATH },
      { state: 'on', url: V2_URL, path: '/impact-score' },
    ]) {
      test(`${path} has no text under AA in ${theme.vuetify} (${width} px), flag ${state}`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          { name: 'open4goods-preferred-theme', value: theme.cookie, url },
        ])
        await page.emulateMedia({ colorScheme: theme.cookie })
        await page.setViewportSize({ width, height: 900 })
        await page.goto(`${url}${path}`, { waitUntil: 'networkidle' })
        await expect(page.locator('.v-application')).toHaveClass(
          new RegExp(`v-theme--${theme.vuetify}`)
        )
        await scrollThrough(page)
        await page.waitForTimeout(800)

        const { failures, measured } = await readContrastFailures(page)
        expect(failures).toEqual([])
        expect(measured).toBeGreaterThan(50)
      })
    }
  }
}

for (const width of [390, 360]) {
  test.describe(`${width} px`, () => {
    test.use({ viewport: { width, height: 844 }, isMobile: true })

    test('no table scrolls sideways and the descriptions go under the names', async ({
      page,
    }) => {
      await page.goto(`${V2_URL}${PATH}`, { waitUntil: 'networkidle' })

      const cut = await page.evaluate(() =>
        [document.documentElement, ...document.querySelectorAll('table')]
          .flatMap(element => [element, element.parentElement])
          .filter(element => element && !element.closest('.d-sr-only'))
          .filter(element => element!.scrollWidth > element!.clientWidth + 1)
          .map(element => `${element!.tagName}.${element!.className}`)
      )
      expect(cut).toEqual([])

      const row = page.locator('[data-test="impact-criteria-row"]').first()
      const [name, description, weight] = await Promise.all(
        [
          'th',
          '.impact-criteria-table__description',
          '.impact-criteria-table__weight',
        ].map(async selector => (await row.locator(selector).boundingBox())!)
      )
      expect(description!.y).toBeGreaterThanOrEqual(name!.y + name!.height)
      expect(weight!.y).toBeLessThan(name!.y + name!.height)
      expect(weight!.x + weight!.width).toBeLessThanOrEqual(width)

      // The rows are grids there: the roles keep them a table for a screen reader.
      const table = page.getByRole('table', {
        name: 'Critères de la note, description et poids',
      })
      await expect(table.getByRole('columnheader')).toHaveCount(3)
      await expect(table.getByRole('rowheader')).toHaveCount(CRITERIA_COUNT)
    })

    test('nothing moves at load', async ({ page }) => {
      await page.addInitScript(() => {
        const state = window as unknown as { __cls: number }
        state.__cls = 0
        new PerformanceObserver(list => {
          for (const entry of list.getEntries() as unknown as {
            value: number
            hadRecentInput: boolean
          }[]) {
            if (!entry.hadRecentInput) state.__cls += entry.value
          }
        }).observe({ type: 'layout-shift', buffered: true })
      })
      // The metrics of the fallback font depend on the machine: without the web font, the shift left is the page's.
      await page.route('**/*.woff2', route => route.abort())
      await page.goto(`${V2_URL}${PATH}`, { waitUntil: 'networkidle' })
      expect(
        await page.evaluate(
          () => (window as unknown as { __cls: number }).__cls
        )
      ).toBeLessThanOrEqual(0.1)
    })
  })
}
