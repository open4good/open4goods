import designRoles from '../../../docs/design/outils/couleurs-roles.json'

export type ThemeColors = Record<string, string>

// DA v1 (docs/design/couleurs.md): 50 colour roles, one source of truth, couleurs-roles.json. `nudger-v1` (light)
// and `dark-v1` (dark A) are the only Vuetify themes since GOU-4552.
// Vuetify key of a role: dots become dashes (`surface.page` → `--v-theme-surface-page`).
type DesignRole = keyof typeof designRoles.themes.clair

type DesignRoles = Record<DesignRole, string>

export const DESIGN_ROLES = Object.keys(
  designRoles.themes.clair
) as DesignRole[]

export const roleColorKey = (role: string): string => role.replaceAll('.', '-')

const toRoleColors = (roles: DesignRoles): ThemeColors =>
  Object.fromEntries(
    DESIGN_ROLES.map(role => [roleColorKey(role), roles[role]])
  )

// Chart colours of the product page (ECharts options, GOU-3970). Vivid colours are reserved for charts and
// decoration, never for text (couleurs.md rule 8): the `chart.*` roles of couleurs-roles.json; a label drawn
// on a chart takes a text role. Chart key read by the components → its role.
const CHART_KEYS = {
  'chart-price-line': 'chart.series',
  'chart-price-overview': 'chart.series',
  'chart-zoom-handle': 'surface.card',
  'chart-neutral': 'border.control',
  'chart-label': 'text.secondary',
  'chart-distribution-bar': 'chart.series',
  'chart-score-bad': 'chart.bad',
  'chart-score-mid': 'chart.series',
  'chart-score-good': 'chart.good',
  'chart-radar-grid': 'border.control',
  'chart-radar-current': 'chart.series',
  'chart-radar-best': 'chart.good',
  'chart-radar-worst': 'chart.bad',
  'chart-event-1': 'chart.event-1',
  'chart-event-2': 'chart.event-2',
  'chart-event-3': 'chart.event-3',
  'chart-event-4': 'chart.event-4',
} satisfies Record<string, DesignRole>

export type ChartColorKey = keyof typeof CHART_KEYS

export const CHART_COLOR_KEYS = Object.keys(CHART_KEYS) as ChartColorKey[]

const chartColors = (roles: DesignRoles): ThemeColors =>
  Object.fromEntries(CHART_COLOR_KEYS.map(key => [key, roles[CHART_KEYS[key]]]))

const STATES = ['success', 'warning', 'error', 'info'] as const

// Keys no role sets, with their value in each theme.
type OwnColors = Record<
  | 'surface-bright'
  | 'surface-light'
  | 'surface-variant'
  | 'on-surface-variant'
  | 'primary-darken-1'
  | 'secondary-darken-1'
  | 'shadow-primary-600'
  | 'impact-score-active'
  | 'impact-score-inactive'
  | 'impact-tone-unrated-bg'
  | 'impact-tone-unrated-text'
  | 'chart-range-bar'
  | 'link-underline',
  string
>

// EU energy label arrows (Regulation (EU) 2017/1369 scale colours), the same in both themes.
const ENERGY_CLASS_COLORS: ThemeColors = {
  'energy-class-a': '#00A651',
  'energy-class-b': '#50B848',
  'energy-class-c': '#BFD730',
  'energy-class-d': '#FFF200',
  'energy-class-e': '#FDB913',
  'energy-class-f': '#F37021',
  'energy-class-g': '#ED1C24',
}

// Brand accents, the same in both themes (/versions, GOU-3480).
const BRAND_GRADIENT_COLORS: ThemeColors = {
  'brand-gradient-start': '#00DE9F',
  'brand-gradient-mid': '#00A1C2',
  'brand-gradient-end': '#0088D6',
}

/**
 * Palette of a v1 theme, written out: every colour Vuetify resolves for it, so that it owes nothing to
 * Vuetify's own `light` and `dark` themes, dropped by app/plugins/vuetify-theme.ts (GOU-4552). Vuetify only adds
 * the `on-*` keys left unset. The key order is the order of the colour classes of the theme sheet, where the
 * later of two classes of the same layer wins: keep it.
 */
