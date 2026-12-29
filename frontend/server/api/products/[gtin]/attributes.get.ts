import { defineEventHandler } from 'h3'
import type { ProductAttributeDto } from '~~/shared/api-client'

import { fetchProductByGtinParam } from '../../../utils/product-by-gtin'

export interface ProductAllAttributesResponse {
  allAttributes: Record<string, ProductAttributeDto>
}

/**
 * Every raw attribute of a product (`attributes.allAttributes`), loaded on
 * demand by the audit table of signed-in visitors
 * (`ProductAttributesSection.vue`, GOU-5635): `/api/products/{gtin}` keeps
 * only the entries the page reads.
 */
export default defineEventHandler(
  async (event): Promise<ProductAllAttributesResponse> => {
    const product = await fetchProductByGtinParam(
      event,
      'server/api/products/[gtin]/attributes'
    )
    return { allAttributes: product.attributes?.allAttributes ?? {} }
  }
)
