import { test, expect } from '@playwright/test'
import {
  checkSubPage,
  mockMetriks,
  failed,
  ok,
  openSubPage,
  response,
} from './metriks-subpage-helpers'

// /metriks/search-console (GOU-4577): 28 days of Search Console with the delay of Google, tops and templates.
const GSC_WINDOW = {
  windowStartDate: '2026-11-21',
  windowEndDate: '2026-12-18',
  previousWindowStartDate: '2026-10-24',
  previousWindowEndDate: '2026-11-20',
}

const DAY_MS = 86_400_000
const day = (offset: number) =>
  new Date(Date.parse('2026-12-18T00:00:00Z') + offset * DAY_MS)
    .toISOString()
    .slice(0, 10)

const topRows = (keys: string[], losing = false) =>
  keys.map((key, i) => ({
    rank: i + 1,
    key,
    clicks: losing ? 2 + i : 120 - i * 9,
    impressions: 3000 - i * 170,
    ctr: 3.1,
    position: 4.2 + i,
    previousClicks: losing ? 30 - i : 100 - i * 7,
    previousImpressions: 2800,
    previousPosition: 5.1 + i,
    ...(losing ? { clicksDelta: 2 + i - (30 - i) } : {}),
  }))

const PAGES = [
  'https://nudger.fr/televiseurs/8806094934571-samsung-qe55q80c-tv-qled-55-pouces-4k-uhd-2023',
  'https://nudger.fr/blog/quelle-taille-de-tv-choisir-selon-la-distance',
  'https://nudger.fr/televiseurs',
  'https://nudger.fr/lave-linge/guides/choisir-un-lave-linge-durable',
  'https://nudger.fr/',
]
const QUERIES = [
  'quelle taille de tv pour 3 mètres de recul',
  'nudger',
  'tv 55 pouces la moins énergivore',
  'indice de réparabilité lave-linge',
  'meilleur four encastrable 2026',
]

const SEO = response([
  ok('seo.gsc.pages_with_impressions', 'Pages', 4120, {
    ...GSC_WINDOW,
    previousValue: 3890,
  }),
  ok('seo.gsc.clicks', 'Clics', 1834, { ...GSC_WINDOW, previousValue: 1602 }),
  ok('seo.gsc.impressions', 'Impressions', 98200, {
    ...GSC_WINDOW,
    previousValue: 104300,
  }),
  ok('seo.gsc.ctr', 'CTR', 1.87, { ...GSC_WINDOW, previousValue: 1.54 }),
  ok('seo.gsc.position', 'Position', 17.4, {
    ...GSC_WINDOW,
    previousValue: 18.9,
  }),
  ok('seo.gsc.top_queries', 'Top', 5, {
    ...GSC_WINDOW,
    rows: topRows(QUERIES),
  }),
  ok('seo.gsc.top_pages', 'Top', 5, { ...GSC_WINDOW, rows: topRows(PAGES) }),
  ok('seo.gsc.top_losing_queries', 'Recul', 3, {
    ...GSC_WINDOW,
    rows: topRows(QUERIES.slice(2), true),
  }),
  ok('seo.gsc.top_losing_pages', 'Recul', 3, {
    ...GSC_WINDOW,
    rows: topRows(PAGES.slice(1, 4), true),
  }),
  ok('seo.gsc.daily', 'Série', 56, {
    ...GSC_WINDOW,
    rows: Array.from({ length: 56 }, (_, i) => ({
      date: day(i - 55),
      clicks: 50 + (i % 7) * 6,
      impressions: 3200 + (i % 5) * 150,
      ctr: 1.8,
      position: 17,
      window: i < 28 ? 'previous' : 'current',
    })),
  }),
])

const templateEvents = (
  id: string,
  impressions: number,
  baseline: number,
  alert: boolean
) => [
  ok(`seo.gsc.template.${id}.impressions_7d`, id, impressions, {
    template: id,
    alert,
    lossRatio: 1 - impressions / baseline,
    previousValue: baseline,
  }),
  ok(`seo.gsc.template.${id}.clicks_7d`, id, Math.round(impressions / 50), {
    template: id,
    previousValue: Math.round(baseline / 50),
  }),
]

const SEO_TEMPLATES = response([
  ok('seo.gsc.templates.daily', 'Série', 0, { rows: [] }),
  ...templateEvents('fiche', 14200, 13800, false),
  ...templateEvents('categorie', 3900, 4100, false),
  ...templateEvents('blog', 2100, 5600, true),
  ...templateEvents('guide', 800, 760, false),
  ...templateEvents('autre', 1200, 1150, false),
  ok('seo.gsc.template.alerts', 'Alertes', 1, {
    windowStartDate: '2026-11-14',
    windowEndDate: '2026-12-18',
  }),
])

