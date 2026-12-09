import designRoles from '../../../docs/design/outils/couleurs-roles.json'

export type ThemeColors = Record<string, string>

// Palettes in production today. Their keys are read by the components through `--v-theme-<key>`.
const legacyPalettes: Record<'dark' | 'nudger', ThemeColors> = {
  dark: {
    primary: '#90CAF9',
    secondary: '#EEEEEE',
    accent: '#82B1FF',
    error: '#FF867C',
    info: '#64B5F6',
    success: '#81C784',
    warning: '#FFD54F',
    red: '#EF9A9A',
    green: '#81C784',
    'hero-gradient-start': '#1E3A8A',
    'hero-gradient-mid': '#1D4ED8',
    'hero-gradient-end': '#166534',
    'hero-overlay-strong': '#FFFFFF',
    'hero-overlay-soft': '#FFFFFF',
    'hero-pill-on-dark': '#FFFFFF',
    'surface-default': '#0F172A',
    'surface-muted': '#111827',
    'surface-alt': '#1E293B',
    'surface-glass': '#1E293B',
    'surface-glass-strong': '#111827',
    'surface-primary-050': '#0B1220',
    'surface-primary-080': '#13213B',
    'surface-primary-100': '#1B2A44',
    'surface-primary-120': '#22304C',
    'surface-ice-050': '#152238',
    'surface-ice-100': '#0F172A',
    'surface-muted-contrast': '#1F2937',
    'border-primary-strong': '#1E40AF',
    'shadow-primary-600': '#3B82F6',
    'text-neutral-strong': '#F8FAFC',
    'text-neutral-secondary': '#CBD5F5',
    'text-neutral-soft': '#94A3B8',
    'text-on-accent': '#E2E8F0',
    'accent-primary-highlight': '#38BDF8',
    'accent-supporting': '#22C55E',
    'impact-score-active': '#22C55E',
    'impact-score-inactive': '#475569',
    // Product page verdict tones (GOU fiche v3): tinted fill + text that passes 4.5:1.
    'impact-tone-high-bg': '#053321',
    'impact-tone-high-text': '#75E0A7',
    'impact-tone-mid-bg': '#4E1D09',
    'impact-tone-mid-text': '#FDB022',
    'impact-tone-low-bg': '#55160C',
    'impact-tone-low-text': '#FDA29B',
    'impact-tone-unrated-bg': '#1F2937',
    'impact-tone-unrated-text': '#CBD5E1',
    // EU energy label arrows (Regulation (EU) 2017/1369 scale colours).
    'energy-class-a': '#00A651',
    'energy-class-b': '#50B848',
    'energy-class-c': '#BFD730',
    'energy-class-d': '#FFF200',
    'energy-class-e': '#FDB913',
    'energy-class-f': '#F37021',
    'energy-class-g': '#ED1C24',
    'chart-range-bar': '#60A5FA',
    'surface-callout-start': '#1E293B',
    'surface-callout-end': '#0F172A',
    'accent-callout': '#1E3A8A',
    // Brand accents kept in dark mode (/versions, GOU-3480) instead of the Material blue.
    'brand-gradient-start': '#00DE9F',
    'brand-gradient-mid': '#00A1C2',
    'brand-gradient-end': '#0088D6',
    'link-on-surface': '#7FEFD0',
    'link-underline': '#00DE9F',
    'brand-ink': '#004A63',
    // Hard-coded slate of the product page shadows and dark veils, same in both themes (GOU-3968): only read
    // as the fallback of `--shadow-*` and under the current themes, the v1 themes take their roles.
    'legacy-slate': '#0F172A',
    'legacy-gray-ink': '#101828',
  },
  nudger: {
    primary: '#00DE9F',
    secondary: '#00A1C2',
    accent: '#FF8479',
    error: '#FF8479',
    info: '#0088D6',
    success: '#5BDB3B',
    warning: '#FFCD90',
    red: '#FF8479',
    green: '#5BDB3B',
    'hero-gradient-start': '#00DE9F',
    'hero-gradient-mid': '#00A1C2',
    'hero-gradient-end': '#0088D6',
    'hero-overlay-strong': '#FFFFFF',
    'hero-overlay-soft': '#FFFFFF',
    'hero-pill-on-dark': '#FFFFFF',
    'surface-default': '#F4F4F4',
    'surface-muted': '#F4F4F4',
    'surface-alt': '#FFFFFF',
    'surface-glass': '#FFFFFF',
    'surface-glass-strong': '#FFFFFF',
    'surface-primary-050': '#F4F4F4',
    'surface-primary-080': '#F4F4F4',
    'surface-primary-100': '#F4F4F4',
    'surface-primary-120': '#F4F4F4',
    'surface-ice-050': '#F4F4F4',
    'surface-ice-100': '#F4F4F4',
    'surface-muted-contrast': '#F4F4F4',
    'border-primary-strong': '#00A1C2',
    'shadow-primary-600': '#00A1C2',
    'text-neutral-strong': '#004A63',
    'text-neutral-secondary': '#004A63',
    'text-neutral-soft': '#004A63',
    'text-on-accent': '#FFFFFF',
    'accent-primary-highlight': '#00A1C2',
    'accent-supporting': '#00DE9F',
    'impact-score-active': '#00DE9F',
    'impact-score-inactive': '#A7D1C8',
    // Product page verdict tones (GOU fiche v3): tinted fill + text that passes 4.5:1.
    'impact-tone-high-bg': '#DCFAE6',
    'impact-tone-high-text': '#085D3A',
    'impact-tone-mid-bg': '#FFEAD5',
    'impact-tone-mid-text': '#93370D',
    'impact-tone-low-bg': '#FEE4E2',
    'impact-tone-low-text': '#912018',
    'impact-tone-unrated-bg': '#F2F4F7',
    'impact-tone-unrated-text': '#344054',
    // EU energy label arrows (Regulation (EU) 2017/1369 scale colours).
    'energy-class-a': '#00A651',
    'energy-class-b': '#50B848',
    'energy-class-c': '#BFD730',
    'energy-class-d': '#FFF200',
    'energy-class-e': '#FDB913',
    'energy-class-f': '#F37021',
    'energy-class-g': '#ED1C24',
    'chart-range-bar': '#00A1C2',
    'surface-callout-start': '#F4F4F4',
    'surface-callout-end': '#F4F4F4',
    'accent-callout': '#00A1C2',
    'brand-gradient-start': '#00DE9F',
    'brand-gradient-mid': '#00A1C2',
    'brand-gradient-end': '#0088D6',
    'link-on-surface': '#004A63',
    'link-underline': '#00A1C2',
    'brand-ink': '#004A63',
    'on-primary': '#004A63',
    'on-secondary': '#FFFFFF',
    'on-accent': '#004A63',
    'legacy-slate': '#0F172A',
    'legacy-gray-ink': '#101828',
  },
}

