import type { ProductDto } from '~~/shared/api-client'
import { resolveProductTitle } from '~/utils/_product-title-resolver'
import { pickRelatedProducts } from '~/utils/_related-links'

export interface HomeCrawlProduct {
  fullSlug: string
  label: string
}

/**
 * Projects full product DTOs onto the two fields rendered by the home crawl links,
 * so that the payload serialised in __NUXT_DATA__ stays small.
 */
export const toHomeCrawlProducts = (
  products: readonly ProductDto[] | null | undefined,
  locale: string,
  max: number
): HomeCrawlProduct[] =>
  pickRelatedProducts(products, null, max).map(item => ({
    fullSlug: item.fullSlug as string,
    label:
      resolveProductTitle(item, locale, { uppercaseBrand: true }) ||
      item.slug ||
      '',
  }))
