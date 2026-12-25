import { globSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import frFR from './fr-FR.json'

// A key that no catalogue has shows its raw path on the page. The parity of the
// catalogues (scripts/translation/parity.py) cannot see it: this test reads the
// literal keys that the code calls.
const CALL =
  /(?<![\w.])(?:\$?t|tm|translatePlural)\(\s*(['"`])([A-Za-z][\w-]*(?:\.[\w-]+)+)\1/g
const KEYPATH = /(?<![\w:-])keypath="([\w.-]+)"/g

const ROOT = resolve(__dirname, '../..')

/** Every path of a catalogue, groups included: `tm()` reads a whole group. */
const collectPaths = (node: unknown, path = ''): string[] =>
  node && typeof node === 'object'
    ? Object.entries(node).flatMap(([key, value]) => {
        const child = path ? `${path}.${key}` : key
        return [child, ...collectPaths(value, child)]
      })
    : []

const calledKeys = (source: string): string[] => [
  ...[...source.matchAll(CALL)].map(match => match[2]!),
  ...[...source.matchAll(KEYPATH)].map(match => match[1]!),
]

describe('i18n keys called by the code', () => {
  it('reads the calls of a component', () => {
    expect(
      calledKeys(
        `{{ $t('a.b') }} t(\n 'c.d', { n }) tm("e.f") <i18n-t keypath="g.h" /> set('i.j')`
      )
    ).toEqual(['a.b', 'c.d', 'e.f', 'g.h'])
  })

  it('all exist in fr-FR', () => {
    const paths = new Set(collectPaths(frFR))
    const files = globSync('{app,shared}/**/*.{vue,ts}', { cwd: ROOT }).filter(
      file => !/\.spec\.ts$|^shared\/api-client\//.test(file)
    )
    const called = files.flatMap(file =>
      calledKeys(readFileSync(resolve(ROOT, file), 'utf8')).map(key => ({
        file,
        key,
      }))
    )

    expect(called.length).toBeGreaterThan(1000)
    expect(called.filter(({ key }) => !paths.has(key))).toEqual([])
  })
})
