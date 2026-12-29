import { defineEventHandler } from 'h3'
import type { ProductDto } from '~~/shared/api-client'

import { fetchProductByGtinParam } from '../../utils/product-by-gtin'
import { projectProductForPage } from '../../utils/product-page-projection'

/**
 * Product of the product page and the compare page, projected to the fields
 * they read (GOU-5635): the full reference products and `allAttributes` stay
 * out of the page payload. The full raw attributes are served by
 * `/api/products/{gtin}/attributes`.
 */
export default defineEventHandler(async (event): Promise<ProductDto> =>
  projectProductForPage(
    await fetchProductByGtinParam(event, 'server/api/products/[gtin]')
  )
)
