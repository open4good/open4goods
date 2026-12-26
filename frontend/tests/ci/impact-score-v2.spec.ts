import { readFileSync } from 'node:fs'
import {
  expect,
  test,
  type APIRequestContext,
  type Page,
} from '@playwright/test'

/**
 * /impact-score behind `methodPagesV2Enabled` (GOU-5335), on the main app server, which has the flag on: anchors, links to the method pages in the server HTML, no list of criteria, and a payload without the category configurations
 * (190 658 bytes on beta before). The flag-off page, on the second server, gets the lighter payload too.
 */
const V2_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const FORMER_URL = `http://127.0.0.1:${process.env.CI_FORMER_APP_PORT ?? 4103}`
const PATH = '/impact-score'
const MAX_PAYLOAD_BYTES = 40_000

const readJson = (path: string) =>
  JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8'))

const OPEN_CATEGORIES = (
  readJson('./fixtures/category-list.json').body as {
    enabled: boolean
    order: number
    verticalHomeUrl: string
  }[]
)
  .filter(category => category.enabled)
  .sort((a, b) => a.order - b.order)

const SECTION_IDS = [
  'what',
  'methodology',
  'not',
  'read',
  'colour',
  'limits',
  'history',
]

const getHtml = async (request: APIRequestContext, url: string, host = '') => {
  const response = await request.get(url, {
    headers: host
      ? { host, 'x-forwarded-host': host, 'x-forwarded-proto': 'https' }
      : {},
  })
  expect(response.status()).toBe(200)
  return response.text()
}

const readPayload = (html: string) =>
  html.match(/<script[^>]*id="__NUXT_DATA__"[^>]*>(.*?)<\/script>/s)?.[1] ?? ''

const visibleText = (html: string) =>
  html
    .replace(/<(script|style)\b[\s\S]*?<\/\1\s*>/gi, ' ')
    .replace(/<[^>]*>/g, ' ')
    .replace(/\s+/g, ' ')

/** Links of the page itself, without the menus and the footer. */
const readMainLinks = (html: string) => {
  const start = html.indexOf('class="impact-score-page ')
  expect(start).toBeGreaterThan(0)
  return [
    ...html
      .slice(start, html.indexOf('<footer', start))
      .matchAll(/<a\b[^>]*\bhref="([^"]*)"/g),
  ].map(match => match[1]!)
}

const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

test('the server HTML links the sections and the method page of each open category', async ({
  request,
}) => {
  const html = await getHtml(request, `${V2_URL}${PATH}`)
  const links = readMainLinks(html)

  expect(links.filter(href => href.startsWith('#'))).toEqual(
    SECTION_IDS.map(id => `#${id}`)
  )
  expect(
    [...html.matchAll(/<section id="([^"]*)"/g)].map(match => match[1])
  ).toEqual(SECTION_IDS)
  expect(links.filter(href => href.endsWith('/ecoscore'))).toEqual(
    OPEN_CATEGORIES.map(category => `/${category.verticalHomeUrl}/ecoscore`)
  )
  expect(visibleText(html)).not.toMatch(/\bHDR|\bTCO\b|diagonale/i)
})

for (const [state, url] of [
  ['on', `${V2_URL}${PATH}`],
  ['off', `${FORMER_URL}${PATH}`],
] as const) {
  test(`the payload leaves the category configurations out, flag ${state}`, async ({
    request,
  }) => {
    const payload = readPayload(await getHtml(request, url))

    expect(payload).toContain('impact-score-verticals')
    expect(payload).not.toMatch(
      /"(?:attributesConfig|nudgeToolConfig|popularAttributes)"/
    )
    expect(Buffer.byteLength(payload)).toBeLessThanOrEqual(MAX_PAYLOAD_BYTES)
    // State of the list of criteria, gone with it.
    expect(payload.includes('impact-score-criteria')).toBe(state === 'off')
  })
}

test('the page is the former one with the flag off', async ({ request }) => {
  const html = await getHtml(request, `${FORMER_URL}${PATH}`)

  expect(html).toContain('impact-score-methodology__card')
  expect(html).not.toContain('impact-score-toc')
})

