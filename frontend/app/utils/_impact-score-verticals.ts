import type { VerticalConfigDto } from '~~/shared/api-client'

/**
 * Vertical fields /impact-score reads, for `ImpactScoreMethodology` (three image sizes) and the illustrated grid
 * (`imageSmall`, `mdiIcon`): the rest of the configuration stays out of `__NUXT_DATA__` (GOU-5335).
 */
const METHODOLOGY_VERTICAL_KEYS = [
  'id',
  'enabled',
  'order',
  'verticalHomeTitle',
  'verticalHomeUrl',
  'imageSmall',
  'imageMedium',
  'imageLarge',
  'mdiIcon',
] as const satisfies readonly (keyof VerticalConfigDto)[]

/** The vertical of `/api/categories` restricted to those fields, without the absent ones. */
export const pickMethodologyVerticalFields = (
  vertical: VerticalConfigDto
): VerticalConfigDto =>
  Object.fromEntries(
    METHODOLOGY_VERTICAL_KEYS.flatMap(key =>
      vertical[key] === undefined ? [] : [[key, vertical[key]]]
    )
  )
