import { describe, expect, it } from 'vitest'
import { createVuetify } from 'vuetify'

import { vuetifyThemes } from '~~/config/theme/palettes'
import { mergeCurrentThemesIntoDesignV1 } from '~~/shared/constants/theme'

import {
  moveVuetifyThemeStylesheetToHead,
  pruneVuetifyThemeCss,
} from './vuetify-theme-stylesheet'

// Vuetify's sheet as the server renders it with the DA v1 on.
const theme = createVuetify({
  theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
}).theme as unknown as {
  themes: { value: Parameters<typeof mergeCurrentThemesIntoDesignV1>[0] }
  styles: { value: string }
}
mergeCurrentThemesIntoDesignV1(theme.themes.value)
const sheet = theme.styles.value
const minified = sheet.replace(/\s*([{};])\s*/g, '$1').replaceAll(';}', '}')
const COLOUR_RULE = /\.((?:bg|text|border|on)-[\w-]+)\{[^}]*\}/g
const usedClasses = new Set([
  'v-application',
  'bg-surface',
  'text-text-neutral-secondary',
  'border-border-primary-strong',
  'on-surface',
])

describe('vuetify-theme-stylesheet', () => {
  it('keeps every rule, in its layer, but the colour classes the page does not use', () => {
    const everyClass = new Set(
      [...sheet.matchAll(/\.([\w-]+) \{/g)].map(match => match[1]!)
    )
    expect(pruneVuetifyThemeCss(sheet, everyClass)).toBe(minified)

    const pruned = pruneVuetifyThemeCss(sheet, usedClasses)
    expect(pruned).toBe(
      minified.replace(COLOUR_RULE, (rule, className: string) =>
        usedClasses.has(className) ? rule : ''
      )
    )
    expect(pruned).toMatch(
      /^@layer vuetify-utilities\{@layer theme-base\{:root\{color-scheme: light\}:root\{/
    )
    expect(
      [...pruned.matchAll(/\.v-theme--([\w-]+)\{/g)].map(match => match[1])
    ).toEqual(['nudger-v1', 'dark-v1'])
    expect(
      [...pruned.matchAll(COLOUR_RULE)].map(match => match[1]).sort()
    ).toEqual([...usedClasses].filter(name => name !== 'v-application').sort())
    // Criterion of GOU-4319: 60 KB at most on the reference article (163 KB before).
    expect(sheet.length).toBeGreaterThan(100_000)
    expect(pruned.length).toBeLessThan(60_000)
  })

  it('moves the sheet to the end of the head, pruned to the classes of the body and teleports', () => {
    const html = {
      head: ['<link rel="stylesheet" href="/_nuxt/styles-core.css">'],
      bodyPrepend: [
        `<style id="vuetify-theme-stylesheet">${sheet}</style><noscript>x</noscript>`,
      ],
      body: [
        '<div id="__nuxt"><div class="v-application v-theme--nudger-v1"><p class="text-text-link\n bg-primary">x</p></div></div>',
      ],
      bodyAppend: ['<div id="teleports"><div class="bg-surface"></div></div>'],
    }

    moveVuetifyThemeStylesheetToHead(html)

    expect(html.bodyPrepend).toEqual(['<noscript>x</noscript>'])
    expect(html.head).toEqual([
      '<link rel="stylesheet" href="/_nuxt/styles-core.css">',
      `<style id="vuetify-theme-stylesheet">${pruneVuetifyThemeCss(
        sheet,
        new Set([
          'v-application',
          'v-theme--nudger-v1',
          'text-text-link',
          'bg-primary',
          'bg-surface',
        ])
      )}</style>`,
    ])
    expect(html.head[1]).toContain('.text-text-link{')
    expect(html.head[1]).not.toContain('.text-primary{')
  })

  it('leaves a page without the sheet unchanged', () => {
    const html = {
      head: ['<title>x</title>'],
      bodyPrepend: [],
      body: ['<p class="bg-surface">x</p>'],
      bodyAppend: [],
    }
    const before = structuredClone(html)

    moveVuetifyThemeStylesheetToHead(html)

    expect(html).toEqual(before)
  })
})
