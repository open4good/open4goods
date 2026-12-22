/**
 * Product widget written in a blog article body (GOU-2225):
 *
 * ```md
 * ::guide-product-grid{vertical="tv" subcategory="tv_55_inches" top="3"}
 * ::
 * ```
 *
 * The body is parsed by MDC and rendered by <ContentRenderer>; BlogArticleBody.vue maps the
 * directive to GuideProductGrid with the values validated here, so the content cannot inject
 * anything through it.
 */
export interface BlogProductWidget {
  vertical: string
  subcategory?: string
  top: number
}

const ID_PATTERN = /^[a-z0-9_-]{1,64}$/
const DEFAULT_TOP = 3
const MAX_TOP = 12

const parseTop = (value?: string): number => {
  const parsed = /^\d{1,2}$/.test(value ?? '') ? Number(value) : Number.NaN
  return parsed >= 1 && parsed <= MAX_TOP ? parsed : DEFAULT_TOP
}

/**
 * Validates raw widget values. Returns null (the widget is dropped) when the vertical is missing or
 * invalid, or when the sub-category is invalid; an invalid `top` falls back to 3.
 */
export function toBlogProductWidget(raw: {
  vertical?: string
  subcategory?: string
  top?: string
}): BlogProductWidget | null {
  const vertical = raw.vertical?.trim() ?? ''
  if (!ID_PATTERN.test(vertical)) {
    return null
  }
  const subcategory = raw.subcategory?.trim() ?? ''
  if (subcategory && !ID_PATTERN.test(subcategory)) {
    return null
  }
  return {
    vertical,
    ...(subcategory ? { subcategory } : {}),
    top: parseTop(raw.top?.trim()),
  }
}

/**
 * TV size calculator written in a blog article body (GOU-2713):
 *
 * ```md
 * ::tv-size-calculator{default-distance="3" default-resolution="4k" heading-level="3"}
 * ::
 * ```
 *
 * Same mechanism as the product widget: validated values, rendered by TvSizeCalculator.vue.
 * All attributes are optional (3 m, 4K, H3 title by default).
 */
export interface BlogTvSizeCalculator {
  /** Viewing distance in meters, 1 to 6, one decimal at most. */
  distance: number
  resolution: '4k' | 'full-hd'
  /** Level of the title: 2 when the calculator comes before the first H2 of the article. */
  headingLevel: 2 | 3
}

const DEFAULT_DISTANCE = 3

export function toBlogTvSizeCalculator(raw: {
  distance?: string
  resolution?: string
  headingLevel?: string
}): BlogTvSizeCalculator {
  const text = (raw.distance ?? '').trim().replace(',', '.')
  const distance = Number(text)
  return {
    distance:
      /^\d(\.\d)?$/.test(text) && distance >= 1 && distance <= 6
        ? distance
        : DEFAULT_DISTANCE,
    resolution: raw.resolution?.trim() === 'full-hd' ? 'full-hd' : '4k',
    headingLevel: raw.headingLevel?.trim() === '2' ? 2 : 3,
  }
}
