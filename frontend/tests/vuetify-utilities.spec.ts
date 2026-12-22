import { readdirSync, readFileSync } from 'node:fs'
import { extname, join, relative, resolve } from 'node:path'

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
  '.json',
  '.sass',
  '.scss',
])
// The settings themselves name every family and colour they keep or drop.
const SETTINGS_FILES = new Set([
  join(FRONTEND_DIR, 'app/assets/sass/vuetify-settings.scss'),
  join(FRONTEND_DIR, 'app/assets/sass/base/_vuetify-colors.scss'),
])
// The theme palettes write out Vuetify's variables, `'elevation-overlay-color': 'black'` included: a value, not a
// `color` prop (GOU-4552).
const THEME_PALETTES_FILE = join(FRONTEND_DIR, 'config/theme/palettes.ts')
// Static files served as is, never rendered by Vuetify. The release workflow writes the release notes there
// before the tests: a PR title naming a purged class (`pt-md-10`, #3851) failed the v1.0.94 release.
const PUBLIC_DIR = join(FRONTEND_DIR, 'app/public')
// The only Markdown scanned, rendered with MDC components: a README names a class without using it (GOU-4813).
const BLOG_DIR = join(FRONTEND_DIR, 'content/blog')

const listSourceFiles = (dir: string): string[] =>
  readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) {
      return entry.name === 'node_modules' || path === PUBLIC_DIR
        ? []
        : listSourceFiles(path)
    }
    const extension = extname(entry.name)
    return (SOURCE_EXTENSIONS.has(extension) ||
      (extension === '.md' && dir.startsWith(BLOG_DIR))) &&
      !entry.name.includes('.spec.') &&
      !SETTINGS_FILES.has(path) &&
      path !== THEME_PALETTES_FILE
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

// The levels of docs/design/typographie.md section 3: size, weight, line-height, letter-spacing.
const TITLE_3 = [
  'clamp(1.125rem, 1.0786rem + 0.1905vw, 1.25rem)',
  '600',
  '1.35',
  'normal',
]
const TYPE_LEVELS: Record<string, string[]> = {
  'text-display-medium': [
    'clamp(2rem, 1.5357rem + 1.9048vw, 3.25rem)',
    '700',
    '1.1',
    'normal',
  ],
  'text-headline-large': [
    'clamp(1.75rem, 1.4714rem + 1.1429vw, 2.5rem)',
    '700',
    '1.2',
    '-0.015em',
  ],
  'text-headline-small': [
    'clamp(1.375rem, 1.2357rem + 0.5714vw, 1.75rem)',
    '700',
    '1.25',
    '-0.01em',
  ],
  'text-title-large': TITLE_3,
  'text-body-large': ['1rem', '400', '1.5', 'normal'],
  'text-body-medium': ['0.875rem', '400', '1.45', 'normal'],
  'text-label-large': ['0.875rem', '600', '1.45', 'normal'],
  'text-body-small': ['0.75rem', '400', '1.35', 'normal'],
}

const TYPE_PROPERTIES = [
  'font-size',
  'font-weight',
  'line-height',
  'letter-spacing',
]

// Font declarations of the rules whose selector is exactly `selector` (Vuetify
// splits a component rule in several blocks); the last value wins.
const fontOf = (css: string, selector: string): string[] => {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const body = Array.from(
    css.matchAll(
      new RegExp(`(?:^|[}\\n])\\s*${escaped}\\s*\\{([^}]*)\\}`, 'g')
    ),
    match => match[1]
  ).join(';')
  return TYPE_PROPERTIES.map(
    property =>
      Array.from(
        body.matchAll(new RegExp(`(?:^|[;\\s])${property}:\\s*([^;]+);`, 'g')),
        match => match[1]!.trim()
      ).at(-1) ?? ''
  )
}

const compileComponent = (path: string): string =>
  compileCss(
    `@use 'app/assets/sass/vuetify-settings';@use 'vuetify/lib/components/${path}';`
  )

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

  it('gives each class of the type scale its level (GOU-3939)', () => {
    const css = compileCss(
      `@use 'app/assets/sass/vuetify-settings';@use 'vuetify/lib/styles/utilities';`
    )
    for (const [name, level] of Object.entries(TYPE_LEVELS)) {
      expect(fontOf(css, `.${name}`), name).toEqual(level)
    }
  })

  it('gives each font size token the size of its level (GOU-3969)', () => {
    const tokens = compileCss(`@use 'app/assets/sass/base/tokens';`)
    const sizeOf = (name: string) =>
      tokens.match(new RegExp(`--font-size-${name}:\\s*([^;]+);`))?.[1]
    expect({
      display: sizeOf('display'),
      'title-1': sizeOf('title-1'),
      'title-2': sizeOf('title-2'),
      'title-3': sizeOf('title-3'),
      body: sizeOf('body'),
      small: sizeOf('small'),
      caption: sizeOf('caption'),
    }).toEqual({
      display: TYPE_LEVELS['text-display-medium']![0],
      'title-1': TYPE_LEVELS['text-headline-large']![0],
      'title-2': TYPE_LEVELS['text-headline-small']![0],
      'title-3': TYPE_LEVELS['text-title-large']![0],
      body: TYPE_LEVELS['text-body-large']![0],
      small: TYPE_LEVELS['text-body-medium']![0],
      caption: TYPE_LEVELS['text-body-small']![0],
    })
  })

  it('takes the component defaults from the type scale (GOU-3939)', () => {
    const card = compileComponent('VCard/VCard.sass')
    expect(fontOf(card, '.v-card-title').slice(0, 2)).toEqual(
      TITLE_3.slice(0, 2)
    )
    expect(fontOf(card, '.v-card-text')).toEqual(
      expect.arrayContaining(['0.875rem', '400', 'normal'])
    )
    expect(
      fontOf(compileComponent('VAlert/VAlert.sass'), '.v-alert-title')
    ).toEqual(TITLE_3)
    expect(
      fontOf(compileComponent('VList/VListItem.sass'), '.v-list-item-title')
    ).toEqual(['1rem', '400', '1.5', 'normal'])
    expect(
      fontOf(compileComponent('VBtn/VBtn.sass'), '.v-btn').slice(1, 4)
    ).toEqual(['600', 'normal', '0'])
    expect(
      fontOf(
        compileComponent('VSlider/VSliderThumb.sass'),
        '.v-slider-thumb__label'
      )[0]
    ).toBe('0.75rem')
  })
})

// GOU-3938: the v3 type classes were migrated to the v4 scale (GOU-3933, tranches 2a to 2c).
// Vuetify no longer generates them, so a new one would render without style.
const V3_TYPE_CLASS =
  /\btext-(h[1-6]|body-[12]|caption|overline|subtitle-[12]|button)\b/

describe('Type classes v3 (GOU-3938)', () => {
  it('are no longer used in app/', () => {
    const offenders = listSourceFiles(join(FRONTEND_DIR, 'app')).flatMap(file =>
      readFileSync(file, 'utf8')
        .split('\n')
        .flatMap((line, index) =>
          V3_TYPE_CLASS.test(line)
            ? [`${relative(FRONTEND_DIR, file)}:${index + 1}: ${line.trim()}`]
            : []
        )
    )

    expect(offenders).toEqual([])
  })
})
