/** What a product page reads of `base.duplicateGroup` (GOU-2733). */
export interface ProductDuplicateGroupLike {
  master?: boolean | null
  masterFullSlug?: string | null
  alternativeGtins?: ReadonlyArray<string> | null
}

/**
 * Canonical path of the master page when the product page is a duplicate
 * page canonicalised to it, `undefined` otherwise (the page keeps its own
 * canonical).
 *
 * front-api only serves `base.duplicateGroup` in a vertical that enables
 * `masterCanonical`, so a missing group always keeps the current behaviour.
 */
export const resolveMasterCanonicalPath = (
  group: ProductDuplicateGroupLike | null | undefined
): string | undefined => {
  if (!group || group.master !== false) {
    return undefined
  }

  const slug = group.masterFullSlug?.trim()
  if (!slug) {
    return undefined
  }

  const path = slug.startsWith('/') ? slug : `/${slug}`

  return path.split('#')[0]?.split('?')[0] || undefined
}

/**
 * GTINs shown on the master page under "Also listed under", so that the
 * searches by EAN still find the product; empty on any other page.
 */
export const resolveAlternativeGtins = (
  group: ProductDuplicateGroupLike | null | undefined
): string[] => {
  if (!group || group.master !== true) {
    return []
  }

  return (group.alternativeGtins ?? [])
    .map(gtin => `${gtin ?? ''}`.trim())
    .filter(gtin => gtin.length > 0)
}
