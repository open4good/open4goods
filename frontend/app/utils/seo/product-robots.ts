import {
  resolveMasterCanonicalPath,
  type ProductDuplicateGroupLike,
} from './product-canonical'

export interface ProductRobotsOptions {
  /** Vertical of the product, `null` or `undefined` when uncategorised. */
  category?: { enabled?: boolean | null } | null
  /**
   * `base.indexable` from front-api: a fresh offer or an ImpactScore of the
   * vertical's current methodology, the rule of the product sitemap (GOU-2705).
   * Left `undefined` when not served, which keeps the page indexable.
   */
  indexable?: boolean | null
  /**
   * `base.duplicateGroup` from front-api (GOU-2733). A page that is not the
   * master of its group points its canonical to the master page and is never
   * noindex: a canonical and a noindex must not be combined.
   */
  duplicateGroup?: ProductDuplicateGroupLike | null
}

/**
 * Content of the robots meta of a product page, or `undefined` for the
 * default (index, follow).
 *
 * Hidden verticals stay fully out of the index. Then the single index rule
 * applies in order: a duplicate page canonicalised to its master page is not
 * noindex (GOU-2733); otherwise products without a vertical (catalogue
 * leftovers) and products without active offer nor current ImpactScore stay
 * out of the index, but their links are followed (D2, GOU-2705).
 */
export const resolveProductRobots = ({
  category,
  indexable,
  duplicateGroup,
}: ProductRobotsOptions): string | undefined => {
  if (category?.enabled === false) {
    return 'noindex, nofollow'
  }

  if (category && resolveMasterCanonicalPath(duplicateGroup)) {
    return undefined
  }

  if (!category || indexable === false) {
    return 'noindex, follow'
  }

  return undefined
}
