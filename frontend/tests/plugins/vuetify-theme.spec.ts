import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { NuxtApp } from 'nuxt/app'

import plugin, {
  THEME_SOURCE_STORAGE_KEY,
  resolveSystemTheme,
} from '~/plugins/vuetify-theme'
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

const COOKIE_NAME = 'open4goods-preferred-theme'

const clearThemeCookie = () => {
  document.cookie = `${COOKIE_NAME}=; Path=/; Max-Age=0`
}

const readThemeCookie = () =>
  document.cookie
    .split('; ')
    .find(entry => entry.startsWith(`${COOKIE_NAME}=`))
    ?.split('=')[1] || null

const runPlugin = () => {
  const name = ref('light')
  const hooks: Record<string, () => void> = {}
  const themes = ref<Record<string, unknown>>({
    light: {},
    dark: {},
    'nudger-v1': {},
    'dark-v1': {},
  })
  const nuxtApp = {
    $vuetify: { theme: { global: { name }, themes } },
    vueApp: { config: { globalProperties: {} } },
    hooks: {
      hook: vi.fn(),
      hookOnce: vi.fn((hookName: string, callback: () => void) => {
        hooks[hookName] = callback
      }),
    },
    payload: { state: {} },
  }
  ;(plugin as unknown as { setup: (app: NuxtApp) => void }).setup(
    nuxtApp as unknown as NuxtApp
  )
  const rendered = name.value
  hooks['app:suspense:resolve']?.()
  return {
    rendered,
    name: name.value,
    themes: Object.keys(themes.value),
  }
}

describe('vuetify-theme plugin', () => {
  beforeEach(() => {
    cookie.value = null
    prefersDark.value = false
    runtimeConfig.public.designV1Enabled = false
    clearThemeCookie()
    window.localStorage.removeItem(THEME_SOURCE_STORAGE_KEY)
  })

  it.each([
    // cookie, cookie written from the system, system dark, theme after hydration
    [null, false, false, null],
    [null, false, true, 'dark'],
    ['light', false, true, null],
    ['dark', false, false, null],
    ['unknown', false, true, 'dark'],
    ['dark', true, false, 'light'],
    ['dark', true, true, null],
    ['light', true, true, 'dark'],
  ] as const)(
    'cookie %s (from system: %s), system dark %s: switches to %s',
    (cookieValue, fromSystem, systemDark, expected) => {
      expect(resolveSystemTheme(cookieValue, fromSystem, systemDark)).toBe(
        expected
      )
    }
  )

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

  // The client hydrates the theme the server rendered from the cookie, then switches the whole page.
  it.each([
    // flag, cookie, system dark, rendered theme, theme after hydration
    [false, 'dark', false, 'dark', 'dark'],
    [false, null, true, 'light', 'dark'],
    [false, null, false, 'light', 'light'],
    [true, 'dark', false, 'dark-v1', 'dark-v1'],
    [true, 'light', true, 'nudger-v1', 'nudger-v1'],
    [true, null, true, 'nudger-v1', 'dark-v1'],
    [true, null, false, 'nudger-v1', 'nudger-v1'],
  ] as const)(
    'flag %s, cookie %s, system dark %s: renders %s, then %s',
    (flag, cookieValue, systemDark, rendered, expected) => {
      runtimeConfig.public.designV1Enabled = flag
      cookie.value = cookieValue
      prefersDark.value = systemDark

      expect(runPlugin()).toMatchObject({ rendered, name: expected })
    }
  )

  it('stores the system theme it switched to, marked as coming from the system', () => {
    prefersDark.value = true

    runPlugin()

    expect(readThemeCookie()).toBe('dark')
    expect(window.localStorage.getItem(THEME_SOURCE_STORAGE_KEY)).toBe('system')
  })

  it('leaves the cookie alone when the rendered theme already matches', () => {
    cookie.value = 'light'
    prefersDark.value = true

    runPlugin()

    expect(readThemeCookie()).toBeNull()
    expect(window.localStorage.getItem(THEME_SOURCE_STORAGE_KEY)).toBeNull()
  })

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
