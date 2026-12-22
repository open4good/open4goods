import { test, expect } from '@playwright/test'
import {
  checkSubPage,
  failed,
  mockMetriks,
  ok,
  openSubPage,
  response,
} from './metriks-subpage-helpers'

// /metriks/google-css (GOU-4577): verdict of Google, eligibility per vertical, synchronisation of the last 24 h.
const verdictParams = {
  state: 'ok',
  readAt: '2026-12-21T05:00:00Z',
  country: 'FR',
}

const CSS = response([
  ok(
    'css.verdict.products',
    'CSS : fiches détenues selon Google',
    2480,
    verdictParams
  ),
  ok('css.verdict.approved', 'CSS : fiches approuvées', 1720, verdictParams),
  ok('css.verdict.pending', 'CSS : fiches en attente', 410, verdictParams),
  ok('css.verdict.disapproved', 'CSS : fiches refusées', 340, verdictParams),
  ok('css.verdict.no_status', 'CSS : sans statut', 10, verdictParams),
  ok('css.verdict.approved_per_100', 'CSS : pour 100', 69.4, verdictParams),
  ok('css.verdict.with_issues', 'CSS : anomalies', 520, {
    ...verdictParams,
    rows: [
      {
        code: 'image_too_small',
        attribute: 'image_link',
        servability: 'disapproved',
        count: 210,
      },
      {
        code: 'missing_brand',
        attribute: 'brand',
        servability: 'demoted',
        count: 120,
      },
      {
        code: 'price_mismatch',
        attribute: 'lowPrice',
        servability: 'disapproved',
        count: 90,
      },
    ],
  }),
  ok('css.verdict.quota_usage_max', 'CSS : quota', 4.2, verdictParams),
  ok('css.eligibility.eligible', 'CSS : fiches éligibles', 2610, {
    state: 'ok',
    generatedAt: '2026-12-21T03:10:00Z',
    rows: [
      { vertical: 'tv', examined: 3120, eligible: 1480, exclusions: {} },
      {
        vertical: 'washing-machine',
        examined: 1890,
        eligible: 720,
        exclusions: {},
      },
      { vertical: 'oven', examined: 940, eligible: 410, exclusions: {} },
    ],
  }),
  ok('css.eligibility.examined', 'CSS : fiches examinées', 5950, {
    state: 'ok',
  }),
  ok(
    'css.eligibility.excluded.no_fresh_offer',
    'CSS : fiches exclues, aucune offre fraîche',
    2210
  ),
  ok(
    'css.eligibility.excluded.not_enough_merchant_domains',
    'CSS : fiches exclues, pas assez de domaines marchands',
    1630
  ),
  ok(
    'css.eligibility.excluded.no_image',
    'CSS : fiches exclues, sans image',
    85
  ),
  ok('css.sync.held', 'CSS : fiches détenues par Google', 2480, {
    state: 'ok',
    rows: [
      { vertical: 'tv', held: 1420 },
      { vertical: 'washing-machine', held: 690 },
      { vertical: 'oven', held: 370 },
    ],
  }),
  ok('css.sync.expiring_24h', 'CSS : fiches qui expirent sous 24 h', 35, {
    state: 'ok',
  }),
  ok('css.sync.runs_24h', 'CSS : passages de synchro (24 h)', 4, {
    state: 'ok',
    lastRunAt: '2026-12-21T06:00:00Z',
  }),
  ok(
    'css.sync.inserted_24h',
    'CSS : envois de fiches nouvelles ou modifiées (24 h)',
    120
  ),
  ok('css.sync.renewed_24h', 'CSS : renouvellements (24 h)', 640),
  ok('css.sync.deleted_24h', 'CSS : suppressions (24 h)', 12),
  ok('css.sync.rejected_24h', 'CSS : refus (24 h)', 0),
  ok(
    'css.sync.aborted_24h',
    'CSS : passages interrompus ou en échec (24 h)',
    1
  ),
  ok('css.sync.capped_24h', 'CSS : passages plafonnés (24 h)', 0),
])

