import {
  expect,
  test,
  type Browser,
  type Page,
  type Route,
} from '@playwright/test'

/**
 * A page served in 200 keeps its content when `/api/categories*` fails in the browser (GOU-5437). A bare `await`
 * asked for the category again at hydration: one failed call replaced the page by error.vue and its noindex, and
 * emptied it for a crawler, which Nuxt never shows the error page to.
 */
const PAGES = [
  { name: 'sub-category', path: '/televiseurs/televiseur-oled' },
  {
    name: 'guide',
    path: '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
  },
  { name: 'method page', path: '/televiseurs/ecoscore' },
]

const answer = (status: number, body: string) => (route: Route) =>
  route.fulfill({ status, contentType: 'application/json', body })

const FAILURES: Record<string, (route: Route) => Promise<void>> = {
  'a cut connection': route => route.abort(),
  'a 404': answer(404, '{}'),
  'a 429': answer(429, '{}'),
  'a 500': answer(500, '{}'),
  'an empty answer': answer(200, '[]'),
}

const CRAWLER_USER_AGENT =
  'Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko; compatible; Googlebot/2.1; +http://www.google.com/bot.html) Chrome/140.0.0.0 Safari/537.36'

const TOAST = '[data-test="client-error-toast"] .v-snackbar__wrapper'
const NOT_FOUND_TITLE = 'Nous ne trouvons pas cette page'

const CATEGORY_API = /\/api\/categories(?:[/?]|$)/

/** Nuxt sets `isHydrating` to false once the app is mounted and every async setup has resolved. */
const waitForHydration = async (page: Page) => {
  await page.waitForLoadState('networkidle')
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
}

/** What a visitor and a search engine read of the page. */
const readPage = (page: Page) =>
  page.evaluate(() => ({
    title: document.title,
    robots:
      document.querySelector('meta[name="robots"]')?.getAttribute('content') ??
      null,
    h1: document.querySelector('h1')?.textContent?.trim(),
    headings: [...document.querySelectorAll('main h2')].map(heading =>
      heading.textContent?.trim()
    ),
  }))

/** The page as the server sends it, read in a browser without JavaScript. */
const readServerPage = async (browser: Browser, path: string) => {
  const context = await browser.newContext({ javaScriptEnabled: false })
  const page = await context.newPage()
  const response = await page.goto(path)
  expect(response?.status()).toBe(200)
  const content = await readPage(page)
  await context.close()
  expect(content.robots).toBeNull()
  expect(content.h1).toBeTruthy()
  return content
}

for (const { name, path } of PAGES) {
  test.describe(`${name} ${path}`, () => {
    for (const [failure, fail] of Object.entries(FAILURES)) {
      test(`keeps its content over ${failure}`, async ({ page, browser }) => {
        const server = await readServerPage(browser, path)

        const calls: string[] = []
        const hydrationMessages: string[] = []
        page.on('console', message => {
          if (/hydration/i.test(message.text())) {
            hydrationMessages.push(message.text())
          }
        })
        await page.route(CATEGORY_API, route => {
          calls.push(new URL(route.request().url()).pathname)
          return fail(route)
        })
        await page.goto(path)
        await waitForHydration(page)

        expect(await readPage(page)).toEqual(server)
        expect(calls, 'category calls at hydration').toEqual([])
        expect(hydrationMessages).toEqual([])
      })
    }
  })
}

/**
 * The last resort, app/plugins/client-error-toast.client.ts: any other error of the hydration. It is provoked by a
 * payload without the category, which sends the page back to the failing call.
 */
test.describe('a hydration that fails', () => {
  const path = PAGES[0].path

  const openWithoutHydratedCategory = async (
    page: Page,
    fail: (route: Route) => Promise<void>
  ) => {
    await page.route(CATEGORY_API, fail)
    await page.route(`**${path}`, async route => {
      const response = await route.fetch()
      const html = await response.text()
      const withoutCategory = html.replace(
        '"$scategories-current"',
        '"$sremoved-by-the-test"'
      )
      expect(withoutCategory).not.toBe(html)
      await route.fulfill({ response, body: withoutCategory })
    })
    await page.goto(path)
  }

  for (const [visitor, userAgent] of [
    ['a visitor', undefined],
    ['a crawler', CRAWLER_USER_AGENT],
  ] as const) {
    test.describe(visitor, () => {
      test.use(userAgent ? { userAgent } : {})

      for (const failure of ['a cut connection', 'an empty answer']) {
        test(`keeps the server page over ${failure}`, async ({
          page,
          browser,
        }) => {
          const server = await readServerPage(browser, path)
          await openWithoutHydratedCategory(page, FAILURES[failure]!)

          await expect(page.locator(TOAST)).toBeVisible()
          await page.waitForLoadState('networkidle')
          expect(await readPage(page)).toEqual(server)
        })
      }
    })
  }

  test('leaves working links in the server page', async ({ page }) => {
    await openWithoutHydratedCategory(page, FAILURES['a cut connection']!)
    await expect(page.locator(TOAST)).toBeVisible()
    await page.unroute(CATEGORY_API)

    await page.locator('main a[href="/televiseurs"]').first().click()
    await expect(page).toHaveURL(/\/televiseurs$/)
    await waitForHydration(page)
    await expect(page.locator('h1')).toHaveText('Téléviseurs')
  })
})

test.describe('a page that does not exist', () => {
  const UNKNOWN = '/televiseurs/guide-inconnu-gou5437'

  test('is a 404 of the server', async ({ page }) => {
    const response = await page.goto(UNKNOWN)
    expect(response?.status()).toBe(404)
    await expect(page.locator('h1')).toHaveText(NOT_FOUND_TITLE)
    await page.waitForLoadState('networkidle')
    await expect(page.locator('h1')).toHaveText(NOT_FOUND_TITLE)
  })

  test('shows the error page after an in-app navigation', async ({ page }) => {
    await page.goto(PAGES[0].path)
    await waitForHydration(page)
    await page.evaluate(unknown => {
      const root = document.querySelector('#__nuxt') as Element & {
        __vue_app__: {
          $nuxt: { $router: { push: (to: string) => Promise<unknown> } }
        }
      }
      void root.__vue_app__.$nuxt.$router.push(unknown)
    }, UNKNOWN)

    await expect(page.locator('h1')).toHaveText(NOT_FOUND_TITLE)
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute(
      'content',
      /noindex/
    )
  })
})
