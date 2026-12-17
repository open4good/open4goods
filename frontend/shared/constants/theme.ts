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

export type VuetifyThemeDefinition = {
  dark?: boolean
  colors?: Record<string, unknown>
  variables?: Record<string, unknown>
}

// With the flag on, `light` and `dark` are never rendered, but Vuetify writes them into each page and builds
// `nudger-v1` and `dark-v1` on top of them: their colours and variables are merged into the v1 themes, then
// they are dropped (GOU-4319, the symmetric of GOU-3879). Idempotent: once dropped, nothing left to merge.
export const mergeCurrentThemesIntoDesignV1 = (
  themes: Record<string, VuetifyThemeDefinition | undefined>
) => {
  THEME_NAMES.forEach(name => {
    const base = themes[name]
    const designV1Name = DESIGN_V1_THEME_NAMES[name]
    const designV1 = themes[designV1Name]

    if (!base || !designV1) {
      return
    }

    themes[designV1Name] = {
      ...base,
      ...designV1,
      colors: { ...base.colors, ...designV1.colors },
      variables: { ...base.variables, ...designV1.variables },
    }
    Reflect.deleteProperty(themes, name)
  })
}

// `useState` key of the Vuetify theme the server rendered the page in, kept in the payload with the HTML.
export const RENDERED_THEME_STATE_KEY = 'renderedVuetifyTheme'