const ROUTES = { seo: SEO, 'seo-templates': SEO_TEMPLATES }

test.describe('metriks search console', () => {
  checkSubPage({
    path: '/metriks/search-console',
    tab: 'Search Console',
    ready: 'metriks-gsc-clicks',
    routes: ROUTES,
  })

  test('search console writes its window and the delay of Google', async ({
    page,
  }) => {
    await mockMetriks(page, ROUTES)
    await openSubPage(page, '/metriks/search-console', 'metriks-gsc-clicks')

    await expect(page.getByTestId('metriks-gsc-window')).toContainText(
      'du 21 novembre au 18 décembre'
    )
    await expect(page.getByTestId('metriks-gsc-window')).toContainText(
      '3 jours de retard'
    )
    await expect(
      page.getByTestId('metriks-gsc-clicks').getByTestId('metriks-delta')
    ).toHaveText(/\+14\s%/)
    // A lower position is good news.
    await expect(
      page.getByTestId('metriks-gsc-position').getByTestId('metriks-delta')
    ).toHaveClass(/--up/)
    // Paths, not full URLs.
    await expect(page.getByTestId('metriks-gsc-top-pages')).toContainText(
      '/blog/quelle-taille-de-tv-choisir-selon-la-distance'
    )
    await expect(page.getByTestId('metriks-gsc-top-pages')).not.toContainText(
      'https://nudger.fr/blog'
    )
  })

  test('writes small changes in the singular, a change that reads 0 as neutral, and no empty table (GOU-4828)', async ({
    page,
  }) => {
    const seoWith = (position: number) =>
      response(
        SEO.events.map(event =>
          event.id === 'seo.gsc.position'
            ? { ...event, value: position }
            : event
        )
      )
    // 18.9 before: -0.4 place, then -0.04.
    await mockMetriks(page, {
      seo: seoWith(18.5),
      'seo-templates': response([
        ok('seo.gsc.templates.daily', 'Série', 0, { rows: [] }),
      ]),
    })
    await openSubPage(page, '/metriks/search-console', 'metriks-gsc-clicks')
    const delta = page
      .getByTestId('metriks-gsc-position')
      .getByTestId('metriks-delta')
    await expect(delta).toHaveText(/▲\s*[-−]0,4 place$/)
    await expect(page.getByTestId('metriks-gsc-templates-empty')).toHaveText(
      'Aucune donnée sur la période.'
    )
    await expect(
      page.getByTestId('metriks-gsc-templates').locator('table')
    ).toHaveCount(0)
    // The tops are at the level of the charts before them: no h3 under the h2 of the last chart.
    await expect(
      page.getByTestId('metriks-gsc-top-queries').getByRole('heading', {
        level: 2,
        name: 'Requêtes en tête',
      })
    ).toBeVisible()
    await expect(page.locator('.metriks-shell h3')).toHaveCount(0)

    await page.unroute('**/api/metriks/seo')
    await page.route('**/api/metriks/seo', route =>
      route.fulfill({ json: seoWith(18.86) })
    )
    await openSubPage(page, '/metriks/search-console', 'metriks-gsc-clicks')
    await expect(delta).toHaveText(/=\s*0 place$/)
    await expect(delta).toHaveClass(/--neutral/)
  })

  test('names Search Console instead of showing 0', async ({ page }) => {
    await mockMetriks(page, ROUTES, ['seo'])
    await page.goto('/metriks/search-console')
    await expect(
      page.getByTestId('metriks-source-unavailable').first()
    ).toContainText('Search Console', { timeout: 60_000 })
  })

  test('answers 200 with every event in error (credentials missing): charts read « Indisponible », not an empty grid', async ({
    page,
  }) => {
    const ids = SEO.events.map(event => event.id)
    await mockMetriks(page, {
      ...ROUTES,
      seo: response(
        ids.map(id => failed(id, id, 'clé Search Console absente'))
      ),
    })
    await page.goto('/metriks/search-console')
    await expect(
      page.getByTestId('metriks-chart-unavailable').first()
    ).toContainText('Indisponible', { timeout: 60_000 })
    await expect(page.getByTestId('metriks-chart-unavailable')).toHaveCount(2)
  })
})
