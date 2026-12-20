import { useAnalytics } from '~/composables/useAnalytics'

/**
 * `list-product-click` (GOU-4305): click of a product card of a list towards
 * the product page. Kept out of `useAnalytics`, which the entry chunk loads
 * (web vitals plugin), and called by the list views themselves: it ships in
 * their chunk, without a new chunk listed by the entry.
 */
export type ListProductClickPageType =
  'category' | 'subcategory' | 'search' | 'guide' | 'article'

export type ListProductClickContext = {
  pageType: ListProductClickPageType
  vertical?: string | null
  /** Rank of the first card of the list minus one (page offset). */
  offset?: number
  /**
   * Block of the page holding the list, when the page has several lists of the
   * same type: `top-rated-inset` for the inset after the standfirst (GOU-4641).
   */
  placement?: string
}

/**
 * 1-based rank of the product card whose page link received `event`, read from
 * the `data-list-position` of its item. `null` for any other click in the list
 * (compare button, offer link, see-all link).
 */
export const resolveListProductPosition = (event: Event): number | null => {
  const target = event.target as Element | null
  const item = target
    ?.closest?.('[data-list-product-link]')
    ?.closest('[data-list-position]')
  const position = Number(item?.getAttribute('data-list-position'))
  return Number.isInteger(position) && position > 0 ? position : null
}

export const useListProductClick = () => {
  const { trackEvent } = useAnalytics()

  /** Sends the event when `event` comes from a card link; no personal identifier. */
  const trackListProductClick = (
    event: Event,
    { pageType, vertical, offset = 0, placement }: ListProductClickContext
  ) => {
    const position = resolveListProductPosition(event)
    if (!position) {
      return
    }

    trackEvent('list-product-click', {
      props: {
        pageType,
        position: offset + position,
        ...(vertical ? { vertical } : {}),
        ...(placement ? { placement } : {}),
      },
    })
  }

  return { trackListProductClick }
}
