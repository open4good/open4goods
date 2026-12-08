// @vitest-environment node
import { readdirSync, readFileSync } from 'node:fs'
import { extname, join, resolve } from 'node:path'

import { compileString } from 'sass'
import { describe, expect, it } from 'vitest'

// Guards the Vuetify utility purge of GOU-2934: `app/assets/sass/vuetify-settings.scss`
// keeps only the utility classes and Material colours the app renders. A class
// written in a template (or produced by a `rounded`, `border`, `color`... prop)
// that Vuetify generates by default must still be generated with our settings.

const FRONTEND_DIR = resolve(process.cwd())
const SOURCE_DIRS = ['app', 'shared', 'config', 'content']
const SOURCE_EXTENSIONS = new Set([
  '.vue',
  '.ts',
  '.js',
  '.md',
  '.json',
  '.sass',
  '.scss',
])
// The settings themselves name every family and colour they keep or drop.
const SETTINGS_FILES = new Set([
  join(FRONTEND_DIR, 'app/assets/sass/vuetify-settings.scss'),
  join(FRONTEND_DIR, 'app/assets/sass/base/_vuetify-colors.scss'),
])
// Static files served as is, never rendered by Vuetify. The release workflow writes the release notes there
// before the tests: a PR title naming a purged class (`pt-md-10`, #3851) failed the v1.0.94 release.
const PUBLIC_DIR = join(FRONTEND_DIR, 'app/public')

const listSourceFiles = (dir: string): string[] =>
  readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) {
      return entry.name === 'node_modules' || path === PUBLIC_DIR
        ? []
        : listSourceFiles(path)
    }
    return SOURCE_EXTENSIONS.has(extname(entry.name)) &&
      !entry.name.includes('.spec.') &&
      !SETTINGS_FILES.has(path)
      ? [path]
      : []
  })

const compileCss = (source: string): string =>
  compileString(source, {
    loadPaths: [FRONTEND_DIR, join(FRONTEND_DIR, 'node_modules')],
    silenceDeprecations: ['import'],
  }).css

const classesOf = (css: string): Set<string> =>
  new Set(Array.from(css.matchAll(/\.([a-z][\w-]*)/g), match => match[1]!))

const compileClasses = (source: string): Set<string> =>
  classesOf(compileCss(source))

const COLORS = `@use 'vuetify/lib/styles/generic/colors';`
const UTILITIES = `@use 'vuetify/lib/styles/utilities';${COLORS}`

// The seven-level type scale plus label-large (docs/design/typographie.md, choice 7 A).
const TYPE_SCALE = [
  'text-body-large',
  'text-body-medium',
  'text-body-small',
  'text-display-medium',
  'text-headline-large',
  'text-headline-small',
  'text-label-large',
  'text-title-large',
]

// Classes Vuetify builds from props: `rounded="lg"` -> `rounded-lg`, `border="thin"` -> `border-thin`...
const PROP_CLASS =
  /\s(rounded|border|align|justify|align-content|align-self|order)="([^"]+)"/g

describe('Vuetify utility classes (GOU-2934)', () => {
  it('generates every default utility class the sources use', () => {
    const defaults = compileClasses(UTILITIES)
    const colorClasses = compileClasses(COLORS)
    const generated = compileClasses(
      `@use 'app/assets/sass/vuetify-settings';${UTILITIES}@use 'app/assets/sass/base/vuetify-colors';`
    )
    const sources = SOURCE_DIRS.flatMap(dir =>
      listSourceFiles(join(FRONTEND_DIR, dir))
    )
      .map(file => readFileSync(file, 'utf8'))
      .join('\n')

    const tokens = new Set(sources.match(/[A-Za-z0-9_-]+/g))
    const candidates = new Set(tokens)
    for (const token of tokens) {
      // `color="grey"` renders `bg-grey` or `text-grey` depending on the variant.
      if (colorClasses.has(`bg-${token}`)) {
        candidates.add(`bg-${token}`)
        candidates.add(`text-${token}`)
      }
    }
    for (const [, prop, values] of sources.matchAll(PROP_CLASS)) {
      for (const value of values!.split(/\s+/)) {
        candidates.add(`${prop}-${value}`)
      }
    }

    const missing = [...candidates]
      .filter(name => defaults.has(name) && !generated.has(name))
      .sort()

    expect(missing).toEqual([])
  })

  it('generates only the type scale, without breakpoints or font family (GOU-3882)', () => {
    const css = compileCss(
      `@use 'app/assets/sass/vuetify-settings';@use 'vuetify/lib/styles/utilities';`
    )
    // The rules of the typography layer, without the layer name itself.
    const typography =
      css.match(/@layer vuetify-utilities\.typography \{([\s\S]*?)\n\}/)?.[1] ??
      ''

    expect([...classesOf(typography)].sort()).toEqual(TYPE_SCALE)
    expect(typography).not.toContain('font-family')
  })
})
