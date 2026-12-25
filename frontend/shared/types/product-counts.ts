import type { ProductCountDto } from '~~/shared/api-client'

/** Filter sets front-api counts in one call. */
export const PRODUCT_COUNTS_LIMIT = 40

/** Body of `POST /api/products/counts`: callers check theirs with `satisfies ProductCountsPayload` (GOU-5009). */
export interface ProductCountsPayload {
  verticalId: string
  counts: ProductCountDto[]
}