test.describe('metriks google css', () => {
  checkSubPage({
    path: '/metriks/google-css',
    tab: 'Google CSS',
    ready: 'metriks-css-verdict',
    routes: { css: CSS },
  })

  test('google css shows the verdict, or « pas encore lu » before GOU-4496', async ({
    page,
  }) => {
    await mockMetriks(page, { css: CSS })
    await openSubPage(page, '/metriks/google-css', 'metriks-css-verdict')
    await expect(
      page.getByTestId('metriks-css-approved').getByTestId('metriks-value')
    ).toHaveText(/1\s720/)
    await expect(page.getByTestId('metriks-css-verdict')).toContainText('Lu le')

    await page.unroute('**/api/metriks/css')
    await page.route('**/api/metriks/css', route =>
      route.fulfill({
        json: response(
          CSS.events.filter(event => !event.id.startsWith('css.verdict.'))
        ),
      })
    )
    await page.reload()
    await expect(page.getByTestId('metriks-css-not-read')).toBeVisible({
      timeout: 60_000,
    })
  })

  test('names the cause of a failed read next to « Indisponible » (GOU-4828)', async ({
    page,
  }) => {
    const failedWith = (failure: string) =>
      response(
        CSS.events.map(event =>
          event.id.startsWith('css.verdict.')
            ? failed(
                event.id,
                event.name,
                'Dernière lecture du verdict Google CSS en échec (cause dans params.failure)',
                { ...verdictParams, state: 'failed', failure }
              )
            : event
        )
      )
    await mockMetriks(page, { css: failedWith('PERMISSION_DENIED') })
    await openSubPage(page, '/metriks/google-css', 'metriks-css-verdict')
    const card = page.getByTestId('metriks-css-approved')
    await expect(card).toContainText('Indisponible')
    await expect(card).toContainText(
      'Dernière lecture en échec, accès refusé par Google (PERMISSION_DENIED)'
    )
    // No line about a read above it, even with a date (GOU-4836).
    await expect(page.getByTestId('metriks-css-verdict')).not.toContainText(
      'Lu le'
    )

    // The class of any exception can come too: never a missing key.
    await page.unroute('**/api/metriks/css')
    await page.route('**/api/metriks/css', route =>
      route.fulfill({ json: failedWith('UncheckedIOException') })
    )
    await openSubPage(page, '/metriks/google-css', 'metriks-css-verdict')
    await expect(card).toContainText('erreur inattendue (UncheckedIOException)')
    await expect(card).not.toContainText('metriks.')
  })

  test('marks a sync counter in alert with a word, not only a colour (GOU-4828)', async ({
    page,
  }) => {
    await mockMetriks(page, { css: CSS })
    await openSubPage(page, '/metriks/google-css', 'metriks-css-verdict')
    const lines = page.getByTestId('metriks-css-sync').getByRole('listitem')
    await expect(
      lines.filter({ hasText: 'Passages interrompus' })
    ).toContainText(/Alerte · 1$/)
    await expect(lines.filter({ hasText: 'Alerte' })).toHaveCount(1)
  })

  test('names front-api instead of showing 0', async ({ page }) => {
    await mockMetriks(page, { css: CSS }, ['css'])
    await page.goto('/metriks/google-css')
    await expect(page.getByTestId('metriks-source-unavailable')).toContainText(
      'front-api (Google CSS)',
      { timeout: 60_000 }
    )
  })

  test('writes a dash, not « Indisponible », when Google holds no product (approved_per_100 is null)', async ({
    page,
  }) => {
    await mockMetriks(page, {
      css: response(
        CSS.events.map(event =>
          event.id === 'css.verdict.approved_per_100'
            ? { ...event, value: null }
            : event
        )
      ),
    })
    await openSubPage(page, '/metriks/google-css', 'metriks-css-verdict')
    const card = page.getByTestId('metriks-css-approvedPer100')
    await expect(card.getByTestId('metriks-value')).toHaveText('—')
    await expect(card.getByTestId('metriks-unavailable')).toHaveCount(0)
  })
})
