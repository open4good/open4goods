#!/usr/bin/env node
// Records the front-api answers that tests/ci/stub-front-api.mjs serves in CI (GOU-3078).
// Run from frontend/ when a guide page calls a new route or when the contract changes:
//   node tests/ci/record-front-api-fixtures.mjs
// File names as arguments record only those fixtures (`... product-tv.json`).
// By default it reads the public site's server routes (https://nudger.fr/api/categories...), which
// relay front-api through the generated client: same JSON as front-api, without its token. To read
// front-api itself, set FRONT_API_URL and FRONT_API_TOKEN (sent as X-Shared-Token, never written).
// tests/ci/front-api-fixtures.spec.ts checks each fixture against the generated OpenAPI types.
import { writeFileSync } from 'node:fs'
import { join } from 'node:path'
// The search page's own payload transforms (Node strips the types of this file).
import {
  aggregationsOnlySearchResponse,
  slimGlobalSearchResponse,
} from '../../app/utils/_search-result-payload.ts'

const FIXTURES_DIR = join(import.meta.dirname, 'fixtures')
const SITE_URL = process.env.SITE_URL ?? 'https://nudger.fr'
const FRONT_API_URL = process.env.FRONT_API_URL
const FRONT_API_TOKEN = process.env.FRONT_API_TOKEN

/** front-api route (what the stub answers) and the site route that relays it. */
const ROUTES = [
  {
    file: 'category-list.json',
    route: '/category',
    siteRoute: '/api/categories',
  },
  {
    file: 'category-refrigerator.json',
    route: '/category/refrigerator',
    siteRoute: '/api/categories/refrigerator',
  },
  {
    file: 'category-tv.json',
    route: '/category/tv',
    siteRoute: '/api/categories/tv',
  },
  {
    // Measured figures of `/televiseurs/ecoscore` (tests/ci/hydration-api-failure.spec.ts, GOU-5437).
    file: 'category-tv-impact-score-stats.json',
    route: '/category/tv/impact-score-stats',
    siteRoute: '/api/categories/tv/impact-score-stats',
  },
  {
    // Neither subcategory nor budget: the short « Affiner votre choix » column (GOU-5128).
    file: 'category-freezer.json',
    route: '/category/freezer',
    siteRoute: '/api/categories/freezer',
  },
  {
    // Filters of `/televiseurs`, folded in its column (tests/ci/category-refine-column.spec.ts, GOU-5128).
    file: 'filter-fields-tv.json',
    route: '/products/fields/filters/tv',
    siteRoute: '/api/products/fields/filters/tv',
  },
  {
    // Sortable fields of `/televiseurs`, hence its default sort (tests/ci/category-history.spec.ts, GOU-5082).
    file: 'sortable-fields-tv.json',
    route: '/products/fields/sortable/tv',
    siteRoute: '/api/products/fields/sortable/tv',
  },
  {
    file: 'category-navigation.json',
    route: '/category/navigation',
    siteRoute: '/api/categories/navigation',
  },
  {
    // Product page of tests/ci/product-ssr-payload.spec.ts (GOU-3610).
    file: 'product-tv.json',
    route: '/products/8718863041000',
    siteRoute: '/api/products/8718863041000',
  },
  {
    // Product pages of tests/ci/product-page-aa-v1.spec.ts (GOU-4090): price verdict and occasion offers
    // on the dishwasher, no new offer and a not-rated score on the TV.
    file: 'product-dishwasher-occasion.json',
    route: '/products/7333394145372',
    siteRoute: '/api/products/7333394145372',
  },
  {
    file: 'category-dishwasher.json',
    route: '/category/dishwasher',
    siteRoute: '/api/categories/dishwasher',
  },
  {
    file: 'product-tv-no-offer.json',
    route: '/products/8718863046678',
    siteRoute: '/api/products/8718863046678',
  },
  {
    // Neither Nudger text nor merchant description (tests/ci/product-ssr-payload.spec.ts, GOU-5105).
    file: 'product-dishwasher-no-text.json',
    route: '/products/7333394156125',
    siteRoute: '/api/products/7333394156125',
  },
  {
    // Swatches and price grid of a phone (tests/ci/product-variants.spec.ts, GOU-5764); the stub adds the variants.
    file: 'product-smartphone.json',
    route: '/products/8806095851143',
    siteRoute: '/api/products/8806095851143',
  },
  {
    file: 'category-smartphones.json',
    route: '/category/smartphones',
    siteRoute: '/api/categories/smartphones',
  },
  {
    // Counts of the search banner meta line (tests/ci/page-matrix.spec.ts, GOU-3887).
    file: 'stats-categories.json',
    route: '/stats/categories',
    siteRoute: '/api/stats/categories',
  },
  {
    // First product rows of /televiseurs in list view (tests/ci/category-list-row.spec.ts, GOU-4073).
    file: 'products-cards-tv.json',
    route: '/products/cards',
    siteRoute: '/api/products/cards',
    method: 'POST',
    body: { verticalId: 'tv', pageNumber: 0, pageSize: 6 },
  },
  // Open data pages (tests/ci/opendata-contrast-v1.spec.ts, GOU-4091).
  { file: 'opendata.json', route: '/opendata', siteRoute: '/api/opendata' },
  {
    file: 'opendata-gtin.json',
    route: '/opendata/gtin',
    siteRoute: '/api/opendata/gtin',
  },
  {
    file: 'opendata-isbn.json',
    route: '/opendata/isbn',
    siteRoute: '/api/opendata/isbn',
  },
  {
    // The hub reads the facts of each dataset; two columns are enough for its JSON-LD (GOU-5340).
    file: 'opendata-impact.json',
    route: '/opendata/impact',
    siteRoute: '/api/opendata/impact',
    transform: datasets =>
      datasets.map(dataset => ({
        ...dataset,
        headers: [],
        sampleRows: [],
        columns: dataset.columns.slice(0, 2),
      })),
  },
  // Team page (tests/ci/opendata-contrast-v1.spec.ts, GOU-5340).
  { file: 'team.json', route: '/team', siteRoute: '/api/team' },
  // Search page of tests/ci/search-page-v2.spec.ts (GOU-4710): `match` tells the stub which request of the route
  // each fixture answers. The products are cut to the card fields the page keeps (`slimGlobalSearchResponse`),
  // 1.6 MB to about 300 KB.
  {
    file: 'search-global-lave-linge.json',
    route: '/products/search',
    siteRoute: '/api/products/search',
    method: 'POST',
    body: { query: 'lave-linge' },
    match: { body: { query: 'lave-linge' } },
    transform: slimGlobalSearchResponse,
  },
  {
    // Empty state of the search.
    file: 'search-global-zzqxwvk.json',
    route: '/products/search',
    siteRoute: '/api/products/search',
    method: 'POST',
    body: { query: 'zzqxwvk' },
    match: { body: { query: 'zzqxwvk' } },
  },
  {
    // Filter counts of a search with a query (`search-baseline` of pages/search/index.vue), without products,
    // as the page keeps them. The site relays it to POST /products, the query in the query string.
    file: 'search-products-aggregations.json',
    route: '/products',
    siteRoute: '/api/products/search',
    method: 'POST',
    body: {
      query: 'lave-linge',
      pageNumber: 0,
      pageSize: 1,
      include: ['base'],
      aggs: {
        aggs: [
          {
            name: 'price.minPrice.price',
            field: 'price.minPrice.price',
            type: 'range',
            buckets: 10,
          },
          {
            name: 'offersCount',
            field: 'offersCount',
            type: 'range',
            buckets: 10,
          },
          {
            name: 'gtinInfos.country',
            field: 'gtinInfos.country',
            type: 'terms',
          },
          {
            name: 'price.conditions',
            field: 'price.conditions',
            type: 'terms',
          },
        ],
      },
    },
    match: { params: { include: 'base' } },
    transform: aggregationsOnlySearchResponse,
  },
  {
    // /partenaires (tests/ci/page-matrix.spec.ts, GOU-5281): the longest names, the ones that widen a card, spread
    // among shorter ones over several slides.
    file: 'partners-affiliation.json',
    route: '/partners/affiliation',
    siteRoute: '/api/partners/affiliation',
    transform: partners => {
      const byLength = partners.toSorted(
        (a, b) => b.name.length - a.name.length || (a.id < b.id ? -1 : 1)
      )
      const short = byLength.slice(-20)
      return byLength
        .slice(0, 10)
        .flatMap((partner, index) => [
          partner,
          ...short.slice(index * 2, index * 2 + 2),
        ])
    },
  },
  {
    file: 'partners-ecosystem.json',
    route: '/partners/ecosystem',
    siteRoute: '/api/partners/ecosystem',
  },
  {
    file: 'partners-mentors.json',
    route: '/partners/mentors',
    siteRoute: '/api/partners/mentors',
  },
]

