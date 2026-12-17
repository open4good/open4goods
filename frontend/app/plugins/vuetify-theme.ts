import type { NuxtApp } from 'nuxt/app'

import { usePreferredDark } from '@vueuse/core'

import type { Ref } from 'vue'

import {
  DESIGN_V1_THEME_NAMES,
  mergeCurrentThemesIntoDesignV1,
  RENDERED_THEME_STATE_KEY,
  THEME_NAMES,
  THEME_PREFERENCE_KEY,
  resolveThemeName,
  resolveVuetifyThemeName,
  type ThemeName,
  type VuetifyThemeDefinition,
  type VuetifyThemeName,
} from '~~/shared/constants/theme'

type VuetifyThemeBridge = {
  theme?: {
    global?: {
      name?: Ref<VuetifyThemeName>
    }
    themes?: Ref<Record<string, VuetifyThemeDefinition | undefined>>
  }
}

const resolveVuetifyInstance = (
  nuxtApp: NuxtApp
): VuetifyThemeBridge | undefined => {
  const direct = nuxtApp.$vuetify as unknown as VuetifyThemeBridge | undefined

  if (direct?.theme?.global?.name) {
    return direct
  }

  const fromGlobals = nuxtApp.vueApp.config.globalProperties
    .$vuetify as unknown as VuetifyThemeBridge | undefined

  if (fromGlobals?.theme?.global?.name) {
    return fromGlobals
  }

  return undefined
}

const applyVuetifyTheme = (nuxtApp: NuxtApp, value: VuetifyThemeName) => {
  const vuetify = resolveVuetifyInstance(nuxtApp)
  const globalThemeName = vuetify?.theme?.global?.name

  if (globalThemeName && globalThemeName.value !== value) {
    globalThemeName.value = value
  }
}

// Vuetify writes the CSS variables of every registered theme into each page: with the flag off, the v1
// themes are dropped so that the rendered HTML stays as before (GOU-3879).
const dropDesignV1Themes = (themes: Record<string, unknown>) => {
  Object.values(DESIGN_V1_THEME_NAMES).forEach(name =>
    Reflect.deleteProperty(themes, name)
  )
}

// The cookie was written by this plugin from the system preference, not chosen by the visitor: it
// keeps following the system (GOU-3961).
export const THEME_SOURCE_STORAGE_KEY = 'open4goods-preferred-theme-source'
const SYSTEM_SOURCE = 'system'
const COOKIE_MAX_AGE_SECONDS = 365 * 24 * 60 * 60

/**
 * Theme to switch to once the page is hydrated, or `null` to keep the rendered one. Without a valid
 * cookie, or with a cookie written from the system preference, the system preference wins.
 */
export const resolveSystemTheme = (
  cookieValue: string | null | undefined,
  cookieFromSystem: boolean,
  prefersDark: boolean
): ThemeName | null => {
  const hasChoice = (
    THEME_NAMES as readonly (string | null | undefined)[]
  ).includes(cookieValue)

  if (hasChoice && !cookieFromSystem) {
    return null
  }

  const systemTheme: ThemeName = prefersDark ? 'dark' : 'light'
  return systemTheme === resolveThemeName(cookieValue) ? null : systemTheme
}

const readThemeSource = () => {
  try {
    return window.localStorage.getItem(THEME_SOURCE_STORAGE_KEY)
  } catch {
    return null
  }
}

// The server only sees the cookie: writing it makes the next pages render in the system theme.
const storeSystemTheme = (value: ThemeName) => {
  const secure = window.location.protocol === 'https:' ? '; Secure' : ''
  document.cookie = `${THEME_PREFERENCE_KEY}=${value}; Path=/; Max-Age=${COOKIE_MAX_AGE_SECONDS}; SameSite=Lax${secure}`

  try {
    window.localStorage.setItem(THEME_SOURCE_STORAGE_KEY, SYSTEM_SOURCE)
  } catch {
    // Storage blocked: the cookie stays, it is then read as the visitor's choice.
  }
}

const themePlugin = defineNuxtPlugin({
  name: 'open4goods:vuetify-theme',
  enforce: 'pre',
  setup(nuxt) {
    const nuxtApp = nuxt as NuxtApp
    const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true
    const storedPreference = useCookie<string | null>(THEME_PREFERENCE_KEY, {
      sameSite: 'lax',
      path: '/',
      watch: false,
    })

    // Server and client start from the cookie: the client hydrates the HTML the server rendered (or
    // the edge cached, light for every visitor without a dark cookie). Switching before hydration left
    // the class of `.v-application` in the rendered theme while the rest followed the new one (GOU-3961).
    let themeName = resolveThemeName(storedPreference.value)
    // Kept in the payload: a section hydrated late hydrates in it, then follows the page theme
    // (`defineLazyHydratedComponent`, GOU-4086).
    useState<VuetifyThemeName>(RENDERED_THEME_STATE_KEY, () =>
      resolveVuetifyThemeName(themeName, designV1Enabled)
    )

    const syncTheme = () => {
      const themes = resolveVuetifyInstance(nuxtApp)?.theme?.themes?.value

      if (themes) {
        if (designV1Enabled) {
          mergeCurrentThemesIntoDesignV1(themes)
        } else {
          dropDesignV1Themes(themes)
        }
      }

      applyVuetifyTheme(
        nuxtApp,
        resolveVuetifyThemeName(themeName, designV1Enabled)
      )
    }

    // Ensure the preferred theme is already set before Vue renders on the server.
    syncTheme()

    nuxtApp.hooks.hook('app:created', syncTheme)
    nuxtApp.hooks.hook('app:mounted', syncTheme)

    if (import.meta.client) {
      const systemTheme = resolveSystemTheme(
        storedPreference.value,
        readThemeSource() === SYSTEM_SOURCE,
        usePreferredDark().value
      )

      if (systemTheme) {
        // Once hydrated, the whole page re-renders in the system theme, root class included.
        nuxtApp.hooks.hookOnce('app:suspense:resolve', () => {
          themeName = systemTheme
          syncTheme()
          storeSystemTheme(systemTheme)
        })
      }
    }

    if (import.meta.server) {
      nuxtApp.payload.state.preferredTheme = themeName
    }
  },
})

export default themePlugin
