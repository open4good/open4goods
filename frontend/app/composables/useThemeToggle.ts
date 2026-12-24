import { mdiWeatherNight, mdiWhiteBalanceSunny } from '@mdi/js'
import { useI18n } from 'vue-i18n'
import { useTheme } from 'vuetify'

import {
  themePreferenceFromVuetifyName,
  type ThemeName,
} from '~~/shared/constants/theme'

/**
 * Light / dark button of the desktop header and of the mobile drawer (GOU-5114). The switch itself lives in
 * `app/plugins/vuetify-theme.ts`, the only place that writes the theme.
 *
 * The theme is read from `name`, not `global.name`: a menu hydrated late stays in the theme the server rendered
 * until it is hydrated (`defineLazyHydratedComponent`), and Vue does not repair an icon or a label that differs.
 */
export const useThemeToggle = () => {
  const { t } = useI18n()
  const { name } = useTheme()
  const { $chooseTheme } = useNuxtApp()
  const { trackEvent } = useAnalytics()

  const nextTheme = computed<ThemeName>(() =>
    themePreferenceFromVuetifyName(name.value) === 'dark' ? 'light' : 'dark'
  )

  return {
    themeToggleIcon: computed(() =>
      nextTheme.value === 'dark' ? mdiWeatherNight : mdiWhiteBalanceSunny
    ),
    themeToggleLabel: computed(() =>
      t(`siteIdentity.menu.theme.${nextTheme.value}`)
    ),
    toggleTheme: () => {
      const theme = nextTheme.value

      $chooseTheme(theme)
      trackEvent('theme-change', { props: { theme } })
    },
  }
}
