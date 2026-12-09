export const THEME_NAMES = ['light', 'dark'] as const

export type ThemeName = (typeof THEME_NAMES)[number]

export const THEME_PREFERENCE_KEY = 'open4goods-preferred-theme'

// Vuetify themes of the DA v1 (docs/design/couleurs.md), used instead of `light` and `dark` when
// runtimeConfig.public.designV1Enabled is on. The cookie keeps storing the preference (`light` or `dark`).
export const DESIGN_V1_THEME_NAMES = {
  light: 'nudger-v1',
  dark: 'dark-v1',
} as const satisfies Record<ThemeName, string>

export type VuetifyThemeName =
  ThemeName | (typeof DESIGN_V1_THEME_NAMES)[ThemeName]

export const resolveThemeName = (
  value: string | null | undefined,
  fallback: ThemeName = 'light'
): ThemeName => {
  if (value && (THEME_NAMES as readonly string[]).includes(value)) {
    return value as ThemeName
  }

  return fallback
}

export const resolveVuetifyThemeName = (
  preference: ThemeName,
  designV1Enabled: boolean
): VuetifyThemeName =>
  designV1Enabled ? DESIGN_V1_THEME_NAMES[preference] : preference

// Preference (`light` or `dark`) behind a Vuetify theme name, v1 names included.
export const themePreferenceFromVuetifyName = (
  value: string | null | undefined,
  fallback: ThemeName = 'light'
): ThemeName =>
  value === DESIGN_V1_THEME_NAMES.dark
    ? 'dark'
    : value === DESIGN_V1_THEME_NAMES.light
      ? 'light'
      : resolveThemeName(value, fallback)

// `useState` key of the Vuetify theme the server rendered the page in, kept in the payload with the HTML.
export const RENDERED_THEME_STATE_KEY = 'renderedVuetifyTheme'