for (const [host, locale, methodPage] of [
  ['nudger.at', 'de-AT', '/televiseurs/umweltbewertung'],
  ['nudger.be', 'fr-FR', '/televiseurs/ecoscore'],
] as const) {
  test(`${host} has its texts and links`, async ({ request }) => {
    const html = await getHtml(request, `${V2_URL}${PATH}`, host)
    const text = visibleText(html).replaceAll('&#39;', "'")
    const { toc, sections } = readJson(`../../i18n/locales/${locale}.json`)
      .impactScorePage as {
      toc: { title: string; items: Record<string, string> }
      sections: { methodology: { criteria: string } }
    }

    for (const expected of [
      toc.title,
      ...Object.values(toc.items),
      sections.methodology.criteria,
    ]) {
      expect(text).toContain(expected)
    }
    expect(text).not.toContain('impactScorePage.')
    expect(readMainLinks(html)).toContain(methodPage)
    if (locale === 'de-AT') {
      expect(text).not.toMatch(/Sur cette page|critères|catégorie/)
    }
  })
}

for (const [name, viewport] of [
  ['phone', { width: 390, height: 844 }],
  ['small desktop', { width: 1024, height: 768 }],
  ['desktop', { width: 1440, height: 900 }],
] as const) {
  test.describe(`on a ${name}`, () => {
    test.use({ viewport })

    test('the page fits the screen and its targets are 24 px high', async ({
      page,
    }) => {
      await page.goto(`${V2_URL}${PATH}`)
      await waitForHydration(page)

      const overflow = await page.evaluate(
        () =>
          document.documentElement.scrollWidth -
          document.documentElement.clientWidth
      )
      expect(overflow).toBeLessThanOrEqual(0)

      const heights = await page
        .locator('.impact-score-toc a, #methodology a')
        .evaluateAll(links =>
          links.map(link => link.getBoundingClientRect().height)
        )
      expect(heights).toHaveLength(SECTION_IDS.length + OPEN_CATEGORIES.length)
      expect(Math.min(...heights)).toBeGreaterThanOrEqual(24)
    })

    // The metrics of the fallback font depend on the machine (`local('Arial')`), so the total shift of a font swap
    // does too. Without the web font, the shift left is the one of the page; the anchors keep their height with it.
    test('nothing moves at hydration, and the anchors keep their height when the font arrives', async ({
      page,
    }) => {
      const readTocHeight = () =>
        page
          .locator('.impact-score-toc')
          .evaluate(toc => toc.getBoundingClientRect().height)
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
      await page.route('**/*.woff2', route => route.abort())
      await page.goto(`${V2_URL}${PATH}`)
      await waitForHydration(page)
      await page.waitForLoadState('networkidle')
      expect(
        await page.evaluate(
          () => (window as unknown as { __cls: number }).__cls
        )
      ).toBeLessThanOrEqual(0.1)
      const fallbackHeight = await readTocHeight()

      await page.unroute('**/*.woff2')
      await page.reload()
      await waitForHydration(page)
      await page.evaluate(() => document.fonts.ready)
      expect(
        await page.evaluate(() =>
          [...document.fonts].some(
            font =>
              font.family.includes('Hanken Grotesk') && font.status === 'loaded'
          )
        )
      ).toBe(true)
      expect(await readTocHeight()).toBe(fallbackHeight)
    })

    for (const javaScriptEnabled of [true, false]) {
      test.describe(`JavaScript ${javaScriptEnabled ? 'on' : 'off'}`, () => {
        test.use({ javaScriptEnabled })

        test('an anchor shows its title under the site header', async ({
          page,
        }) => {
          await page.goto(`${V2_URL}${PATH}`)
          if (javaScriptEnabled) await waitForHydration(page)
          await page.locator('.impact-score-toc a[href="#read"]').click()

          const readTop = () =>
            page
              .locator('#impact-score-read-title')
              .evaluate(title => title.getBoundingClientRect().top)
          // The site header is 64 px high.
          await expect.poll(readTop).toBeLessThan(200)
          expect(await readTop()).toBeGreaterThanOrEqual(64)
        })
      })
    }
  })
}
