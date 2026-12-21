// "Top rated" inset of DA lot 3 (GOU-4526, GOU-4641): the top of the Impact Score ranking of the
// page's category, right after the standfirst of an article or a buying guide.
import type { BlogMinimarkNode } from './blog-document'

/** Minimark tag of the inset node, rendered by the `TopRatedInset` content component. */
export const TOP_RATED_INSET_TAG = 'top-rated-inset'

/** `placement` of the inset clicks, so they are not mixed with the widgets of the body. */
export const TOP_RATED_INSET_PLACEMENT = 'top-rated-inset'

type MinimarkElement = [string, Record<string, unknown>, ...BlogMinimarkNode[]]

const isElement = (node: unknown): node is MinimarkElement =>
  Array.isArray(node) && typeof node[0] === 'string'

const firstWidgetVertical = (
  nodes: readonly BlogMinimarkNode[]
): string | null => {
  for (const node of nodes) {
    if (!isElement(node)) {
      continue
    }
    if (node[0] === 'guide-product-grid') {
      const vertical = `${node[1]?.vertical ?? ''}`.trim()
      if (vertical) {
        return vertical
      }
    }
    const nested = firstWidgetVertical(node.slice(2) as BlogMinimarkNode[])
    if (nested) {
      return nested
    }
  }
  return null
}

export type TopRatedInsetPage =
  | { pageType: 'article'; body: readonly BlogMinimarkNode[] }
  | { pageType: 'guide'; verticalId?: string | null }

/**
 * Category (vertical id) of the inset, or null for a page without one: no inset.
 * - article: the `vertical` of its first `::guide-product-grid` widget, a vertical id checked by
 *   `check:guide-widgets`. The front matter `tags` are slugs (`fours`), not vertical ids.
 * - guide: the vertical of its category page (`GuideContext.verticalId`).
 */
export const resolveTopRatedInsetVertical = (
  page: TopRatedInsetPage
): string | null =>
  page.pageType === 'article'
    ? firstWidgetVertical(page.body)
    : page.verticalId?.trim() || null

/**
 * Body nodes with `inset` inserted after the first top-level `p` (the standfirst). Without a
 * top-level paragraph the body is returned unchanged: no inset.
 */
export const insertAfterStandfirst = (
  nodes: readonly BlogMinimarkNode[],
  inset: MinimarkElement
): BlogMinimarkNode[] => {
  const index = nodes.findIndex(node => isElement(node) && node[0] === 'p')
  if (index < 0) {
    return [...nodes]
  }
  return [...nodes.slice(0, index + 1), inset, ...nodes.slice(index + 1)]
}

/** Inset node of `vertical`, its other attributes without empty values. */
export const topRatedInsetNode = (
  attrs: { vertical: string } & Record<string, string | null | undefined>
): MinimarkElement => [
  TOP_RATED_INSET_TAG,
  Object.fromEntries(
    Object.entries(attrs).filter(
      ([, value]) => value !== undefined && value !== null && value !== ''
    )
  ),
]

/**
 * Day of the inset lead, in the Europe/Paris time zone whatever the server zone. French writes the
 * first day of a month "1er" (charter rule E5), which `Intl` writes "1".
 */
export const formatTopRatedInsetDay = (date: Date, locale: string): string =>
  new Intl.DateTimeFormat(locale, {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    timeZone: 'Europe/Paris',
  })
    .formatToParts(date)
    .map(part =>
      part.type === 'day' && part.value === '1' && locale.startsWith('fr')
        ? '1er'
        : part.value
    )
    .join('')