// DA v1 (docs/design/couleurs.md): 50 colour roles, one source of truth, couleurs-roles.json. `nudger-v1` and
// `dark-v1` become Vuetify themes behind runtimeConfig.public.designV1Enabled (GOU-3879).
// Vuetify key of a role: dots become dashes (`surface.page` → `--v-theme-surface-page`).
type DesignRole = keyof typeof designRoles.themes.clair

export const DESIGN_ROLES = Object.keys(
  designRoles.themes.clair
) as DesignRole[]

export const roleColorKey = (role: string): string => role.replaceAll('.', '-')

const toRoleColors = (roles: Record<DesignRole, string>): ThemeColors =>
  Object.fromEntries(
    DESIGN_ROLES.map(role => [roleColorKey(role), roles[role]])
  )

// Old key → new role (couleurs.md § 5). v1 themes give each old key the value of its role, so a component
// not migrated yet already renders v1; keys absent here (energy classes, charts, unrated note, brand
// gradient, link underline) keep their current value. `on-secondary` and `on-accent` are set by buildV1Palette.
const LEGACY_KEY_ROLES: Record<string, DesignRole> = {
  primary: 'action.bg',
  secondary: 'gradient.end',
  accent: 'state.error.text',
  error: 'state.error.text',
  red: 'state.error.text',
  info: 'state.info.text',
  success: 'state.success.text',
  green: 'state.success.text',
  warning: 'state.warning.text',
  'hero-gradient-start': 'gradient.start',
  'hero-gradient-mid': 'gradient.end',
  'hero-gradient-end': 'gradient.end',
  'hero-overlay-strong': 'text.on-gradient',
  'hero-overlay-soft': 'text.on-gradient',
  'hero-pill-on-dark': 'text.on-gradient',
  'surface-default': 'surface.page',
  'surface-muted': 'surface.page',
  'surface-muted-contrast': 'surface.page',
  'surface-ice-050': 'surface.page',
  'surface-ice-100': 'surface.page',
  'surface-primary-050': 'surface.band',
  'surface-primary-080': 'surface.band',
  'surface-primary-100': 'surface.band',
  'surface-primary-120': 'surface.band',
  'surface-callout-start': 'surface.band',
  'surface-callout-end': 'surface.band',
  'surface-alt': 'surface.card',
  'surface-glass': 'surface.card',
  'surface-glass-strong': 'surface.raised',
  'border-primary-strong': 'border.subtle',
  'text-neutral-strong': 'text.primary',
  'text-neutral-secondary': 'text.secondary',
  'text-neutral-soft': 'text.tertiary',
  'text-on-accent': 'text.on-action',
  'accent-primary-highlight': 'text.link',
  'accent-callout': 'text.link',
  'accent-supporting': 'text.accent',
  'link-on-surface': 'text.link',
  'brand-ink': 'text.on-action',
  'on-primary': 'text.on-action',
  'impact-tone-high-bg': 'score.high.bg',
  'impact-tone-high-text': 'score.high.text',
  'impact-tone-mid-bg': 'score.mid.bg',
  'impact-tone-mid-text': 'score.mid.text',
  'impact-tone-low-bg': 'score.low.bg',
  'impact-tone-low-text': 'score.low.text',
}