const v1Palette = (roles: DesignRoles, own: OwnColors): ThemeColors => ({
  // Vuetify's own keys (defaults of `createTheme`).
  background: roles['surface.page'],
  surface: roles['surface.card'],
  'surface-bright': own['surface-bright'],
  'surface-light': own['surface-light'],
  'surface-variant': own['surface-variant'],
  'on-surface-variant': own['on-surface-variant'],
  primary: roles['action.bg'],
  'primary-darken-1': own['primary-darken-1'],
  secondary: roles['gradient.end'],
  'secondary-darken-1': own['secondary-darken-1'],
  error: roles['state.error.text'],
  info: roles['state.info.text'],
  success: roles['state.success.text'],
  warning: roles['state.warning.text'],
  // Keys from before the DA v1 (couleurs.md § 5), read by the components not moved to a role yet: the value of
  // their role, or their own value when no role holds it.
  accent: roles['state.error.text'],
  red: roles['state.error.text'],
  green: roles['state.success.text'],
  'hero-gradient-start': roles['gradient.start'],
  'hero-gradient-mid': roles['gradient.end'],
  'hero-gradient-end': roles['gradient.end'],
  'hero-overlay-strong': roles['text.on-gradient'],
  'hero-overlay-soft': roles['text.on-gradient'],
  'hero-pill-on-dark': roles['text.on-gradient'],
  'surface-default': roles['surface.page'],
  'surface-muted': roles['surface.page'],
  'surface-alt': roles['surface.card'],
  'surface-glass': roles['surface.card'],
  'surface-glass-strong': roles['surface.raised'],
  'surface-primary-050': roles['surface.band'],
  'surface-primary-080': roles['surface.band'],
  'surface-primary-100': roles['surface.band'],
  'surface-primary-120': roles['surface.band'],
  'surface-ice-050': roles['surface.page'],
  'surface-ice-100': roles['surface.page'],
  'surface-muted-contrast': roles['surface.page'],
  'border-primary-strong': roles['border.subtle'],
  // Shadow tint of the elevation tokens (docs/design/echelles.md, `--shadow-2` and `--shadow-3`).
  'shadow-primary-600': own['shadow-primary-600'],
  'text-neutral-strong': roles['text.primary'],
  'text-neutral-secondary': roles['text.secondary'],
  'text-neutral-soft': roles['text.tertiary'],
  'text-on-accent': roles['text.on-action'],
  'accent-primary-highlight': roles['text.link'],
  'accent-supporting': roles['text.accent'],
  'impact-score-active': own['impact-score-active'],
  'impact-score-inactive': own['impact-score-inactive'],
  // Product page verdict tones (GOU fiche v3): tinted fill + text that passes 4.5:1.
  'impact-tone-high-bg': roles['score.high.bg'],
  'impact-tone-high-text': roles['score.high.text'],
  'impact-tone-mid-bg': roles['score.mid.bg'],
  'impact-tone-mid-text': roles['score.mid.text'],
  'impact-tone-low-bg': roles['score.low.bg'],
  'impact-tone-low-text': roles['score.low.text'],
  'impact-tone-unrated-bg': own['impact-tone-unrated-bg'],
  'impact-tone-unrated-text': own['impact-tone-unrated-text'],
  ...ENERGY_CLASS_COLORS,
  'chart-range-bar': own['chart-range-bar'],
  'surface-callout-start': roles['surface.band'],
  'surface-callout-end': roles['surface.band'],
  'accent-callout': roles['text.link'],
  ...BRAND_GRADIENT_COLORS,
  'link-on-surface': roles['text.link'],
  'link-underline': own['link-underline'],
  'brand-ink': roles['text.on-action'],
  'on-primary': roles['text.on-action'],
  // Set, not left to the contrast colour Vuetify derives: `secondary` is `gradient.end`, so its text is
  // `text.on-gradient`; `accent` is the error text colour, readable on `surface.card` and so the reverse.
  'on-secondary': roles['text.on-gradient'],
  'on-accent': roles['surface.card'],
  // Slate of the product page shadows and dark veils, the same in both themes (GOU-3968): only read as the
  // fallback of `--shadow-*`.
  'legacy-slate': '#0F172A',
  'legacy-gray-ink': '#101828',
  ...chartColors(roles),
  ...toRoleColors(roles),
  'on-background': roles['text.primary'],
  'on-surface': roles['text.primary'],
  // Text of a state surface (`color="state-success-bg"` on a snackbar, an alert or a chip): its state text role,
  // the pair of couleurs.md, not the contrast colour Vuetify would derive.
  ...Object.fromEntries(
    STATES.map(state => [
      `on-${roleColorKey(`state.${state}.bg`)}`,
      roles[`state.${state}.text`],
    ])
  ),
})

const darkA = designRoles.themes['sombre-a']

