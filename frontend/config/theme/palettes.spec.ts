import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

import { roleColorKey, vuetifyPalettes } from './palettes'

// Read from disk: the test checks the themes against the source of truth, not against the import.
const designRoles = JSON.parse(
  readFileSync(
    resolve(process.cwd(), '../docs/design/outils/couleurs-roles.json'),
    'utf8'
  )
) as { themes: Record<string, Record<string, string>> }

const roles = Object.keys(designRoles.themes.clair!)

describe('DA v1 theme roles', () => {
  it('covers the 38 roles of couleurs-roles.json', () => {
    expect(roles).toHaveLength(38)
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

  it('renders the old keys with v1 values under the v1 themes', () => {
    const v1Light = vuetifyPalettes['nudger-v1']
    const v1Dark = vuetifyPalettes['dark-v1']

    Object.keys(vuetifyPalettes.nudger)
      .filter(key => !['on-secondary', 'on-accent'].includes(key))
      .forEach(key => expect(v1Light, key).toHaveProperty(key))
    expect(v1Light['text-neutral-soft']).toBe('#576B73')
    expect(v1Light.background).toBe('#F4F4F4')
    expect(v1Dark['surface-default']).toBe('#0F1A1F')
    expect(v1Dark.surface).toBe('#16232A')
    expect(v1Dark.primary).toBe('#00DE9F')
    expect(v1Light['energy-class-a']).toBe(
      vuetifyPalettes.nudger['energy-class-a']
    )
  })

  it('removes the unused light palette', () => {
    expect(Object.keys(vuetifyPalettes)).not.toContain('light')
  })
})
