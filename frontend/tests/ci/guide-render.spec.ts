import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

/**
 * Opens buying guides in a browser on the production build (GOU-3078). It catches what curl and
 * Vitest miss: a guide turned into a 404 at hydration (PR #3872), a hydration mismatch, and a body
 * hidden until JavaScript runs (GOU-3076).
 *
 * To add a guide: append its public path and title below, then record its vertical in
 * tests/ci/record-front-api-fixtures.mjs (ROUTES) and run that script.
 */
const GUIDES = [
  {
    path: '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes',
    title: 'Quel volume de frigo choisir selon le nombre de personnes ?',
    trail: [
      { name: 'Accueil', path: '/' },
      { name: 'Réfrigérateurs', path: '/frigos' },
    ],
  },
  {
    path: '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
    title: 'OLED, QLED ou LED : quelle dalle de TV choisir ?',
    trail: [
      { name: 'Accueil', path: '/' },
      { name: 'Téléviseurs', path: '/televiseurs' },
    ],
  },
]

const HYDRATION_MESSAGE = /hydration/i

type BrowserErrors = { pageErrors: string[]; hydrationMessages: string[] }

const watchBrowserErrors = (page: Page): BrowserErrors => {
  const errors: BrowserErrors = { pageErrors: [], hydrationMessages: [] }
  page.on('pageerror', error => errors.pageErrors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.hydrationMessages.push(`${message.type()}: ${message.text()}`)
    }
  })
  return errors
}

/** Nuxt sets `isHydrating` to false once the app is mounted and every async setup has resolved. */
const waitForHydration = async (page: Page) => {
  await page.waitForLoadState('networkidle')
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
}

/** Height of the fixed application bar, and offset applied by router.options (GOU-3111). */
const APP_BAR_HEIGHT_PX = 64
const SECTION_SCROLL_OFFSET_PX = 96

/**
 * An anchor must bring its heading just below the fixed application bar, not under it. The poll
 * waits for the final position: a smooth scroll or a late layout shift passes through other values.
 */
const expectHeadingBelowAppBar = async (page: Page, anchor: string) => {
  const heading = page.locator(`[id="${decodeURIComponent(anchor.slice(1))}"]`)
  await expect
    .poll(
      async () =>
        Math.abs(
          (await heading.evaluate(el => el.getBoundingClientRect().top)) -
            SECTION_SCROLL_OFFSET_PX
        ),
      { message: `distance of ${anchor} from ${SECTION_SCROLL_OFFSET_PX} px` }
    )
    .toBeLessThanOrEqual(2)
  const top = await heading.evaluate(el => el.getBoundingClientRect().top)
  expect(top).toBeGreaterThanOrEqual(APP_BAR_HEIGHT_PX)
}

const expectGuide = async (page: Page, title: string) => {
  await expect(page.locator('.error-page')).toHaveCount(0)
  await expect(page.locator('h1')).toHaveText(title)
  await expect(page.locator('.buying-guide__content p').first()).toBeVisible()
}

