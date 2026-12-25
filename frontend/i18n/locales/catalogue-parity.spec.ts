import { globSync, readdirSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import frFR from './fr-FR.json'

// ADR 0025: a missing key never falls back to another language, so every
// catalogue the app can load has exactly the keys of the reference (fr-FR).
// The app can load a catalogue once it has an entry file (<code>.ts). A
// catalogue still being translated (de-AT.json alone) may be incomplete, but
// it never holds a key that the reference does not know.
const FILES = readdirSync(__dirname)
const CODES = FILES.filter(
  file => file.endsWith('.json') && file !== 'fr-FR.json'
).map(file => file.replace(/\.json$/, ''))
const LOADED = CODES.filter(code => FILES.includes(`${code}.ts`))

const ROOT = resolve(__dirname, '../..')

const readCatalogue = (code: string): unknown =>
  JSON.parse(readFileSync(resolve(__dirname, `${code}.json`), 'utf8'))

/** Path and text of every message; list items count as keys `list.0`, `list.1`. */
const collectLeaves = (node: unknown, path = ''): [string, unknown][] =>
  node && typeof node === 'object'
    ? Object.entries(node).flatMap(([key, value]) =>
        collectLeaves(value, path ? `${path}.${key}` : key)
      )
    : [[path, node]]

/** Named or list placeholders of a message, without the literals such as {'|'}. */
const placeholders = (message: unknown): string[] =>
  [
    ...new Set(
      [...String(message).matchAll(/\{\s*([\w-]+)\s*\}/g)].map(
        match => match[1]!
      )
    ),
  ].sort()

const REFERENCE = new Map(collectLeaves(frFR))

describe('i18n catalogue parity', () => {
  it('finds the catalogues', () => {
    expect(LOADED).toContain('en-US')
  })

  it.each(LOADED)('%s has every key of fr-FR', code => {
    const keys = new Set(collectLeaves(readCatalogue(code)).map(([key]) => key))

    expect([...REFERENCE.keys()].filter(key => !keys.has(key))).toEqual([])
  })

  it.each(CODES)('%s has no key unknown to fr-FR', code => {
    const unknown = collectLeaves(readCatalogue(code))
      .map(([key]) => key)
      .filter(key => !REFERENCE.has(key))

    expect(unknown).toEqual([])
  })

  it.each(CODES)('%s has the placeholders of fr-FR', code => {
    const different = collectLeaves(readCatalogue(code))
      .filter(
        ([key, message]) =>
          REFERENCE.has(key) &&
          placeholders(message).join() !==
            placeholders(REFERENCE.get(key)).join()
      )
      .map(([key]) => key)

    expect(different).toEqual([])
  })
})

// A key that no catalogue has would show its raw path: the catalogues stay at
// parity, so only this check sees it. It reads the literal keys of the code.
const CALL =
  /(?<![\w.])(?:\$?t|tm|rt|i18n\.t|translatePlural)\(\s*(['"`])([A-Za-z][\w-]*(?:\.[\w-]+)+)\1/g
const KEYPATH = /(?<![\w:-])keypath="([\w.-]+)"/g

describe('i18n keys called by the code', () => {
  it('all exist in fr-FR', () => {
    const paths = new Set<string>()
    for (const key of REFERENCE.keys()) {
      const parts = key.split('.')
      parts.forEach((_, index) =>
        paths.add(parts.slice(0, index + 1).join('.'))
      )
    }

    const files = globSync('{app,shared}/**/*.{vue,ts}', { cwd: ROOT }).filter(
      file => !/\.spec\.ts$|^shared\/api-client\//.test(file)
    )
    const missing = files.flatMap(file => {
      const source = readFileSync(resolve(ROOT, file), 'utf8')
      return [
        ...[...source.matchAll(CALL)].map(match => match[2]!),
        ...[...source.matchAll(KEYPATH)].map(match => match[1]!),
      ]
        .filter(key => !paths.has(key))
        .map(key => `${file}: ${key}`)
    })

    expect(files.length).toBeGreaterThan(500)
    expect(missing).toEqual([])
  })
})
