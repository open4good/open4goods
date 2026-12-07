import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { NuxtApp } from 'nuxt/app'

import plugin, { resolveInitialTheme } from '~/plugins/vuetify-theme'
import {
  resolveVuetifyThemeName,
  themePreferenceFromVuetifyName,
} from '~~/shared/constants/theme'

const cookie = vi.hoisted(() => ({ value: null as string | null }))
const runtimeConfig = vi.hoisted(() => ({
  public: { designV1Enabled: false as boolean },
}))
const prefersDark = vi.hoisted(() => ({ value: false }))

mockNuxtImport('useCookie', () => () => cookie)
mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig)
mockNuxtImport('defineNuxtPlugin', () => (definition: unknown) => definition)
vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  usePreferredDark: () => prefersDark,
}))

const runPlugin = () => {
  const name = ref('light')
  const themes = ref<Record<string, unknown>>({
    light: {},
    dark: {},
    'nudger-v1': {},
    'dark-v1': {},
  })
  const nuxtApp = {
    $vuetify: { theme: { global: { name }, themes } },
    vueApp: { config: { globalProperties: {} } },
    hooks: { hook: vi.fn() },
    payload: { state: {} },
  }
  ;(plugin as unknown as { setup: (app: NuxtApp) => void }).setup(
    nuxtApp as unknown as NuxtApp
  )
  return { name: name.value, themes: Object.keys(themes.value) }
}

describe('vuetify-theme plugin', () => {
  beforeEach(() => {
    cookie.value = null
    prefersDark.value = false
    runtimeConfig.public.designV1Enabled = false
  })

  // Server render: no system preference in the request, the cookie decides.
  it.each([
    [null, 'light'],
    ['light', 'light'],
    ['dark', 'dark'],
    ['unknown', 'light'],
  ])('resolves cookie %s to %s on the server', (value, expected) => {
    expect(resolveInitialTheme(value, undefined)).toBe(expected)
  })

  it('follows the system preference on the client without a cookie only', () => {
    expect(resolveInitialTheme(null, true)).toBe('dark')
    expect(resolveInitialTheme(null, false)).toBe('light')
    expect(resolveInitialTheme('light', true)).toBe('light')
  })

  it.each([
    [false, 'light', 'light'],
    [false, 'dark', 'dark'],
    [true, 'light', 'nudger-v1'],
    [true, 'dark', 'dark-v1'],
  ] as const)(
    'flag %s with preference %s renders the %s theme',
    (flag, preference, expected) => {
      expect(resolveVuetifyThemeName(preference, flag)).toBe(expected)
      expect(themePreferenceFromVuetifyName(expected)).toBe(preference)
    }
  )

  it.each([
    // flag, cookie, system dark, Vuetify theme
    [false, 'dark', false, 'dark'],
    [false, null, true, 'dark'],
    [false, null, false, 'light'],
    [true, 'dark', false, 'dark-v1'],
    [true, 'light', true, 'nudger-v1'],
    [true, null, true, 'dark-v1'],
    [true, null, false, 'nudger-v1'],
  ] as const)(
    'flag %s, cookie %s, system dark %s: %s',
    (flag, cookieValue, systemDark, expected) => {
      runtimeConfig.public.designV1Enabled = flag
      cookie.value = cookieValue
      prefersDark.value = systemDark

      expect(runPlugin().name).toBe(expected)
    }
  )

  it('drops the v1 themes from the render while the flag is off', () => {
    expect(runPlugin().themes).toEqual(['light', 'dark'])

    runtimeConfig.public.designV1Enabled = true
    expect(runPlugin().themes).toEqual([
      'light',
      'dark',
      'nudger-v1',
      'dark-v1',
    ])
  })
})
