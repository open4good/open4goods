export const THEME_NAMES = ['light', 'dark'] as const

export type ThemeName = (typeof THEME_NAMES)[number]

export const THEME_PREFERENCE_KEY = 'open4goods-preferred-theme'

// Vuetify themes of the DA v1 (docs/design/couleurs.md), the only ones since GOU-4552: the preference `light` or
// `dark` (cookie or system) renders `nudger-v1` or `dark-v1`. The cookie keeps storing the preference.
export const DESIGN_V1_THEME_NAMES = {
  light: 'nudger-v1',
  dark: 'dark-v1',
} as const satisfies Record<ThemeName, string>

export type VuetifyThemeName = (typeof DESIGN_V1_THEME_NAMES)[ThemeName]

// Browser UI colour (`theme-color`) of each preference: `action.bg` in light, `surface.header` in dark
// (config/theme/palettes.ts, checked by tests/plugins/vuetify-theme.spec.ts).
export const BROWSER_THEME_COLORS = {
  light: '#00DE9F',
  dark: '#16232A',
} as const satisfies Record<ThemeName, string>

export const resolveThemeName = (
  value: string | null | undefined,
  fallback: ThemeName = 'light'
): ThemeName => {
  if (value && (THEME_NAMES as readonly string[]).includes(value)) {
    return value as ThemeName
  }

  return fallback
}

// Preference (`light` or `dark`) behind a Vuetify theme name.
export const themePreferenceFromVuetifyName = (
  value: string | null | undefined,
  fallback: ThemeName = 'light'
): ThemeName =>
  value === DESIGN_V1_THEME_NAMES.dark
    ? 'dark'
    : value === DESIGN_V1_THEME_NAMES.light
      ? 'light'
      : resolveThemeName(value, fallback)

export type VuetifyThemeDefinition = {
  dark?: boolean
  colors?: Record<string, unknown>
  variables?: Record<string, unknown>
}

// Vuetify always registers its own `light` and `dark` themes next to the configured ones and writes the variables
// of every theme into each page. `nudger-v1` and `dark-v1` carry every key Vuetify resolves
// (config/theme/palettes.ts): the two are dropped, so that the theme sheet only holds the themes a visitor can get
// (GOU-4319, GOU-4552). Idempotent.
const VUETIFY_DEFAULT_THEME_NAMES = ['light', 'dark'] as const

export const dropVuetifyDefaultThemes = (themes: Record<string, unknown>) => {
  VUETIFY_DEFAULT_THEME_NAMES.forEach(name =>
    Reflect.deleteProperty(themes, name)
  )
}

// `useState` key of the Vuetify theme the server rendered the page in, kept in the payload with the HTML.
export const RENDERED_THEME_STATE_KEY = 'renderedVuetifyTheme'
