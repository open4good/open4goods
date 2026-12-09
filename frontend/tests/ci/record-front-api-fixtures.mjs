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
    // Counts of the search banner meta line (tests/ci/page-banner-v1.spec.ts, GOU-3887).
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
]

const only = process.argv.slice(2)

for (const { file, route, siteRoute, method = 'GET', body } of ROUTES.filter(
  ({ file }) => only.length === 0 || only.includes(file)
)) {
  const url = FRONT_API_URL
    ? `${FRONT_API_URL}${route}?domainLanguage=fr`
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
    source: FRONT_API_URL
      ? `${FRONT_API_URL}${route}`
      : `${SITE_URL}${siteRoute}`,
    body: await response.json(),
  }
  writeFileSync(
    join(FIXTURES_DIR, file),
    `${JSON.stringify(fixture, null, 2)}\n`
  )
  console.log(`${file}: ${route} <- ${fixture.source}`)
}
