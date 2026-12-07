import type { NuxtApp } from 'nuxt/app'

import { usePreferredDark } from '@vueuse/core'

import type { Ref } from 'vue'

import {
  DESIGN_V1_THEME_NAMES,
  THEME_PREFERENCE_KEY,
  resolveThemeName,
  resolveVuetifyThemeName,
  type ThemeName,
  type VuetifyThemeName,
} from '~~/shared/constants/theme'

type VuetifyThemeBridge = {
  theme?: {
    global?: {
      name?: Ref<VuetifyThemeName>
    }
    themes?: Ref<Record<string, unknown>>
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
const dropDesignV1Themes = (nuxtApp: NuxtApp) => {
  const themes = resolveVuetifyInstance(nuxtApp)?.theme?.themes?.value

  if (!themes) {
    return
  }

  Object.values(DESIGN_V1_THEME_NAMES).forEach(name =>
    Reflect.deleteProperty(themes, name)
  )
}

// Server: the cookie only (no colour scheme in the request). Client: the system preference when no cookie.
export const resolveInitialTheme = (
  cookieValue: string | null | undefined,
  prefersDark: boolean | undefined
): ThemeName => {
  if (!cookieValue && prefersDark !== undefined) {
    return prefersDark ? 'dark' : 'light'
  }

  return resolveThemeName(cookieValue)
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

    const isClient = typeof window !== 'undefined'
    const themeName = resolveInitialTheme(
      storedPreference.value,
      !storedPreference.value && isClient ? usePreferredDark().value : undefined
    )

    const syncTheme = () => {
      if (!designV1Enabled) {
        dropDesignV1Themes(nuxtApp)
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

    if (!storedPreference.value && isClient) {
      storedPreference.value = themeName
    }

    if (import.meta.server) {
      nuxtApp.payload.state.preferredTheme = themeName
    }
  },
})

export default themePlugin