export const vuetifyPalettes: Record<'nudger-v1' | 'dark-v1', ThemeColors> = {
  'nudger-v1': v1Palette(designRoles.themes.clair, {
    'surface-bright': '#FFFFFF',
    'surface-light': '#EEEEEE',
    'surface-variant': '#424242',
    'on-surface-variant': '#EEEEEE',
    'primary-darken-1': '#1F5592',
    'secondary-darken-1': '#018786',
    'shadow-primary-600': '#002B38',
    'impact-score-active': '#00DE9F',
    'impact-score-inactive': '#A7D1C8',
    'impact-tone-unrated-bg': '#F2F4F7',
    'impact-tone-unrated-text': '#344054',
    'chart-range-bar': '#00A1C2',
    'link-underline': '#00A1C2',
  }),
  'dark-v1': v1Palette(darkA, {
    // Vuetify's dark defaults are light surfaces (tooltip and flat chip #C8C8C8 under #000000 text, #CCBFD6):
    // dark A has no light surface (mode-sombre.md, GOU-3893). The light defaults of nudger-v1 pass as they are.
    'surface-bright': darkA['surface.raised'],
    'surface-light': darkA['surface.raised'],
    'surface-variant': darkA['surface.raised'],
    'on-surface-variant': darkA['text.primary'],
    'primary-darken-1': '#277CC1',
    'secondary-darken-1': '#48A9A6',
    'shadow-primary-600': '#000000',
    'impact-score-active': '#22C55E',
    'impact-score-inactive': '#475569',
    'impact-tone-unrated-bg': '#1F2937',
    'impact-tone-unrated-text': '#CBD5E1',
    'chart-range-bar': '#60A5FA',
    'link-underline': '#00DE9F',
  }),
}

// Vuetify's variables, as its own `light` and `dark` themes set them, written out like the colours (GOU-4552).
// Vuetify reads `text-medium-emphasis` and input hints as `on-surface` at `medium-emphasis-opacity` (0.6), and
// field labels at `high-emphasis-opacity` (0.87) times that: 3.2:1 to 3.4:1, and 2.6:1 for a label, with
// `text.primary` on the light surfaces (GOU-4011). For `nudger-v1` only, high emphasis is the role itself (1, as
// in Vuetify's dark theme) and medium emphasis passes 4.5:1 on `surface.sunken` (GOU-4012); `dark-v1` keeps
// Vuetify's dark values, which pass.
const nudgerV1Variables = {
  'border-color': '#000000',
  'border-opacity': 0.12,
  'shadow-color': '#000000',
  'high-emphasis-opacity': 1,
  'medium-emphasis-opacity': 0.8,
  'disabled-opacity': 0.38,
  'idle-opacity': 0.04,
  'hover-opacity': 0.04,
  'focus-opacity': 0.12,
  'selected-opacity': 0.08,
  'activated-opacity': 0.12,
  'pressed-opacity': 0.12,
  'dragged-opacity': 0.08,
  'theme-kbd': '#EEEEEE',
  'theme-on-kbd': '#000000',
  'theme-code': '#F5F5F5',
  'theme-on-code': '#000000',
  'theme-on-dark': '#FFF',
  'theme-on-light': '#000',
  'elevation-overlay-color': 'black',
  'elevation-overlay-opacity-step': '2%',
  'highlight-opacity': '8%',
}

const darkV1Variables = {
  'border-color': '#FFFFFF',
  'border-opacity': 0.12,
  'shadow-color': '#000000',
  'high-emphasis-opacity': 1,
  'medium-emphasis-opacity': 0.7,
  'disabled-opacity': 0.5,
  'idle-opacity': 0.1,
  'hover-opacity': 0.04,
  'focus-opacity': 0.12,
  'selected-opacity': 0.08,
  'activated-opacity': 0.12,
  'pressed-opacity': 0.16,
  'dragged-opacity': 0.08,
  'theme-kbd': '#424242',
  'theme-on-kbd': '#FFFFFF',
  'theme-code': '#343434',
  'theme-on-code': '#CCCCCC',
  'theme-on-dark': '#FFF',
  'theme-on-light': '#000',
  'elevation-overlay-color': 'white',
  'elevation-overlay-opacity-step': '2%',
  'highlight-opacity': '20%',
}

// Vuetify themes registered by nuxt.config.ts: the preference `light` or `dark` renders `nudger-v1` or `dark-v1`
// (app/plugins/vuetify-theme.ts).
export const vuetifyThemes = {
  'nudger-v1': {
    dark: false,
    colors: vuetifyPalettes['nudger-v1'],
    variables: nudgerV1Variables,
  },
  'dark-v1': {
    dark: true,
    colors: vuetifyPalettes['dark-v1'],
    variables: darkV1Variables,
  },
}
