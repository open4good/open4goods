import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  AffiliationPartnerDtoFromJSON,
  AffiliationPartnerDtoToJSON,
  CategoriesStatsDtoFromJSON,
  CategoriesStatsDtoToJSON,
  CategoryNavigationDtoFromJSON,
  CategoryNavigationDtoToJSON,
  GlobalSearchResponseDtoFromJSON,
  GlobalSearchResponseDtoToJSON,
  ImpactScoreHistoryFromJSON,
  ImpactScoreHistoryToJSON,
  ImpactScoreStatsDtoFromJSON,
  ImpactScoreStatsDtoToJSON,
  OpenDataDatasetDtoFromJSON,
  OpenDataDatasetDtoToJSON,
  OpenDataOverviewDtoFromJSON,
  OpenDataOverviewDtoToJSON,
  ProductCardSearchResponseDtoFromJSON,
  ProductCardSearchResponseDtoToJSON,
  ProductDtoFromJSON,
  ProductDtoToJSON,
  ProductFieldOptionsResponseFromJSON,
  ProductFieldOptionsResponseToJSON,
  ProductSearchResponseDtoFromJSON,
  ProductSearchResponseDtoToJSON,
  StaticPartnerDtoFromJSON,
  StaticPartnerDtoToJSON,
  TeamPropertiesFromJSON,
  TeamPropertiesToJSON,
  VerticalConfigDtoFromJSON,
  VerticalConfigDtoToJSON,
  VerticalConfigFullDtoFromJSON,
  VerticalConfigFullDtoToJSON,
} from '~~/shared/api-client'

/**
 * The stub of tests/ci/stub-front-api.mjs serves these fixtures in place of front-api (GOU-3078).
 * Each one goes through the generated OpenAPI client (FromJSON then ToJSON): a field the types do
 * not know is dropped, and shows up here as contract drift. Fix it by regenerating the client
 * (`pnpm generate:api`) or the fixtures (`node tests/ci/record-front-api-fixtures.mjs`).
 * The client maps `null` to `undefined`, so a null field and a missing one compare equal.
 */
const FIXTURES_DIR = join(import.meta.dirname, 'fixtures')

type Fixture = { route: string; body: unknown }
type Json = null | boolean | number | string | Json[] | { [key: string]: Json }

const roundTrip =
  (fromJson: (json: unknown) => unknown, toJson: (value: never) => unknown) =>
  (json: unknown): Json =>
    JSON.parse(JSON.stringify(toJson(fromJson(json) as never)))

