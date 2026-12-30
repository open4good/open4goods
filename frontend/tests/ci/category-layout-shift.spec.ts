import { expect, test, type Page } from '@playwright/test'

/**
 * The server renders one HTML for every device, so one entry per URL in the edge cache (GOU-5597), and the category
 * page does not move at hydration (GOU-3204): the viewport picks the layout, through CSS first.
 */
const DESKTOP_UA =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36'
const MOBILE_UA =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1'

const PATH = '/televiseurs'
const WATCHED = ['category-page__results', 'category-results-toolbar__sort']

/** What the edge can send for a page: its device class, the User-Agent of the visitor, or the latter alone. */
const DEVICES: Record<string, string>[] = [
  { 'user-agent': DESKTOP_UA, 'cf-device-type': 'desktop' },
  { 'user-agent': MOBILE_UA, 'cf-device-type': 'mobile' },
  { 'user-agent': MOBILE_UA, 'cf-device-type': 'tablet' },
  { 'user-agent': MOBILE_UA, 'cf-device-type': 'desktop' },
  { 'user-agent': DESKTOP_UA, 'cf-device-type': 'mobile' },
  { 'user-agent': DESKTOP_UA },
  { 'user-agent': MOBILE_UA },
]

for (const path of [
  PATH,
  '/congelateurs',
  '/frigos',
  '/televiseurs/televiseur-55-pouces',
]) {
  test(`${path} has the same server HTML on every device`, async ({
    request,
  }) => {
    // The first render of a worker lists the icons of the payload in another order, its lazy components being still to
    // load: read again. A page that depends on the device never passes.
    await expect(async () => {
      const pages: string[] = []
      for (const headers of DEVICES) {
        const response = await request.get(path, { headers })
        expect(response.status()).toBe(200)
        pages.push(await response.text())
      }
      const [reference, ...others] = pages
      // Payload included. Booleans: a failure would otherwise print 400 KB twice.
      expect(others.map(html => html === reference)).toEqual(
        others.map(() => true)
      )
      expect(reference).toContain('data-testid="refine-column"')
    }).toPass({ timeout: 20_000 })
  })
}

type Shift = { value: number; sources: string[] }

const recordShifts = async (page: Page) => {
  await page.addInitScript(() => {
    const shifts: { value: number; sources: string[] }[] = []
    ;(window as unknown as { __shifts: typeof shifts }).__shifts = shifts
    new PerformanceObserver(list => {
      for (const entry of list.getEntries() as unknown as {
        value: number
        hadRecentInput: boolean
        sources: { node?: Node | null }[]
      }[]) {
        if (!entry.hadRecentInput) {
          shifts.push({
            value: entry.value,
            sources: entry.sources.map(source =>
              source.node instanceof Element
                ? [...source.node.classList].join(' ')
                : String(source.node?.nodeName)
            ),
          })
        }
      }
    }).observe({ type: 'layout-shift', buffered: true })
  })
}

const readShifts = (page: Page) =>
  page.evaluate(
    () => (window as unknown as { __shifts: Shift[] }).__shifts
  ) as Promise<Shift[]>

for (const [label, userAgent] of [
  ['desktop User-Agent', DESKTOP_UA],
  ['mobile User-Agent', MOBILE_UA],
] as const) {
  test.describe(`390 px screen, ${label}`, () => {
    test.use({ viewport: { width: 390, height: 844 }, userAgent })

    test(`${PATH} keeps its layout through hydration`, async ({ page }) => {
      const hydrationWarnings: string[] = []
      page.on('console', message => {
        if (/hydrat/i.test(message.text())) {
          hydrationWarnings.push(message.text())
        }
      })
      await recordShifts(page)

      const response = await page.goto(PATH)
      expect(response?.status()).toBe(200)
      // The drawer is rendered by the browser only: once it is in the DOM, the page is hydrated.
      await expect(
        page.locator('.category-page__filters-drawer')
      ).toBeAttached()
      await page.waitForLoadState('networkidle')

      // The mobile controls show, the desktop ones do not, whatever the server guessed.
      await expect(
        page.getByTestId('results-toolbar-filter-button')
      ).toBeVisible()
      await expect(page.getByTestId('results-toolbar-view-toggle')).toBeHidden()
      // The filters column of the server HTML is gone: one copy of the filters, in the drawer.
      await expect(page.locator('.category-page__filters-surface')).toHaveCount(
        0
      )

      const shifts = await readShifts(page)
      const total = shifts.reduce((sum, shift) => sum + shift.value, 0)
      const watched = shifts.filter(shift =>
        shift.sources.some(source =>
          source.split(' ').some(name => WATCHED.includes(name))
        )
      )

      expect(watched, JSON.stringify(shifts)).toEqual([])
      expect(total, JSON.stringify(shifts)).toBeLessThan(0.1)
      expect(hydrationWarnings).toEqual([])
    })
  })
}

test.describe('1366 px screen, desktop User-Agent', () => {
  test.use({ viewport: { width: 1366, height: 900 }, userAgent: DESKTOP_UA })

  test(`${PATH} keeps the filters column and the view toggle`, async ({
    page,
  }) => {
    const response = await page.goto(PATH)
    expect(response?.status()).toBe(200)
    await page.waitForLoadState('networkidle')

    const sidebar = page.locator('.category-page__filters-surface')
    const results = page.locator('.category-page__results')
    await expect(sidebar).toBeVisible()
    await expect(page.getByTestId('results-toolbar-view-toggle')).toBeVisible()
    await expect(page.getByTestId('results-toolbar-filter-button')).toBeHidden()

    const sidebarBox = await sidebar.boundingBox()
    const resultsBox = await results.boundingBox()
    expect(sidebarBox?.width).toBeGreaterThan(200)
    expect(resultsBox!.x).toBeGreaterThan(sidebarBox!.x + sidebarBox!.width)
  })
})

// The sort select kept no floor on desktop: the grid gave the free room to the search and the
// select shrank to 47 px, label and value hidden (GOU-4706).
for (const [width, height, userAgent, minWidth] of [
  [1024, 768, DESKTOP_UA, 200],
  [1400, 1000, DESKTOP_UA, 200],
  [1920, 1100, DESKTOP_UA, 200],
  [390, 844, MOBILE_UA, 130],
  [360, 800, MOBILE_UA, 112],
] as const) {
  test.describe(`${width} px screen, sort select`, () => {
    test.use({ viewport: { width, height }, userAgent })

    test(`${PATH} shows the sort label and value`, async ({ page }) => {
      const response = await page.goto(PATH)
      expect(response?.status()).toBe(200)
      await page.waitForLoadState('networkidle')

      const select = page.getByTestId('results-toolbar-sort-select')
      await expect(select).toBeVisible()
      const box = await select.boundingBox()
      expect(box?.width).toBeGreaterThanOrEqual(minWidth)

      const toolbar = await page
        .locator('.category-results-toolbar')
        .boundingBox()
      expect(box!.x + box!.width).toBeLessThanOrEqual(
        toolbar!.x + toolbar!.width
      )
    })
  })
}
