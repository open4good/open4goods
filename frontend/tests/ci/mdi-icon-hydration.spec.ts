import { expect, test, type Page } from '@playwright/test'

/**
 * `mdi-*` icon names are resolved by `app/plugins/vuetify-icons.ts` (GOU-4343): the server writes
 * the path of each icon it renders into the payload, the client hydrates from it and loads the
 * full table (`app/utils/mdi-icons.ts`) out of the entry chunk, once idle or when an icon the
 * server did not render needs it. Fails when a visible icon renders an empty path, when an icon
 * of the server HTML changes its path (hydration or table load: a blink), on a hydration
 * message, or when the table is back in the entry chunk.
 */
const ARTICLE = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const CATEGORY = '/televiseurs'
const PAGES = ['/', ARTICLE, CATEGORY]
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1280, height: 900 },
]
// First and last names of the table: a script that holds both is the table chunk.
const TABLE_MARKERS = ['mdi-access-point-network', 'mdi-wrench-outline']
const HYDRATION_MESSAGE = /hydration/i

type IconWindow = Window & { __iconPathChanges?: string[] }

/** Records every change of an icon path that was not empty (server HTML or rendered). */
const recordIconPathChanges = () => {
  const changes: string[] = []
  ;(window as IconWindow).__iconPathChanges = changes
  new MutationObserver(mutations => {
    for (const mutation of mutations) {
      const target = mutation.target as Element
      if (
        mutation.oldValue &&
        target.closest('svg.v-icon__svg') &&
        target.getAttribute('d') !== mutation.oldValue
      ) {
        changes.push(
          `${mutation.oldValue.slice(0, 24)}… -> ${String(target.getAttribute('d')).slice(0, 24)}…`
        )
      }
    }
  }).observe(document, {
    subtree: true,
    attributes: true,
    attributeFilter: ['d'],
    attributeOldValue: true,
  })
}

const watchPage = async (page: Page) => {
  const scripts = new Map<string, Promise<string>>()
  const errors: string[] = []
  await page.addInitScript(recordIconPathChanges)
  page.on('response', response => {
    if (/\/_nuxt\/.+\.js$/.test(response.url())) {
      scripts.set(
        response.url(),
        response.text().catch(() => '')
      )
    }
  })
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.push(`${message.type()}: ${message.text()}`)
    }
  })
  const tableScripts = async () => {
    const found: string[] = []
    for (const [url, body] of scripts) {
      const text = await body
      if (TABLE_MARKERS.every(marker => text.includes(marker))) {
        found.push(url)
      }
    }
    return found
  }
  return { tableScripts, errors }
}

const waitForHydration = async (page: Page) => {
  await page.waitForLoadState('networkidle')
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
}

/** Visible icons whose path is empty, by the classes of their `v-icon`. */
const emptyVisibleIcons = (page: Page, scope = 'body') =>
  page.evaluate(
    selector =>
      [...document.querySelectorAll(`${selector} svg.v-icon__svg`)]
        .filter(svg => svg.checkVisibility())
        .filter(svg => !svg.querySelector('path')?.getAttribute('d'))
        .map(svg => svg.parentElement?.className ?? 'v-icon'),
    scope
  )

/** `mdi-*` paths the server sent in the payload. */
const servedPaths = (page: Page) =>
  page.evaluate(() => {
    const root = document.querySelector('#__nuxt') as Element & {
      __vue_app__: {
        $nuxt: { payload: { state: Record<string, Record<string, string>> } }
      }
    }
    return root.__vue_app__.$nuxt.payload.state['$snudger:svg-icon-paths'] ?? {}
  })

const iconPathChanges = (page: Page) =>
  page.evaluate(() => (window as IconWindow).__iconPathChanges ?? [])

test.describe('mdi icons in the server HTML', () => {
  for (const path of PAGES) {
    test(`${path} renders no empty icon path`, async ({ request }) => {
      const response = await request.get(path)
      expect(response.status(), path).toBe(200)
      const html = await response.text()
      expect(html).toContain('v-icon__svg')
      expect(html.match(/<path d=""/g) ?? []).toEqual([])
    })
  }
})

test.describe('mdi icons at hydration', () => {
  for (const viewport of VIEWPORTS) {
    for (const path of PAGES) {
      test(`${path} at ${viewport.width} px keeps the server paths`, async ({
        page,
      }) => {
        await page.setViewportSize(viewport)
        const watched = await watchPage(page)
        await page.goto(path)
        await waitForHydration(page)

        // The server sent the paths of the `mdi-*` icons of its HTML, and only those.
        const served = Object.entries(await servedPaths(page))
        expect(served.length).toBeGreaterThan(0)
        const html = await (await page.request.get(path)).text()
        expect(
          served
            .filter(([, d]) => !html.includes(`<path d="${d}"`))
            .map(([name]) => name)
        ).toEqual([])

        // The table is loaded once the app is idle, from its own chunk.
        await expect.poll(watched.tableScripts).toHaveLength(1)
        const entry = await page
          .locator('script[type="module"][src]')
          .first()
          .getAttribute('src')
        expect(await watched.tableScripts()).not.toContainEqual(
          expect.stringContaining(String(entry))
        )

        // Lazily hydrated blocks (article widgets) hydrate on scroll.
        await page.evaluate(() =>
          window.scrollTo(0, document.body.scrollHeight)
        )
        await page.waitForLoadState('networkidle')

        expect(await emptyVisibleIcons(page)).toEqual([])
        expect(await iconPathChanges(page), 'icon paths changed').toEqual([])
        expect(watched.errors, 'page errors and hydration messages').toEqual([])
      })
    }
  }
})

test.describe('mdi icons rendered on the client', () => {
  test('the products mega menu renders its icons', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 })
    await page.goto(ARTICLE)
    await waitForHydration(page)
    await page
      .locator('#container-main-menu')
      .getByRole('menuitem', { name: 'Les produits' })
      .hover()
    await expect(page.locator('.products-menu')).toBeVisible()
    expect(
      await page.locator('.products-menu svg.v-icon__svg').count()
    ).toBeGreaterThan(0)
    await expect
      .poll(() => emptyVisibleIcons(page, '.products-menu'))
      .toEqual([])
  })

  test('a client navigation to a category renders its icons', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    const watched = await watchPage(page)
    await page.goto(ARTICLE)
    await waitForHydration(page)
    await page.evaluate(path => {
      const root = document.querySelector('#__nuxt') as Element & {
        __vue_app__: {
          $nuxt: { $router: { push: (to: string) => Promise<unknown> } }
        }
      }
      return root.__vue_app__.$nuxt.$router.push(path)
    }, CATEGORY)
    await expect(page).toHaveURL(new RegExp(`${CATEGORY}$`))
    await page.waitForLoadState('networkidle')
    expect(await page.locator('svg.v-icon__svg').count()).toBeGreaterThan(0)
    await expect.poll(() => emptyVisibleIcons(page)).toEqual([])
    expect(watched.errors, 'page errors and hydration messages').toEqual([])
  })
})