for (const guide of GUIDES) {
  test.describe(guide.path, () => {
    test('renders and hydrates without error', async ({ page }) => {
      const errors = watchBrowserErrors(page)

      const response = await page.goto(guide.path)
      expect(response?.status()).toBe(200)
      await waitForHydration(page)

      await expectGuide(page, guide.title)
      expect(errors.pageErrors, 'uncaught errors in the page').toEqual([])
      expect(errors.hydrationMessages, 'hydration messages').toEqual([])
    })

    test('stays on the guide through its table of contents and heading anchors', async ({
      page,
    }) => {
      await page.goto(guide.path)
      await waitForHydration(page)

      // The table of contents scrolls to a section (buttons, no URL change).
      const tocEntry = page
        .locator(
          '.buying-guide__toc-rail .sticky-section-navigation__item button'
        )
        .nth(1)
      const tocLabel = (await tocEntry.innerText()).trim()
      await tocEntry.click()
      await expect(
        page
          .locator('.buying-guide__content :is(h2, h3)', { hasText: tocLabel })
          .first()
      ).toBeInViewport()
      await expectGuide(page, guide.title)

      // Each H2/H3 is a link to its own anchor: the router must keep the guide, not reload it as a 404.
      const headingLink = page
        .locator('.buying-guide__content h2 a[href^="#"]')
        .first()
      const anchor = await headingLink.getAttribute('href')
      await headingLink.click()
      await expect
        .poll(() => {
          const url = new URL(page.url())
          return `${url.pathname}${decodeURIComponent(url.hash)}`
        })
        .toBe(`${guide.path}${anchor}`)
      await expectGuide(page, guide.title)
      await expectHeadingBelowAppBar(page, anchor!)
    })

    test('keeps the heading of an anchor below the app bar on a direct load', async ({
      page,
    }) => {
      await page.goto(guide.path)
      await waitForHydration(page)
      const anchor = await page
        .locator('.buying-guide__content h2 a[href^="#"]')
        .last()
        .getAttribute('href')

      await page.goto('about:blank')
      await page.goto(`${guide.path}${anchor}`)
      await waitForHydration(page)

      await expectGuide(page, guide.title)
      await expectHeadingBelowAppBar(page, anchor!)
    })

    test('renders the text of every body link', async ({ page }) => {
      await page.goto(guide.path)
      await waitForHydration(page)

      // A link that loses its default slot still renders, empty (GOU-3372).
      const links = page.locator('.buying-guide__content a.docs-content-link')
      expect(await links.count(), 'body links').toBeGreaterThan(0)
      const emptyLinks = await links.evaluateAll(elements =>
        elements
          .filter(element => !element.textContent?.trim())
          .map(element => element.getAttribute('href'))
      )
      expect(emptyLinks, 'body links without text').toEqual([])
    })

    test.describe('without JavaScript', () => {
      test.use({ javaScriptEnabled: false })

      test('renders its body', async ({ page }) => {
        const response = await page.goto(guide.path)
        expect(response?.status()).toBe(200)

        const firstParagraph = page.locator('.buying-guide__content p').first()
        await expect(firstParagraph).toBeVisible()
        // toBeVisible ignores opacity, and an ancestor at opacity 0 (SectionReveal before JS,
        // GOU-3076) hides the paragraph while its own opacity stays 1: multiply up the tree.
        const effectiveOpacity = await firstParagraph.evaluate(element => {
          let opacity = 1
          for (
            let node: Element | null = element;
            node;
            node = node.parentElement
          ) {
            opacity *= Number(getComputedStyle(node).opacity)
          }
          return opacity
        })
        expect(
          effectiveOpacity,
          'opacity of the first paragraph and its ancestors'
        ).toBe(1)
      })

      // The Google taxonomy put the trail on 3 lines at 390 px, with the category twice (GOU-5011).
      test('shows a one-line trail, the same as its BreadcrumbList', async ({
        page,
      }) => {
        await page.setViewportSize({ width: 390, height: 844 })
        await page.goto(guide.path)

        const crumbs = page.locator('.page-banner__breadcrumbs li')
        const displayed = await crumbs.evaluateAll(items =>
          items.map(item => ({
            name: item.querySelector('.category-navigation-breadcrumbs__label')
              ?.textContent,
            path: item.querySelector('a')?.getAttribute('href'),
          }))
        )
        expect(displayed).toEqual(guide.trail)

        const tops = await crumbs.evaluateAll(items =>
          items.map(item => Math.round(item.getBoundingClientRect().top))
        )
        expect(new Set(tops).size, 'lines of the trail').toBe(1)

        const jsonLd = (
          await page
            .locator('script[type="application/ld+json"]')
            .allTextContents()
        ).map(text => JSON.parse(text))
        const lists = jsonLd.filter(
          entry => entry['@type'] === 'BreadcrumbList'
        )
        expect(lists).toHaveLength(1)
        expect(
          lists[0].itemListElement.map(
            (entry: { position: number; name: string; item: string }) => ({
              position: entry.position,
              name: entry.name,
              path: new URL(entry.item).pathname,
            })
          )
        ).toEqual(
          guide.trail.map((crumb, i) => ({ position: i + 1, ...crumb }))
        )
      })
    })
  })
}

// No guide links to another one yet: the router push stands for an in-app link (NuxtLink). The
// browser then loads the guide through /api/docs/content instead of the server-rendered payload.
test('opens another guide through in-app navigation', async ({ page }) => {
  const [from, to] = GUIDES
  const errors = watchBrowserErrors(page)

  await page.goto(from.path)
  await waitForHydration(page)

  const docsContent = page.waitForResponse(response =>
    response.url().includes('/api/docs/content')
  )
  await page.evaluate(path => {
    const root = document.querySelector('#__nuxt') as Element & {
      __vue_app__: { $nuxt: { $router: { push: (to: string) => unknown } } }
    }
    return root.__vue_app__.$nuxt.$router.push(path)
  }, to.path)

  expect((await docsContent).status()).toBe(200)
  await expect(page).toHaveURL(new RegExp(`${to.path}$`))
  await page.waitForLoadState('networkidle')
  await expectGuide(page, to.title)
  expect(errors.pageErrors, 'uncaught errors in the page').toEqual([])
})

/** What the stub answers to `/category`: the guides the home page must link. */
const { body: verticals } = JSON.parse(
  readFileSync(
    join(import.meta.dirname, 'fixtures', 'category-list.json'),
    'utf8'
  )
) as {
  body: Array<{
    enabled?: boolean
    verticalHomeUrl: string
    guides?: string[]
    guideTitles?: Record<string, string>
  }>
}

// GOU-4729: the links are in the server HTML, under the real titles, without JavaScript.
test.describe('guides of the home page', () => {
  test.use({ javaScriptEnabled: false })

  test('one link per published guide, under its title', async ({ page }) => {
    const expected = verticals
      .filter(({ enabled }) => enabled !== false)
      .flatMap(({ verticalHomeUrl, guides = [], guideTitles = {} }) =>
        guides.map(slug => [`/${verticalHomeUrl}/${slug}`, guideTitles[slug]])
      )
    expect(expected.length).toBeGreaterThan(0)

    expect((await page.goto('/'))?.status()).toBe(200)

    const links = await page
      .getByTestId('home-crawl-links')
      .getByRole('link')
      .evaluateAll(elements =>
        elements.map(element => [
          element.getAttribute('href'),
          element.textContent?.trim(),
        ])
      )
    expect(links.sort()).toEqual(expected.sort())
  })
})