// The note pastille roles (note-et-score.md § 5) have no current equivalent and nothing renders them yet
// (choice 14 lifts the freeze of the score block): the current themes take their v1 value as overrides.
type ScoreDotRole = Extract<DesignRole, `score.dot.${string}`>
type LegacyRole = Exclude<DesignRole, ScoreDotRole>

const scoreDotColors = (roles: Record<DesignRole, string>) =>
  Object.fromEntries(
    DESIGN_ROLES.filter(role => role.startsWith('score.dot.')).map(role => [
      role,
      roles[role],
    ])
  ) as Record<ScoreDotRole, string>

// New role → old key whose value it takes in the current themes: a component moved from a hard-coded value
// or an old key to a role renders the same while the flag is off.
const LEGACY_ROLE_SOURCES: Record<LegacyRole, string> = {
  'surface.inverse': 'surface-default',
  'text.on-inverse': 'hero-overlay-strong',
  'surface.page': 'surface-default',
  'surface.card': 'surface-alt',
  'surface.raised': 'surface-glass-strong',
  'surface.band': 'surface-primary-050',
  'surface.sunken': 'surface-muted',
  'surface.header': 'surface-alt',
  'text.primary': 'text-neutral-strong',
  'text.secondary': 'text-neutral-secondary',
  'text.tertiary': 'text-neutral-soft',
  'text.accent': 'accent-supporting',
  'text.link': 'link-on-surface',
  'text.link-visited': 'link-on-surface',
  'text.on-action': 'brand-ink',
  'text.on-gradient': 'hero-overlay-strong',
  'action.bg': 'primary',
  'action.bg-hover': 'primary',
  'action.secondary': 'primary',
  'border.subtle': 'border-primary-strong',
  'border.control': 'border-primary-strong',
  'focus.ring': 'info',
  'gradient.start': 'hero-gradient-start',
  'gradient.end': 'hero-gradient-mid',
  'state.success.bg': 'success',
  'state.success.text': 'success',
  'state.warning.bg': 'warning',
  'state.warning.text': 'warning',
  'state.error.bg': 'error',
  'state.error.text': 'error',
  'state.info.bg': 'info',
  'state.info.text': 'info',
  'score.high.bg': 'impact-tone-high-bg',
  'score.high.text': 'impact-tone-high-text',
  'score.mid.bg': 'impact-tone-mid-bg',
  'score.mid.text': 'impact-tone-mid-text',
  'score.low.bg': 'impact-tone-low-bg',
  'score.low.text': 'impact-tone-low-text',
  'chart.series': 'chart-price-line',
  'chart.good': 'chart-score-good',
  'chart.bad': 'chart-score-bad',
  'chart.event-1': 'chart-event-1',
  'chart.event-2': 'chart-event-2',
  'chart.event-3': 'chart-event-3',
  'chart.event-4': 'chart-event-4',
}

