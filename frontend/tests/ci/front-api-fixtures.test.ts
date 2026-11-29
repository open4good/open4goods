// @vitest-environment node
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  CategoryNavigationDtoFromJSON,
  CategoryNavigationDtoToJSON,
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

/**
 * Fields front-api sends that the generated client does not know yet (AttributeParserConfig of
 * the model module). Remove them once `pnpm generate:api` has caught up.
 */
const KNOWN_DRIFT = new Set(
  [
    'flagValues',
    'maxValue',
    'minValue',
    'sourceUnits',
    'unitFactors',
    'unitlessHints',
  ].flatMap(field => [
    `.descendantVerticals[].vertical.popularAttributes[].parser.${field}`,
    `.popularCategories[].vertical.popularAttributes[].parser.${field}`,
  ])
)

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

      const drift = new Set(
        driftPaths(fixture.body as Json, codec!.decode(fixture.body))
      )
      expect([...drift].filter(path => !KNOWN_DRIFT.has(path))).toEqual([])
    }
  )
})
