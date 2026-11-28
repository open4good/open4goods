export interface ProductRobotsOptions {
  /** Vertical of the product, `null` or `undefined` when uncategorised. */
  category?: { enabled?: boolean | null } | null
  /**
   * `base.indexable` from front-api: a fresh offer or an ImpactScore of the
   * vertical's current methodology, the rule of the product sitemap (GOU-2705).
   * Left `undefined` when not served, which keeps the page indexable.
   */
  indexable?: boolean | null
}

/**
 * Content of the robots meta of a product page, or `undefined` for the
 * default (index, follow).
 *
 * Hidden verticals stay fully out of the index. Products without a vertical
 * (catalogue leftovers) and products without active offer nor current
 * ImpactScore stay out of the index, but their links are followed.
 */
export const resolveProductRobots = ({
  category,
  indexable,
}: ProductRobotsOptions): string | undefined => {
  if (category?.enabled === false) {
    return 'noindex, nofollow'
  }

  if (!category || indexable === false) {
    return 'noindex, follow'
  }

  return undefined
}