const only = process.argv.slice(2)

for (const {
  file,
  route,
  siteRoute,
  method = 'GET',
  body,
  match,
  transform = json => json,
} of ROUTES.filter(({ file }) => only.length === 0 || only.includes(file))) {
  const url = FRONT_API_URL
    ? `${FRONT_API_URL}${route}?edition=fr-FR`
    : `${SITE_URL}${siteRoute}`
  // A POST of the site needs the double-submit CSRF pair (server/utils/csrf.ts); any value matches.
  const csrf = method === 'POST' && !FRONT_API_URL ? 'record-fixtures' : null
  const response = await fetch(url, {
    method,
    ...(body ? { body: JSON.stringify(body) } : {}),
    headers: {
      accept: 'application/json',
      ...(body ? { 'content-type': 'application/json' } : {}),
      ...(csrf
        ? {
            origin: SITE_URL,
            cookie: `csrf_token=${csrf}`,
            'x-csrf-token': csrf,
          }
        : {}),
      ...(FRONT_API_URL && FRONT_API_TOKEN
        ? { 'X-Shared-Token': FRONT_API_TOKEN }
        : {}),
    },
  })
  if (!response.ok) {
    throw new Error(`${method} ${url} answered ${response.status}`)
  }
  const fixture = {
    $comment:
      'Recorded by `node tests/ci/record-front-api-fixtures.mjs` (run from frontend/); do not edit by hand.',
    route,
    ...(method === 'GET' ? {} : { method }),
    ...(match ? { match } : {}),
    source: FRONT_API_URL
      ? `${FRONT_API_URL}${route}`
      : `${SITE_URL}${siteRoute}`,
    body: transform(await response.json()),
  }
  // Recorded from the beta, a fixture keeps the images of the only static host the browser of the tests may reach.
  writeFileSync(
    join(FIXTURES_DIR, file),
    `${JSON.stringify(fixture, null, 2)}\n`.replaceAll(
      'https://beta.static.nudger.fr/',
      'https://static.nudger.fr/'
    )
  )
  console.log(`${file}: ${route} <- ${fixture.source}`)
}
