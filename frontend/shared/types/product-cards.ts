import type {
  AggregationRequestDto,
  FilterRequestDto,
  SortRequestDto,
} from '~~/shared/api-client'

/**
 * Body of `POST /api/products/cards`: the same fields as `/api/products/search`,
 * without `include` since a card has a fixed shape.
 *
 * `$fetch` does not type its body and front-api ignores unknown fields, so every
 * caller checks its body with `satisfies ProductCardsPayload` (GOU-5009).
 */
export interface ProductCardsPayload {
  verticalId?: string
  pageNumber?: number
  pageSize?: number
  query?: string
  sort?: SortRequestDto
  aggs?: AggregationRequestDto
  filters?: FilterRequestDto
}
