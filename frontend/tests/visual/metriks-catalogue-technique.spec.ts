import { test, expect } from '@playwright/test'
import {
  checkSubPage,
  failed,
  mockMetriks,
  ok,
  openSubPage,
  response,
} from './metriks-subpage-helpers'

// /metriks/catalogue and /metriks/technique (GOU-4577): catalogue size, disk, Elasticsearch and PageSpeed Insights.
const FUNCTIONAL = response([
  ok('business.products.total', 'Produits en base', 148230),
  ok('business.products.rated', 'Produits notés', 61840),
  ok('business.datasources.feeds', 'Datasources / feeds', 214),
  ok('business.partners.count', "Partenaires d'affiliation", 96),
])

const SYSTEM = response([
  ok('system.disk.total', 'Total Disk Space', 500e9, {}, { unit: 'bytes' }),
  ok('system.disk.free', 'Free Disk Space', 182e9, {}, { unit: 'bytes' }),
  ok('system.disk.used', 'Used Disk Space', 318e9, {}, { unit: 'bytes' }),
  ok(
    'infrastructure.elastic.docs',
    'Elasticsearch product documents',
    2_310_442
  ),
])

const psiEvent = (key: string, metric: string, value: number, url: string) =>
  ok(
    `psi.${key}.${metric}`,
    metric,
    value,
    {
      measuredAt: '2026-12-21T03:15:00Z',
      fieldData: true,
    },
    { url }
  )

const PSI = response([
  ...(
    [
      ['home', 'https://nudger.fr/', 71, 2850, 0.02, 380, 2400, 190, 0.04],
      [
        'televiseurs',
        'https://nudger.fr/televiseurs',
        58,
        3900,
        0.11,
        640,
        3100,
        260,
        0.09,
      ],
      [
        'televiseurs_8806094934571-samsung-qe55q80c',
        'https://nudger.fr/televiseurs/8806094934571-samsung-qe55q80c',
        64,
        3300,
        0.05,
        510,
        2700,
        220,
        0.06,
      ],
    ] as const
  ).flatMap(([key, url, score, lcp, cls, tbt, flcp, finp, fcls]) => [
    psiEvent(key, 'performance', score, url),
    psiEvent(key, 'lcp', lcp, url),
    psiEvent(key, 'cls', cls, url),
    psiEvent(key, 'tbt', tbt, url),
    psiEvent(key, 'field_lcp', flcp, url),
    psiEvent(key, 'field_inp', finp, url),
    psiEvent(key, 'field_cls', fcls, url),
  ]),
  failed('psi.blog.performance', 'PSI /blog', 'PSI API HTTP 500'),
])

const ROUTES = { functional: FUNCTIONAL, system: SYSTEM, psi: PSI }

test.describe('metriks catalogue', () => {
  checkSubPage({
    path: '/metriks/catalogue',
    tab: 'Catalogue',
    ready: 'metriks-catalog-products',
    routes: ROUTES,
  })

  test('shows the number of rated products without a share (GOU-5046)', async ({
    page,
  }) => {
    await mockMetriks(page, ROUTES)
    await openSubPage(page, '/metriks/catalogue', 'metriks-catalog-rated')
    const rated = page.getByTestId('metriks-catalog-rated')
    await expect(rated.getByTestId('metriks-value')).toHaveText(/61\s840/)
    await expect(rated).toContainText('Score de la méthode en vigueur')
    await expect(rated).not.toContainText('%')
  })
})

test.describe('metriks technique', () => {
  checkSubPage({
    path: '/metriks/technique',
    tab: 'Technique',
    ready: 'metriks-psi-table',
    routes: ROUTES,
  })

  test('names the failing source and keeps the other one readable', async ({
    page,
  }) => {
    await mockMetriks(page, ROUTES, ['psi'])
    await openSubPage(page, '/metriks/technique', 'metriks-technical-disk')
    await expect(page.getByTestId('metriks-source-unavailable')).toContainText(
      'PageSpeed Insights'
    )
    await expect(
      page.getByTestId('metriks-technical-disk').getByTestId('metriks-value')
    ).toHaveText(/63,6\s%/)
  })

  test('names a failed URL without its address by its key, without a trailing separator (GOU-4828)', async ({
    page,
  }) => {
    await mockMetriks(page, {
      ...ROUTES,
      psi: response([...PSI.events, failed('psi.guides.performance', 'x', '')]),
    })
    await openSubPage(page, '/metriks/technique', 'metriks-psi-table')
    const row = (key: string) =>
      page
        .getByTestId('metriks-psi-table')
        .getByRole('row')
        .filter({
          has: page.getByRole('rowheader', { name: key, exact: true }),
        })
    await expect(row('blog').getByRole('cell')).toHaveText(
      'Indisponible · PSI API HTTP 500'
    )
    await expect(row('guides').getByRole('cell')).toHaveText('Indisponible')
  })
})