const withLegacyRoles = (
  palette: ThemeColors,
  overrides: Partial<Record<DesignRole, string>> & Record<ScoreDotRole, string>
): ThemeColors => ({
  ...palette,
  ...toRoleColors(
    Object.fromEntries(
      DESIGN_ROLES.map(role => [
        role,
        // A pastille role always has its override (type of `overrides`).
        overrides[role] ?? palette[LEGACY_ROLE_SOURCES[role as LegacyRole]],
      ])
    ) as Record<DesignRole, string>
  ),
})

const STATES = ['success', 'warning', 'error', 'info'] as const

const buildV1Palette = (
  roles: Record<DesignRole, string>,
  legacy: ThemeColors,
  shadowTint: string
): ThemeColors => {
  const colors: ThemeColors = { ...legacy }

  Object.entries(LEGACY_KEY_ROLES).forEach(([key, role]) => {
    colors[key] = roles[role]
  })

  return {
    ...colors,
    background: roles['surface.page'],
    'on-background': roles['text.primary'],
    surface: roles['surface.card'],
    'on-surface': roles['text.primary'],
    // Set, not left to Vuetify: it merges every light theme with `light`, whose #FFFFFF and #004A63 would
    // come back (3.05:1 on #00A1C2, 1.33:1 on #A3271C). `secondary` is `gradient.end`, so its text is
    // `text.on-gradient`; `accent` is the error text colour, readable on `surface.card` and so the reverse.
    'on-secondary': roles['text.on-gradient'],
    'on-accent': roles['surface.card'],
    // Shadow tint of the elevation tokens (docs/design/echelles.md, `--shadow-2` and `--shadow-3`).
    'shadow-primary-600': shadowTint,
    ...toRoleColors(roles),
    // Text of a state surface (`color="state-success-bg"` on a snackbar, an alert or a chip): its state text role,
    // the pair of couleurs.md, not the contrast colour Vuetify would derive.
    ...Object.fromEntries(
      STATES.map(state => [
        `on-${roleColorKey(`state.${state}.bg`)}`,
        roles[`state.${state}.text`],
      ])
    ),
  }
}

// Chart colours of the product page (ECharts options, GOU-3970). Vivid colours are reserved for charts and
// decoration, never for text (couleurs.md rule 8): the `chart.*` roles of couleurs-roles.json; a label drawn
// on a chart takes a text role.
// Chart key read by the components → its role in the v1 themes, and the value hard-coded until GOU-3970,
// kept in `nudger` and `dark` (the same in both) so that the charts render the same while the flag is off.
const CHART_KEYS = {
  'chart-price-line': { role: 'chart.series', legacy: '#2563EB' },
  'chart-price-overview': { role: 'chart.series', legacy: '#3B82F6' },
  'chart-zoom-handle': { role: 'surface.card', legacy: '#FFFFFF' },
  'chart-neutral': { role: 'border.control', legacy: '#94A3B8' },
  'chart-label': { role: 'text.secondary', legacy: '#64748B' },
  'chart-distribution-bar': { role: 'chart.series', legacy: '#2196F3' },
  'chart-score-bad': { role: 'chart.bad', legacy: '#EF4444' },
  'chart-score-mid': { role: 'chart.series', legacy: '#2196F3' },
  'chart-score-good': { role: 'chart.good', legacy: '#22C55E' },
  'chart-radar-grid': { role: 'border.control', legacy: '#2196F3' },
  'chart-radar-current': { role: 'chart.series', legacy: '#1976D2' },
  'chart-radar-best': { role: 'chart.good', legacy: '#2E7D32' },
  'chart-radar-worst': { role: 'chart.bad', legacy: '#C62828' },
  'chart-event-1': { role: 'chart.event-1', legacy: '#0EA5E9' },
  'chart-event-2': { role: 'chart.event-2', legacy: '#14B8A6' },
  'chart-event-3': { role: 'chart.event-3', legacy: '#F97316' },
  'chart-event-4': { role: 'chart.event-4', legacy: '#A855F7' },
} satisfies Record<string, { role: DesignRole; legacy: string }>