const CODECS: Array<{ route: RegExp; decode: (body: unknown) => Json }> = [
  {
    route: /^\/category$/,
    decode: body =>
      (body as unknown[]).map(
        roundTrip(VerticalConfigDtoFromJSON, VerticalConfigDtoToJSON)
      ),
  },
  {
    route: /^\/category\/navigation$/,
    decode: roundTrip(
      CategoryNavigationDtoFromJSON,
      CategoryNavigationDtoToJSON
    ),
  },
  {
    route: /^\/category\/[^/]+$/,
    decode: roundTrip(
      VerticalConfigFullDtoFromJSON,
      VerticalConfigFullDtoToJSON
    ),
  },
  {
    route: /^\/category\/[^/]+\/impact-score-stats$/,
    decode: roundTrip(ImpactScoreStatsDtoFromJSON, ImpactScoreStatsDtoToJSON),
  },
  {
    route: /^\/products\/cards$/,
    decode: roundTrip(
      ProductCardSearchResponseDtoFromJSON,
      ProductCardSearchResponseDtoToJSON
    ),
  },
  {
    // Global search (GOU-4710).
    route: /^\/products\/search$/,
    decode: roundTrip(
      GlobalSearchResponseDtoFromJSON,
      GlobalSearchResponseDtoToJSON
    ),
  },
  {
    // Product search, filter counts of the search page (GOU-4710).
    route: /^\/products$/,
    decode: roundTrip(
      ProductSearchResponseDtoFromJSON,
      ProductSearchResponseDtoToJSON
    ),
  },
  {
    route: /^\/products\/fields\/(filters|sortable)\/[^/]+$/,
    decode: roundTrip(
      ProductFieldOptionsResponseFromJSON,
      ProductFieldOptionsResponseToJSON
    ),
  },
  {
    route: /^\/products\/\d+\/impact-score-history$/,
    decode: roundTrip(ImpactScoreHistoryFromJSON, ImpactScoreHistoryToJSON),
  },
  {
    route: /^\/products\/\d+$/,
    decode: roundTrip(ProductDtoFromJSON, ProductDtoToJSON),
  },
  {
    route: /^\/stats\/categories$/,
    decode: roundTrip(CategoriesStatsDtoFromJSON, CategoriesStatsDtoToJSON),
  },
  {
    route: /^\/opendata$/,
    decode: roundTrip(OpenDataOverviewDtoFromJSON, OpenDataOverviewDtoToJSON),
  },
  {
    route: /^\/opendata\/(gtin|isbn)$/,
    decode: roundTrip(OpenDataDatasetDtoFromJSON, OpenDataDatasetDtoToJSON),
  },
  {
    route: /^\/opendata\/impact$/,
    decode: body =>
      (body as unknown[]).map(
        roundTrip(OpenDataDatasetDtoFromJSON, OpenDataDatasetDtoToJSON)
      ),
  },
  {
    route: /^\/team$/,
    decode: roundTrip(TeamPropertiesFromJSON, TeamPropertiesToJSON),
  },
  {
    route: /^\/partners\/affiliation$/,
    decode: body =>
      (body as unknown[]).map(
        roundTrip(AffiliationPartnerDtoFromJSON, AffiliationPartnerDtoToJSON)
      ),
  },
  {
    route: /^\/partners\/(ecosystem|mentors)$/,
    decode: body =>
      (body as unknown[]).map(
        roundTrip(StaticPartnerDtoFromJSON, StaticPartnerDtoToJSON)
      ),
  },
]

const isObject = (value: Json | undefined): value is { [key: string]: Json } =>
  typeof value === 'object' && value !== null

/** Paths (array indexes folded to `[]`) where the recorded JSON and the round trip differ. */
const driftPaths = (
  recorded: Json | undefined,
  decoded: Json | undefined,
  path = ''
): string[] => {
  if (recorded === null) {
    return decoded === undefined || decoded === null ? [] : [path]
  }
  if (isObject(recorded) && isObject(decoded)) {
    const keys = new Set([...Object.keys(recorded), ...Object.keys(decoded)])
    return [...keys].flatMap(key =>
      driftPaths(
        (recorded as Record<string, Json>)[key],
        (decoded as Record<string, Json>)[key],
        Array.isArray(recorded) ? `${path}[]` : `${path}.${key}`
      )
    )
  }
  return JSON.stringify(recorded) === JSON.stringify(decoded) ? [] : [path]
}

const fixtures = readdirSync(FIXTURES_DIR)
  .filter(file => file.endsWith('.json'))
  .map(file => ({
    file,
    fixture: JSON.parse(
      readFileSync(join(FIXTURES_DIR, file), 'utf8')
    ) as Fixture,
  }))

describe('front-api CI fixtures', () => {
  it('covers the routes a guide page calls', () => {
    expect(fixtures.map(({ fixture }) => fixture.route)).toEqual(
      expect.arrayContaining([
        '/category',
        '/category/navigation',
        '/category/refrigerator',
      ])
    )
  })

  it.each(fixtures)(
    '$file matches the generated OpenAPI types',
    ({ fixture }) => {
      const codec = CODECS.find(({ route }) => route.test(fixture.route))
      expect(codec, `no OpenAPI type mapped to ${fixture.route}`).toBeDefined()

      expect(
        driftPaths(fixture.body as Json, codec!.decode(fixture.body))
      ).toEqual([])
    }
  )
})
