import { computed } from 'vue'
import { useTheme } from 'vuetify'

import type { ChartColorKey } from '~~/config/theme/palettes'
import { DESIGN_V1_THEME_NAMES } from '~~/shared/constants/theme'

export type RgbChannels = [number, number, number]

// `#RRGGBB` (or `#RGB`) → [r, g, b].
export const parseHexColor = (hexColor: string): RgbChannels => {
  const digits = hexColor.trim().replace('#', '')
  const full =
    digits.length === 3
      ? [...digits].map(digit => digit + digit).join('')
      : digits.slice(0, 6)
  const parsed = Number.parseInt(full, 16)
  return [(parsed >> 16) & 255, (parsed >> 8) & 255, parsed & 255]
}

export const rgbaColor = (channels: RgbChannels, alpha = 1): string =>
  alpha === 1
    ? `rgb(${channels.join(', ')})`
    : `rgba(${channels.join(', ')}, ${alpha})`

/**
 * Chart colours of the active Vuetify theme (`chart-*` keys of config/theme/palettes.ts, GOU-3970). ECharts
 * takes colours as strings, not CSS variables: read them here so that an option computed from them follows a
 * theme change (light or dark, v1 or not).
 */
export const useChartColors = () => {
  const theme = useTheme()

  const colors = computed(() => theme.current.value.colors)
  const isDesignV1 = computed(() =>
    (Object.values(DESIGN_V1_THEME_NAMES) as string[]).includes(
      theme.global.name.value
    )
  )

  // The `chart-*` keys are hex strings (palettes.ts); Vuetify types a theme colour more broadly.
  const hexOf = (key: ChartColorKey): string | null => {
    const value = colors.value[key]
    return typeof value === 'string' && value.startsWith('#') ? value : null
  }

  const chartChannels = (key: ChartColorKey): RgbChannels => {
    const value = hexOf(key)
    return value ? parseHexColor(value) : [0, 0, 0]
  }

  const chartColor = (key: ChartColorKey, alpha = 1): string =>
    hexOf(key) ? rgbaColor(chartChannels(key), alpha) : ''

  return { chartColor, chartChannels, isDesignV1 }
}
