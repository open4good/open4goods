import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

import { createVuetify } from 'vuetify'

import { ratio } from '../../../docs/design/outils/contraste-roles.mjs'
import {
  CHART_COLOR_KEYS,
  roleColorKey,
  vuetifyPalettes,
  vuetifyThemes,
} from './palettes'

// Read from disk: the test checks the themes against the source of truth, not against the import.
const designRoles = JSON.parse(
  readFileSync(
    resolve(process.cwd(), '../docs/design/outils/couleurs-roles.json'),
    'utf8'
  )
) as { themes: Record<string, Record<string, string>> }

const roles = Object.keys(designRoles.themes.clair!)

// WCAG 2 contrast ratio; Vuetify writes the `on-*` keys it computes as #FFF or #000.
const luminance = (hex: string): number => {
  const digits = hex.slice(1)
  const full =
    digits.length === 3
      ? [...digits].map(digit => digit + digit).join('')
      : digits
  const [red, green, blue] = [0, 2, 4].map(start => {
    const channel = Number.parseInt(full.slice(start, start + 2), 16) / 255
    return channel <= 0.03928
      ? channel / 12.92
      : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * red! + 0.7152 * green! + 0.0722 * blue!
}

const contrastRatio = (foreground: string, background: string): number => {
  const [light, dark] = [luminance(foreground), luminance(background)].sort(
    (a, b) => b - a
  )
  return (light! + 0.05) / (dark! + 0.05)
}

describe('DA v1 theme roles', () => {
  it('covers the 50 roles of couleurs-roles.json', () => {
    expect(roles).toHaveLength(50)
  })

  it.each(['nudger', 'dark', 'nudger-v1', 'dark-v1'] as const)(
    'defines every role in %s',
    theme => {
      roles.forEach(role => {
        expect(vuetifyPalettes[theme][roleColorKey(role)], role).toMatch(
          /^#[0-9A-F]{6}$/i
        )
      })
    }
  )

  it.each([
    ['nudger-v1', 'clair'],
    ['dark-v1', 'sombre-a'],
  ] as const)('gives %s the %s values of the JSON', (theme, source) => {
    roles.forEach(role => {
      expect(vuetifyPalettes[theme][roleColorKey(role)], role).toBe(
        designRoles.themes[source]![role]
      )
    })
  })

  it('keeps the current values in the current themes', () => {
    const { nudger, dark } = vuetifyPalettes

    expect(nudger['text-primary']).toBe(nudger['text-neutral-strong'])
    expect(nudger['surface-page']).toBe('#F4F4F4')
    expect(nudger['surface-inverse']).toBe('#00657F')
    expect(nudger['action-bg']).toBe(nudger.primary)
    expect(dark['surface-page']).toBe(dark['surface-default'])
    expect(dark['text-secondary']).toBe(dark['text-neutral-secondary'])
  })

  // The pastille is not live yet: every theme takes its v1 colours, 3:1 on the surfaces of note-et-score.md § 5.
  it.each([
    ['nudger', 'clair', ['surface-card', 'surface-page']],
    ['dark', 'sombre-a', ['surface-page', 'surface-card', 'surface-raised']],
    ['nudger-v1', 'clair', ['surface-card', 'surface-page']],
    ['dark-v1', 'sombre-a', ['surface-page', 'surface-card', 'surface-raised']],
  ] as const)('gives %s the %s pastille colours', (theme, source, surfaces) => {
    const palette = vuetifyPalettes[theme]
    const dots = roles.filter(role => role.startsWith('score.dot.'))

    expect(dots).toHaveLength(5)
    dots.forEach(role => {
      const colour = palette[roleColorKey(role)]!
      expect(colour, role).toBe(designRoles.themes[source]![role])
      surfaces.forEach(surface =>
        expect(
          ratio(colour, palette[surface]!),
          `${role} / ${surface}`
        ).toBeGreaterThanOrEqual(3)
      )
    })
  })

  it('renders the old keys with v1 values under the v1 themes', () => {
    const v1Light = vuetifyPalettes['nudger-v1']
    const v1Dark = vuetifyPalettes['dark-v1']

    Object.keys(vuetifyPalettes.nudger).forEach(key =>
      expect(v1Light, key).toHaveProperty(key)
    )
    expect(v1Light['text-neutral-soft']).toBe('#576B73')
    expect(v1Light.background).toBe('#F4F4F4')
    expect(v1Dark['surface-default']).toBe('#0F1A1F')
    expect(v1Dark.surface).toBe('#16232A')
    expect(v1Dark.primary).toBe('#00DE9F')
    expect(v1Light['energy-class-a']).toBe(
      vuetifyPalettes.nudger['energy-class-a']
    )
  })

  // Vuetify merges every light theme with `light` (and dark one with `dark`) and computes the missing `on-*`
  // keys: check what it renders, not the palette objects alone.
  it.each(['nudger-v1', 'dark-v1'] as const)(
    'renders readable text on the Vuetify colours of %s',
    theme => {
      const { colors } = createVuetify({
        theme: { themes: vuetifyThemes },
      }).theme.computedThemes.value[theme]!
      const base = ['primary', 'secondary', 'accent', 'error', 'info']
      const more = ['success', 'warning', 'background', 'surface']

      ;[...base, ...more].forEach(key => {
        expect(
          contrastRatio(colors[`on-${key}`]!, colors[key]!),
          `on-${key} on ${key}`
        ).toBeGreaterThanOrEqual(4.5)
      })
      expect(colors['on-secondary']).toBe(
        vuetifyPalettes[theme]['text-on-gradient']
      )
      expect(colors['on-accent']).toBe(vuetifyPalettes[theme]['surface-card'])
    }
  )

  // GOU-4137: a state surface (`color="state-success-bg"`) takes its state text, the pair of couleurs.md.
  it.each([
    ['nudger-v1', 'clair'],
    ['dark-v1', 'sombre-a'],
  ] as const)(
    'renders the state text on the state surfaces of %s',
    (theme, da) => {
      const { colors } = createVuetify({
        theme: { themes: vuetifyThemes },
      }).theme.computedThemes.value[theme]!

      ;['success', 'warning', 'error', 'info'].forEach(state => {
        expect(colors[`state-${state}-bg`]).toBe(
          designRoles.themes[da]![`state.${state}.bg`]
        )
        expect(colors[`on-state-${state}-bg`], state).toBe(
          designRoles.themes[da]![`state.${state}.text`]
        )
      })
    }
  )

  // GOU-3893: Vuetify fills its own surface keys with light colours in a dark theme (tooltip, flat chip).
  it('keeps the Vuetify surfaces of dark-v1 dark', () => {
    const { colors } = createVuetify({
      theme: { themes: vuetifyThemes },
    }).theme.computedThemes.value['dark-v1']!
    const raised = designRoles.themes['sombre-a']!['surface.raised']!

    ;['surface-bright', 'surface-light', 'surface-variant'].forEach(key => {
      expect(colors[key], key).toBe(raised)
    })
    expect(
      contrastRatio(colors['on-surface-variant']!, colors['surface-variant']!)
    ).toBeGreaterThanOrEqual(4.5)
  })

  // GOU-4011: `text-medium-emphasis` and hints are `on-surface` at `medium-emphasis-opacity`, field labels at
  // `high-emphasis-opacity` times that.
  it.each(['nudger-v1', 'dark-v1'] as const)(
    'renders readable medium-emphasis text in %s',
    theme => {
      const { colors, variables } = createVuetify({
        theme: { themes: vuetifyThemes },
      }).theme.computedThemes.value[theme]!
      const opacity =
        Number(variables['high-emphasis-opacity']) *
        Number(variables['medium-emphasis-opacity'])
      const blend = (foreground: string, background: string): string =>
        `#${[1, 3, 5]
          .map(start => {
            const channel = (hex: string) =>
              Number.parseInt(hex.slice(start, start + 2), 16)
            return Math.round(
              opacity * channel(foreground) +
                (1 - opacity) * channel(background)
            )
              .toString(16)
              .padStart(2, '0')
          })
          .join('')}`

      ;[
        'surface-card',
        'surface-page',
        'surface-band',
        'surface-sunken',
      ].forEach(key => {
        expect(
          contrastRatio(
            blend(colors['on-surface']!, colors[key]!),
            colors[key]!
          ),
          key
        ).toBeGreaterThanOrEqual(4.5)
      })
    }
  )

  // The footer is surface-inverse with text-on-inverse text (TheMainFooter.vue, GOU-3962).
  it.each(['nudger', 'dark', 'nudger-v1', 'dark-v1'] as const)(
    'renders a readable footer in %s',
    theme => {
      const colors = vuetifyPalettes[theme]
      expect(
        contrastRatio(colors['text-on-inverse']!, colors['surface-inverse']!)
      ).toBeGreaterThanOrEqual(4.5)
    }
  )

  // GOU-3970: the chart colours were hard-coded, the same in light and dark.
  it('keeps the hard-coded chart colours while the flag is off', () => {
    CHART_COLOR_KEYS.forEach(key => {
      expect(vuetifyPalettes.nudger[key], key).toMatch(/^#[0-9A-F]{6}$/)
      expect(vuetifyPalettes.dark[key], key).toBe(vuetifyPalettes.nudger[key])
    })
    expect(vuetifyPalettes.nudger['chart-price-line']).toBe('#2563EB')
  })

  it.each(['nudger-v1', 'dark-v1'] as const)(
    'gives %s chart colours from its roles, a text role for labels',
    theme => {
      const colors = vuetifyPalettes[theme]
      CHART_COLOR_KEYS.forEach(key =>
        expect(colors[key], key).toMatch(/^#[0-9A-F]{6}$/)
      )
      expect(colors['chart-label']).toBe(colors['text-secondary'])
      expect(colors['chart-zoom-handle']).toBe(colors['surface-card'])
      expect(colors['chart-price-line']).toBe(colors['chart-series'])
      expect(colors['chart-neutral']).toBe(colors['border-control'])
      expect(
        contrastRatio(colors['chart-label']!, colors['surface-card']!)
      ).toBeGreaterThanOrEqual(4.5)
    }
  )

  it('removes the unused light palette', () => {
    expect(Object.keys(vuetifyPalettes)).not.toContain('light')
  })
})
