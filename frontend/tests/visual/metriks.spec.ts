import { test, expect, type Page } from '@playwright/test'

test('metriks page loads without 500 error', async ({ page }) => {
  await page.goto('/metriks')

  await expect(page.getByText('500', { exact: true })).not.toBeVisible()
  await expect(page.getByText('Server Error')).not.toBeVisible()
  await expect(page.getByText('ReferenceError')).not.toBeVisible()
})

/** Unsigned JWT: only the client decodes it; `/api/metriks/live` is mocked below. */
const adminToken = () => {
  const b64 = (o: object) =>
    Buffer.from(JSON.stringify(o)).toString('base64url')
  return `${b64({ alg: 'none' })}.${b64({ sub: 'admin', roles: ['ROLE_SITEEDITOR'] })}.sig`
}

const LAST_DAY = '2026-12-20'
const DAY_MS = 86_400_000
const shiftDay = (day: string, offset: number) =>
  new Date(Date.parse(`${day}T00:00:00Z`) + offset * DAY_MS)
    .toISOString()
    .slice(0, 10)

/**
 * Response of api `/api/metriks/live` (GOU-4573) over 56 days: 1 € pending and 0.5 € validated a day, one sale
 * every 4 days, 20 clicks and 150 visitors a day; `failing` networks are in error (their figures null).
 */
const liveResponse = (failing: string[] = []) => {
  const revenueKnown = failing.length === 0
  const days = Array.from({ length: 56 }, (_, i) => {
    const age = 55 - i
    return {
      date: shiftDay(LAST_DAY, -age),
      visitors: 150 + (i % 7) * 10,
      visits: 180,
      pageviews: 420,
      clicks: 20,
      commissionPending: revenueKnown ? 1 : null,
      commissionValidated: revenueKnown ? 0.5 : null,
      sales: revenueKnown ? (age % 4 === 0 ? 1 : 0) : null,
      raw: { visitors: 190, visits: 210, pageviews: 460 },
    }
  })
  const window = (start: string, end: string, visitors: number) => ({
    start,
    end,
    visitors,
    visits: visitors + 20,
    pageviews: visitors * 3,
    topSources: null,
    topPages: null,
    raw: {
      visitors: visitors + 900,
      visits: visitors + 958,
      pageviews: visitors * 4,
    },
  })
  return {
    generatedAt: new Date(Date.now() - 30.5 * 60_000).toISOString(),
    zone: 'Europe/Paris',
    firstDay: shiftDay(LAST_DAY, -55),
    lastDay: LAST_DAY,
    sources: [
      { id: 'plausible', kind: 'traffic', status: 'ok', message: null },
      { id: 'clicks', kind: 'clicks', status: 'ok', message: null },
      ...['awin', 'effiliation', 'kwanko'].map(id =>
        failing.includes(id)
          ? {
              id,
              kind: 'revenue',
              status: 'error',
              message: 'Credential manquant',
            }
          : { id, kind: 'revenue', status: 'ok', message: null }
      ),
      {
        id: 'timeone',
        kind: 'revenue',
        status: 'disabled',
        message: 'Réseau non activé',
      },
      { id: 'amazon', kind: 'clicks_only', status: 'ok', message: null },
    ],
    days,
    networks: [],
    windows: {
      '1d': window(LAST_DAY, LAST_DAY, 160),
      prev1d: window('2026-12-19', '2026-12-19', 150),
      '7d': window('2026-12-14', LAST_DAY, 1078),
      prev7d: window('2026-12-07', '2026-12-13', 678),
      '28d': window('2026-11-23', LAST_DAY, 5900),
      prev28d: window('2026-10-26', '2026-11-22', 3000),
    },
    merchantDays: [],
    sales: [],
    originClicks: [],
  }
}

const mockLive = async (page: Page, failing: string[] = []) => {
  await page.route('**/api/metriks/live', route =>
    route.fulfill({ json: liveResponse(failing) })
  )
}

/** Opens a /metriks page and waits for the live figures: the page is hydrated once they are shown. */
const openOverview = async (page: Page, path = '/metriks') => {
  await page.goto(path)
  await expect(page.getByTestId('metriks-card-clicks')).toBeVisible({
    timeout: 30_000,
  })
}

