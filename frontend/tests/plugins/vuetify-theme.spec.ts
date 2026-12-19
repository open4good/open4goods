import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { NuxtApp } from 'nuxt/app'
import { createVuetify } from 'vuetify'

import plugin, {
  THEME_SOURCE_STORAGE_KEY,
  resolveSystemTheme,
} from '~/plugins/vuetify-theme'
import { vuetifyThemes } from '~~/config/theme/palettes'
import v1ThemesBefore from './fixtures/vuetify-v1-themes.json'
import {
  DESIGN_V1_THEME_NAMES,
  themePreferenceFromVuetifyName,
} from '~~/shared/constants/theme'

const cookie = vi.hoisted(() => ({ value: null as string | null }))
const prefersDark = vi.hoisted(() => ({ value: false }))

mockNuxtImport('useCookie', () => () => cookie)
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

const runPlugin = (
  vuetify: unknown = {
    theme: {
      global: { name: ref('light') },
      themes: ref<Record<string, unknown>>({
        light: {},
        dark: {},
        'nudger-v1': {},
        'dark-v1': {},
      }),
    },
  }
) => {
  const {
    global: { name },
    themes,
  } = (
    vuetify as {
      theme: {
        global: { name: { value: string } }
        themes: { value: Record<string, unknown> }
      }
    }
  ).theme
  const hooks: Record<string, () => void> = {}
  const nuxtApp = {
    $vuetify: vuetify,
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
    ['light', 'nudger-v1'],
    ['dark', 'dark-v1'],
  ] as const)('preference %s renders the %s theme', (preference, expected) => {
    expect(DESIGN_V1_THEME_NAMES[preference]).toBe(expected)
    expect(themePreferenceFromVuetifyName(expected)).toBe(preference)
  })

  // The client hydrates the theme the server rendered from the cookie, then switches the whole page.
  it.each([
    // cookie, system dark, rendered theme, theme after hydration
    ['dark', false, 'dark-v1', 'dark-v1'],
    ['light', true, 'nudger-v1', 'nudger-v1'],
    [null, true, 'nudger-v1', 'dark-v1'],
    [null, false, 'nudger-v1', 'nudger-v1'],
  ] as const)(
    'cookie %s, system dark %s: renders %s, then %s',
    (cookieValue, systemDark, rendered, expected) => {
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

  it('drops the light and dark themes of Vuetify', () => {
    expect(runPlugin().themes).toEqual(['nudger-v1', 'dark-v1'])
  })

  // GOU-4319, GOU-4552: Vuetify registers its own `light` and `dark` themes next to the configured ones. They are
  // dropped, so that the theme sheet only carries the two themes the visitor can get, with the same values.
  it('serves only the v1 themes, with unchanged colours and variables', () => {
    const createThemeInstance = () =>
      createVuetify({
        theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
      }).theme as unknown as {
        computedThemes: { value: Record<string, unknown> }
        styles: { value: string }
      }
    const before = createThemeInstance()
    const after = createThemeInstance()
    prefersDark.value = true

    expect(runPlugin({ theme: after })).toMatchObject({
      rendered: 'nudger-v1',
      name: 'dark-v1',
      themes: ['nudger-v1', 'dark-v1'],
    })
    expect(after.computedThemes.value).toEqual({
      'nudger-v1': before.computedThemes.value['nudger-v1'],
      'dark-v1': before.computedThemes.value['dark-v1'],
    })

    const themeBlocks = (styles: string) =>
      [...styles.matchAll(/\.v-theme--([\w-]+) \{/g)].map(match => match[1])
    expect(themeBlocks(before.styles.value)).toEqual([
      'light',
      'dark',
      'nudger-v1',
      'dark-v1',
    ])
    expect(themeBlocks(after.styles.value)).toEqual(['nudger-v1', 'dark-v1'])

    // Every colour class is still generated.
    const colourClasses = (styles: string) =>
      [...styles.matchAll(/^\s*\.((?:bg|text|border|on)-[\w-]+) \{/gm)]
        .map(match => match[1])
        .sort()
    expect(colourClasses(after.styles.value)).toEqual(
      colourClasses(before.styles.value)
    )
  })

  // GOU-4552: `nudger-v1` and `dark-v1` as Vuetify resolved them on main (ec04b5820e), before `light` and `dark`
  // were removed: every colour, `on-*` key and variable, the same with the plugin run or not. The key order of
  // `nudger-v1`, which holds every key, is the order of the colour classes of the theme sheet, where the later of
  // two classes of the same layer wins: it is kept too.
  it('resolves the v1 themes exactly as before the removal of light and dark', () => {
    const createThemeInstance = () =>
      createVuetify({
        theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
      }).theme as unknown as {
        computedThemes: { value: Record<string, { colors: object }> }
      }
    const served = createThemeInstance()
    const unserved = createThemeInstance()

    expect(runPlugin({ theme: served }).themes).toEqual([
      'nudger-v1',
      'dark-v1',
    ])
    expect(served.computedThemes.value).toStrictEqual(v1ThemesBefore)
    expect(
      Object.keys(served.computedThemes.value['nudger-v1']!.colors)
    ).toEqual(Object.keys(v1ThemesBefore['nudger-v1'].colors))
    expect({
      'nudger-v1': unserved.computedThemes.value['nudger-v1'],
      'dark-v1': unserved.computedThemes.value['dark-v1'],
    }).toStrictEqual(v1ThemesBefore)
  })
})