export type ChartColorKey = keyof typeof CHART_KEYS

export const CHART_COLOR_KEYS = Object.keys(CHART_KEYS) as ChartColorKey[]

const legacyChartColors: ThemeColors = Object.fromEntries(
  CHART_COLOR_KEYS.map(key => [key, CHART_KEYS[key].legacy])
)

const v1ChartColors = (roles: Record<DesignRole, string>): ThemeColors =>
  Object.fromEntries(
    CHART_COLOR_KEYS.map(key => [key, roles[CHART_KEYS[key].role]])
  )

const darkV1VuetifySurfaces = (
  roles: Record<DesignRole, string>
): ThemeColors => ({
  'surface-bright': roles['surface.raised'],
  'surface-light': roles['surface.raised'],
  'surface-variant': roles['surface.raised'],
  'on-surface-variant': roles['text.primary'],
})

export const vuetifyPalettes: Record<
  'nudger' | 'dark' | 'nudger-v1' | 'dark-v1',
  ThemeColors
> = {
  // The light footer is hard-coded #00657F today (TheMainFooter.vue).
  nudger: withLegacyRoles(
    { ...legacyPalettes.nudger, ...legacyChartColors },
    {
      'surface.inverse': '#00657F',
      ...scoreDotColors(designRoles.themes.clair),
    }
  ),
  dark: withLegacyRoles(
    { ...legacyPalettes.dark, ...legacyChartColors },
    scoreDotColors(designRoles.themes['sombre-a'])
  ),
  'nudger-v1': {
    ...buildV1Palette(
      designRoles.themes.clair,
      legacyPalettes.nudger,
      '#002B38'
    ),
    ...v1ChartColors(designRoles.themes.clair),
  },
  'dark-v1': {
    ...buildV1Palette(
      designRoles.themes['sombre-a'],
      legacyPalettes.dark,
      '#000000'
    ),
    // Vuetify's dark defaults are light surfaces (tooltip and flat chip #C8C8C8 under #000000 text, #CCBFD6):
    // dark A has no light surface (mode-sombre.md, GOU-3893). The light defaults of nudger-v1 pass as they are.
    ...darkV1VuetifySurfaces(designRoles.themes['sombre-a']),
    ...v1ChartColors(designRoles.themes['sombre-a']),
  },
}

// Vuetify reads `text-medium-emphasis` and input hints as `on-surface` at `medium-emphasis-opacity` (0.6), and
// field labels at `high-emphasis-opacity` (0.87) times that: 3.2:1 to 3.4:1, and 2.6:1 for a label, with
// `text.primary` on the light surfaces (GOU-4011). For `nudger-v1` only, high emphasis is the role itself (1, as
// in Vuetify's dark theme) and medium emphasis passes 4.5:1 on `surface.sunken`; `dark-v1` keeps Vuetify's dark
// values, which pass.
export const designV1LightVariables = {
  'high-emphasis-opacity': 1,
  'medium-emphasis-opacity': 0.8,
}

// Vuetify themes registered by nuxt.config.ts. `nudger-v1` and `dark-v1` are served instead of light and dark
// when designV1Enabled is on; otherwise app/plugins/vuetify-theme.ts drops them before the render.
export const vuetifyThemes = {
  light: { colors: vuetifyPalettes.nudger },
  dark: { colors: vuetifyPalettes.dark },
  'nudger-v1': {
    dark: false,
    colors: vuetifyPalettes['nudger-v1'],
    variables: designV1LightVariables,
  },
  'dark-v1': { dark: true, colors: vuetifyPalettes['dark-v1'] },
}
