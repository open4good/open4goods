#!/usr/bin/env node
// Records the front-api answers that tests/ci/stub-front-api.mjs serves in CI (GOU-3078).
// Run from frontend/ when a guide page calls a new route or when the contract changes:
//   node tests/ci/record-front-api-fixtures.mjs
// File names as arguments record only those fixtures (`... product-tv.json`).
// By default it reads the public site's server routes (https://nudger.fr/api/categories...), which
// relay front-api through the generated client: same JSON as front-api, without its token. To read
// front-api itself, set FRONT_API_URL and FRONT_API_TOKEN (sent as X-Shared-Token, never written).
// tests/ci/front-api-fixtures.spec.ts checks each fixture against the generated OpenAPI types.
import { readdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const FIXTURES_DIR = join(import.meta.dirname, 'fixtures')
const MODELS_DIR = join(import.meta.dirname, '../../shared/api-client/models')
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
]

const only = process.argv.slice(2)

/** Fields the generated client decodes as a `Set` (`new Set(json['mpn'])`, `new Set((json['sources']...`). */
const SET_FIELDS = new Set(
  readdirSync(MODELS_DIR).flatMap(file =>
    [
      ...readFileSync(join(MODELS_DIR, file), 'utf8').matchAll(
        /new Set\(\s*\(?json\['(\w+)'\]/g
      ),
    ].map(([, field]) => field)
  )
)

/**
 * The site routes serialise those `Set` fields as `{}` (their content is lost on the way); front-api
 * answers arrays, which the stub must serve, so they are recorded as empty arrays.
 */
const restoreSets = value => {
  if (Array.isArray(value)) {
    return value.map(restoreSets)
  }
  if (value === null || typeof value !== 'object') {
    return value
  }
  return Object.fromEntries(
    Object.entries(value).map(([key, field]) => [
      key,
      SET_FIELDS.has(key) &&
      field !== null &&
      typeof field === 'object' &&
      !Array.isArray(field)
        ? []
        : restoreSets(field),
    ])
  )
}

for (const { file, route, siteRoute } of ROUTES.filter(
  ({ file }) => only.length === 0 || only.includes(file)
)) {
  const url = FRONT_API_URL
    ? `${FRONT_API_URL}${route}?domainLanguage=fr`
    : `${SITE_URL}${siteRoute}`
  const response = await fetch(url, {
    headers: {
      accept: 'application/json',
      ...(FRONT_API_URL && FRONT_API_TOKEN
        ? { 'X-Shared-Token': FRONT_API_TOKEN }
        : {}),
    },
  })
  if (!response.ok) {
    throw new Error(`GET ${url} answered ${response.status}`)
  }
  const fixture = {
    $comment:
      'Recorded by `node tests/ci/record-front-api-fixtures.mjs` (run from frontend/); do not edit by hand.',
    route,
    source: FRONT_API_URL
      ? `${FRONT_API_URL}${route}`
      : `${SITE_URL}${siteRoute}`,
    body: FRONT_API_URL
      ? await response.json()
      : restoreSets(await response.json()),
  }
  writeFileSync(
    join(FIXTURES_DIR, file),
    `${JSON.stringify(fixture, null, 2)}\n`
  )
  console.log(`${file}: ${route} <- ${fixture.source}`)
}
