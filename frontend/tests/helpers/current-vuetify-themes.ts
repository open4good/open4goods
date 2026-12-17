import { createVuetify, type ThemeInstance } from 'vuetify'

import { vuetifyThemes } from '~~/config/theme/palettes'
import { THEME_NAMES } from '~~/shared/constants/theme'

/**
 * The test app runs with designV1Enabled on: app/plugins/vuetify-theme.ts merged `light` and `dark` into the v1
 * themes and dropped them (GOU-4319). A case that turns the flag off and switches to `light` or `dark` puts
 * them back first, as Vuetify builds them from nuxt.config.ts.
 */
export const restoreCurrentThemes = (theme: ThemeInstance) => {
  const parsed = createVuetify({ theme: { themes: vuetifyThemes } }).theme
    .themes.value

  THEME_NAMES.forEach(name => {
    theme.themes.value[name] ??= parsed[name]!
  })
}