test.describe('metriks overview — live figures', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([
      { name: 'access_token', value: adminToken(), url: baseURL! },
    ])
  })

  test('shows the four cards over 7 days by default, with the dates of the comparison', async ({
    page,
  }) => {
    await mockLive(page)
    await openOverview(page)

    const commissions = page.getByTestId('metriks-card-commissions')
    // 7 days × 1.50 €; the change is in euros, not in %.
    await expect(commissions.getByTestId('metriks-value')).toHaveText(
      /10,50\s€/
    )
    await expect(commissions.getByTestId('metriks-delta')).toHaveText(
      /0,00\s€|=/
    )
    await expect(
      page.getByTestId('metriks-card-visitors').getByTestId('metriks-value')
    ).toHaveText(/1\s078/)
    await expect(
      page.getByTestId('metriks-card-visitors').getByTestId('metriks-delta')
    ).toHaveText(/\+59\s%/)
    await expect(page.getByTestId('metriks-range')).toContainText(
      'du 14 décembre au 20 décembre'
    )
    await expect(page.getByTestId('metriks-range')).toContainText(
      'du 7 décembre au 13 décembre'
    )
    await expect(page.getByTestId('metriks-updated')).toContainText(
      'il y a 30 min'
    )
    await expect(page.getByTestId('metriks-provisional')).toHaveCount(0)
  })

  test('marks commissions and sales provisional on « Hier » and keeps the period in the tabs', async ({
    page,
  }) => {
    await mockLive(page)
    await openOverview(page)
    await page.getByTestId('metriks-period').getByText('Hier').click()

    await expect(page).toHaveURL(/periode=1j/)
    await expect(page.getByTestId('metriks-provisional')).toHaveCount(2)
    await expect(page.getByTestId('metriks-range')).toContainText(
      'comparé au 19 décembre'
    )
    await expect(page.getByRole('tab', { name: 'Revenus' })).toHaveAttribute(
      'href',
      /\/metriks\/revenus\?periode=1j/
    )
  })

  for (const path of ['/metriks', '/metriks/trafic']) {
    test(`${path} says how many visits are left out`, async ({ page }) => {
      await mockLive(page)
      await page.goto(`${path}?periode=28j`)

      await expect(page.getByTestId('metriks-excluded')).toHaveText(
        'Hors robots et hors autres hôtes : 938 visites écartées',
        { timeout: 30_000 }
      )
    })
  }

  test('names the failing network instead of showing 0', async ({ page }) => {
    await mockLive(page, ['awin'])
    await openOverview(page, '/metriks?periode=28j')

    const commissions = page.getByTestId('metriks-card-commissions')
    await expect(commissions.getByTestId('metriks-unavailable')).toBeVisible()
    await expect(commissions).toContainText('Awin')
    await expect(commissions).not.toContainText(/0,00\s€/)
    await expect(page.getByTestId('metriks-card-sales')).toContainText('Awin')
    // Clicks are still read.
    await expect(
      page.getByTestId('metriks-card-clicks').getByTestId('metriks-value')
    ).toHaveText('560')
  })

  for (const path of ['/metriks/revenus', '/metriks/trafic']) {
    test(`${path} keeps the common load error when /live fails`, async ({
      page,
    }) => {
      await page.route('**/api/metriks/live', route =>
        route.fulfill({ status: 502, json: { statusCode: 502 } })
      )
      await page.goto(path)

      await expect(page.getByTestId('metriks-load-error')).toBeVisible({
        timeout: 30_000,
      })
      await expect(page.getByTestId('metriks-period')).toBeVisible()
    })
  }

  test('never downloads the weekly event files', async ({ page }) => {
    const requested: string[] = []
    page.on('request', request => requested.push(request.url()))
    await mockLive(page)
    await openOverview(page)

    expect(requested.filter(url => url.includes('/api/metriks/'))).toEqual(
      requested.filter(url => url.endsWith('/api/metriks/live'))
    )
    expect(requested.some(url => url.includes('events.ndjson'))).toBe(false)
  })
})
