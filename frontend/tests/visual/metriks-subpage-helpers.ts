import { test, expect, type Page } from '@playwright/test'

/**
 * Common checks of the /metriks sub-pages (GOU-4577): one route each with its tab active, no period selector, no
 * horizontal scroll at 390 px, the `/api/metriks/**` routes mocked. `METRIKS_SHOTS=<dir>` also writes the 1440 and
 * 390 px captures, light and dark, of the PR.
 */

/** Unsigned JWT: only the client decodes it; the `/api/metriks/**` routes are mocked. */
export const adminToken = () => {
  const b64 = (o: object) =>
    Buffer.from(JSON.stringify(o)).toString('base64url')
  return `${b64({ alg: 'none' })}.${b64({ sub: 'admin', roles: ['ROLE_SITEEDITOR'] })}.sig`
}

/** Metriks schema 2.0 response of api or front-api. */
export const response = (events: Array<{ id: string }>) => ({
  schemaVersion: '2.0',
  period: { dateFrom: '2026-12-21', dateTo: '2026-12-21' },
  events,
})

export const ok = (
  id: string,
  name: string,
  value: number | null,
  params: Record<string, unknown> = {},
  extra: Record<string, unknown> = {}
) => ({ id, name, value, unit: 'count', status: 'ok', params, ...extra })

export const failed = (
  id: string,
  name: string,
  errorMessage: string,
  params: Record<string, unknown> = {}
) => ({
  id,
  name,
  value: null,
  unit: 'count',
  status: 'error',
  errorMessage,
  params,
})

/** Mocks `/api/metriks/<source>` with `routes[source]`; a `failing` source answers 503 (key missing). */
export const mockMetriks = async (
  page: Page,
  routes: Record<string, unknown>,
  failing: string[] = []
) => {
  for (const [source, body] of Object.entries(routes)) {
    await page.route(`**/api/metriks/${source}`, route =>
      failing.includes(source)
        ? route.fulfill({ status: 503, json: { statusCode: 503 } })
        : route.fulfill({ json: body })
    )
  }
}

/** Opens a sub-page and waits for `ready`: the page is hydrated once its figures are shown. */
export const openSubPage = async (page: Page, path: string, ready: string) => {
  await page.goto(path)
  await expect(page.getByTestId(ready)).toBeVisible({ timeout: 60_000 })
}

export interface SubPage {
  path: string
  /** Label of its tab. */
  tab: string
  /** Test id shown once the figures are read. */
  ready: string
  routes: Record<string, unknown>
}

/** Admin cookie, tab, period selector, 390 px and captures of one sub-page; call inside `test.describe`. */
export const checkSubPage = (subPage: SubPage) => {
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([
      { name: 'access_token', value: adminToken(), url: baseURL! },
    ])
  })

  test(`${subPage.path} has its tab active and fits 390 px`, async ({
    page,
  }) => {
    await mockMetriks(page, subPage.routes)
    await page.setViewportSize({ width: 390, height: 844 })
    await openSubPage(page, subPage.path, subPage.ready)

    await expect(page.getByRole('tab', { name: subPage.tab })).toHaveClass(
      /v-tab--selected/
    )
    // No period selector: these figures have their own window.
    await expect(page.getByTestId('metriks-period')).toHaveCount(0)
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - window.innerWidth
    )
    expect(overflow).toBeLessThanOrEqual(0)
  })

  const shots = process.env.METRIKS_SHOTS
  test(`${subPage.path} captures of the PR`, async ({
    page,
    context,
    baseURL,
  }) => {
    test.skip(!shots, 'METRIKS_SHOTS not set')
    test.setTimeout(300_000)
    await mockMetriks(page, subPage.routes)
    for (const theme of ['light', 'dark']) {
      await context.addCookies([
        { name: 'open4goods-preferred-theme', value: theme, url: baseURL! },
      ])
      for (const width of [1440, 390]) {
        await page.setViewportSize({ width, height: 900 })
        await openSubPage(page, subPage.path, subPage.ready)
        await page.waitForTimeout(1500)
        await page.screenshot({
          path: `${shots}/${subPage.path.split('/').pop()}-${width}-${theme}.png`,
          fullPage: true,
        })
      }
    }
  })
}
