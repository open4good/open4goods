import type { NuxtApp } from 'nuxt/app'

import { usePreferredDark } from '@vueuse/core'

import type { Ref } from 'vue'

import {
  BROWSER_THEME_COLORS,
  DESIGN_V1_THEME_NAMES,
  dropVuetifyDefaultThemes,
  RENDERED_THEME_STATE_KEY,
  THEME_NAMES,
  THEME_PREFERENCE_KEY,
  resolveThemeName,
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

// The server only sees the cookie: writing it makes the next pages render in this theme.
const storeTheme = (value: ThemeName, source: 'system' | 'visitor') => {
  const secure = window.location.protocol === 'https:' ? '; Secure' : ''
  document.cookie = `${THEME_PREFERENCE_KEY}=${value}; Path=/; Max-Age=${COOKIE_MAX_AGE_SECONDS}; SameSite=Lax${secure}`

  try {
    if (source === 'system') {
      window.localStorage.setItem(THEME_SOURCE_STORAGE_KEY, SYSTEM_SOURCE)
    } else {
      window.localStorage.removeItem(THEME_SOURCE_STORAGE_KEY)
    }
  } catch {
    // Storage blocked: the cookie stays, it is then read as the visitor's choice.
  }
}

const themePlugin = defineNuxtPlugin({
  name: 'open4goods:vuetify-theme',
  enforce: 'pre',
  setup(nuxt) {
    const nuxtApp = nuxt as NuxtApp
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
    useState<VuetifyThemeName>(
      RENDERED_THEME_STATE_KEY,
      () => DESIGN_V1_THEME_NAMES[themeName]
    )

    const syncTheme = () => {
      const themes = resolveVuetifyInstance(nuxtApp)?.theme?.themes?.value

      if (themes) {
        dropVuetifyDefaultThemes(themes)
      }

      applyVuetifyTheme(nuxtApp, DESIGN_V1_THEME_NAMES[themeName])
    }

    // Ensure the preferred theme is already set before Vue renders on the server.
    syncTheme()

    nuxtApp.hooks.hook('app:created', syncTheme)
    nuxtApp.hooks.hook('app:mounted', syncTheme)

    // Always two tags, so that hydration updates them in place. A page rendered without a dark cookie is shared by
    // the edge cache: its HTML leaves the colour to the system. Once hydrated, both take the displayed theme, even
    // against the system (GOU-5114).
    const displayedTheme = ref<ThemeName | null>(
      themeName === 'dark' ? 'dark' : null
    )
    useHead({
      meta: () =>
        THEME_NAMES.map(scheme => ({
          name: 'theme-color',
          content: BROWSER_THEME_COLORS[displayedTheme.value ?? scheme],
          media: `(prefers-color-scheme: ${scheme})`,
        })),
    })

    let hydrated = false
    let visitorChoice: ThemeName | null = null

    const showTheme = (value: ThemeName) => {
      themeName = value
      displayedTheme.value = value
      syncTheme()
    }

    // The visitor's choice, kept a year and no longer tied to the system. Before the end of hydration it is only
    // stored: `app:suspense:resolve` below shows it, in place of the system theme.
    const chooseTheme = (value: ThemeName) => {
      visitorChoice = value
      storeTheme(value, 'visitor')

      if (hydrated) {
        showTheme(value)
      }
    }

    if (import.meta.client) {
      const systemTheme = resolveSystemTheme(
        storedPreference.value,
        readThemeSource() === SYSTEM_SOURCE,
        usePreferredDark().value
      )

      // Once hydrated, the whole page re-renders in the chosen or system theme, root class included.
      nuxtApp.hooks.hookOnce('app:suspense:resolve', () => {
        hydrated = true
        showTheme(visitorChoice ?? systemTheme ?? themeName)

        if (systemTheme && !visitorChoice) {
          storeTheme(systemTheme, 'system')
        }
      })
    }

    if (import.meta.server) {
      nuxtApp.payload.state.preferredTheme = themeName
    }

    return { provide: { chooseTheme } }
  },
})

export default themePlugin
