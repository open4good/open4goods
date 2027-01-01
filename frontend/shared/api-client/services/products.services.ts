import { ofetch } from 'ofetch'
import { ProductApi } from '..'
import type {
  AggregationRequestDto,
  FilterRequestDto,
  GlobalSearchRequestDto,
  GlobalSearchResponseDto,
  ImpactScoreCalculationDto,
  ProductCardSearchResponseDto,
  ProductCountDto,
  ProductDto,
  ProductFieldOptionsResponse,
  ProductSearchRequestDto,
  ProductSearchResponseDto,
  SearchSuggestResponseDto,
  SortRequestDto,
} from '..'
import type {
  FilterableFieldsForVerticalRequest,
  ProductCardsRequest,
  ProductsRequest,
  SortableFieldsForVerticalRequest,
} from '../apis/ProductApi'
import type { Edition } from '../../utils/editions'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * `joinedOffers` (ADR 0027): show the offers of the pages of the same product under other barcodes, where front-api
 * has this view on. Each route of the site asks for it; open data and the GTIN resolution stay per barcode.
 */
export const useProductService = (edition: Edition) => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: ProductApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useProductService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new ProductApi(createBackendApiConfig())
    }

    return api
  }

  const getProductByGtin = async (
    gtin: string | number,
    joinedOffers = false,
    signal?: AbortSignal
  ): Promise<ProductDto> => {
    const parsedGtin =
      typeof gtin === 'number' ? gtin : Number.parseInt(gtin, 10)

    if (!Number.isFinite(parsedGtin)) {
      throw new TypeError('GTIN must be a number.')
    }

    try {
      return await resolveApi().product(
        {
          gtin: parsedGtin,
          edition,
          ...(joinedOffers && { joinedOffers }),
        },
        signal && { signal }
      )
    } catch (error) {
      console.error('Error fetching product:', error)
      throw error
    }
  }

  /**
   * The calculation file of the ImpactScore of a product (methodology version 3, GOU-5825). front-api answers 404
   * when the product has no detail: not rated, before version 3, or a score its criteria do not explain.
   */
  const getImpactScoreCalculation = async (
    gtin: number
  ): Promise<ImpactScoreCalculationDto> => {
    if (!Number.isFinite(gtin)) {
      throw new TypeError('GTIN must be a number.')
    }

    return await resolveApi().impactScoreCalculation({ gtin, edition })
  }

  const getFilterableFieldsForVertical = async (
    verticalId: string
  ): Promise<ProductFieldOptionsResponse> => {
    if (!verticalId) {
      throw new TypeError(
        'verticalId is required to resolve filterable fields.'
      )
    }

    const request: FilterableFieldsForVerticalRequest = {
      verticalId,
      edition,
    }

    try {
      return await resolveApi().filterableFieldsForVertical(request)
    } catch (error) {
      console.error(
        'Error fetching filterable fields for vertical:',
        verticalId,
        error
      )
      throw error
    }
  }

  const getSortableFieldsForVertical = async (
    verticalId: string
  ): Promise<ProductFieldOptionsResponse> => {
    if (!verticalId) {
      throw new TypeError('verticalId is required to resolve sortable fields.')
    }

    const request: SortableFieldsForVerticalRequest = {
      verticalId,
      edition,
    }

    try {
      return await resolveApi().sortableFieldsForVertical(request)
    } catch (error) {
      console.error(
        'Error fetching sortable fields for vertical:',
        verticalId,
        error
      )
      throw error
    }
  }

  const searchProducts = async (
    parameters: Omit<ProductsRequest, 'edition'> & {
      aggs?: AggregationRequestDto
      sort?: SortRequestDto
      filters?: FilterRequestDto
      body?: ProductSearchRequestDto
    }
  ): Promise<ProductSearchResponseDto> => {
    const {
      aggs,
      sort,
      filters,
      body: explicitBody,
      productSearchRequestDto: providedBody,
      ...rest
    } = parameters

    const body: ProductSearchRequestDto | undefined =
      explicitBody ??
      providedBody ??
      (sort || aggs || filters
        ? {
            ...(sort ? { sort } : {}),
            ...(aggs ? { aggs } : {}),
            ...(filters ? { filters } : {}),
          }
        : undefined)

    const request: ProductsRequest = {
      edition,
      ...rest,
      ...(body ? { productSearchRequestDto: body } : {}),
    }

    try {
      return await resolveApi().products(request)
    } catch (error) {
      console.error('Error searching products with parameters:', request, error)
      throw error
    }
  }

  /**
   * Search listing cards (`POST /products/cards`): same contract as
   * `searchProducts`, but each product is a lightweight `ProductCardDto`
   * (no attribute sourcing, price history, other scores, videos or PDFs).
   */
  const searchProductCards = async (
    parameters: Omit<ProductCardsRequest, 'edition'> & {
      aggs?: AggregationRequestDto
      sort?: SortRequestDto
      filters?: FilterRequestDto
    }
  ): Promise<ProductCardSearchResponseDto> => {
    const { aggs, sort, filters, productSearchRequestDto, ...rest } = parameters

    const body: ProductSearchRequestDto | undefined =
      productSearchRequestDto ??
      (sort || aggs || filters
        ? {
            ...(sort ? { sort } : {}),
            ...(aggs ? { aggs } : {}),
            ...(filters ? { filters } : {}),
          }
        : undefined)

    const request: ProductCardsRequest = {
      edition,
      ...rest,
      ...(body ? { productSearchRequestDto: body } : {}),
    }

    try {
      return await resolveApi().productCards(request)
    } catch (error) {
      console.error(
        'Error searching product cards with parameters:',
        request,
        error
      )
      throw error
    }
  }

  /** Number of products of several filter sets in one call (`POST /products/counts`), by key. */
  const countProducts = async (
    verticalId: string,
    counts: ProductCountDto[],
    joinedOffers = false
  ): Promise<Record<string, number>> =>
    await resolveApi().productCounts({
      edition,
      verticalId,
      productCountsRequestDto: { counts },
      ...(joinedOffers && { joinedOffers }),
    })

  const searchGlobalProducts = async (
    payload: GlobalSearchRequestDto,
    joinedOffers = false
  ): Promise<GlobalSearchResponseDto> => {
    const normalizedQuery = payload?.query?.trim()

    if (!normalizedQuery) {
      throw new TypeError('Query is required to execute a global search.')
    }

    const config = createBackendApiConfig()
    const basePath = config.basePath?.replace(/\/$/, '') ?? ''
    const endpoint = `${basePath}/products/search`

    try {
      return await ofetch<GlobalSearchResponseDto>(endpoint, {
        method: 'POST',
        headers: {
          ...(config.headers ?? {}),
        },
        query: {
          edition,
          ...(joinedOffers && { joinedOffers }),
        },
        body: {
          query: normalizedQuery,
          filters: payload.filters,
          sort: payload.sort,
        },
      })
    } catch (error) {
      console.error(
        'Error executing global search',
        { query: normalizedQuery, edition },
        error
      )
      throw error
    }
  }

  const fetchSearchSuggestions = async (
    query: string,
    joinedOffers = false
  ): Promise<SearchSuggestResponseDto> => {
    const normalizedQuery = query?.trim()

    if (!normalizedQuery) {
      throw new TypeError('Query is required to fetch search suggestions.')
    }

    const config = createBackendApiConfig()
    const basePath = config.basePath?.replace(/\/$/, '') ?? ''
    const endpoint = `${basePath}/products/suggest`

    try {
      return await ofetch<SearchSuggestResponseDto>(endpoint, {
        headers: {
          ...(config.headers ?? {}),
        },
        query: {
          query: normalizedQuery,
          edition,
          ...(joinedOffers && { joinedOffers }),
        },
      })
    } catch (error) {
      console.error(
        'Error fetching search suggestions',
        { query: normalizedQuery, edition },
        error
      )
      throw error
    }
  }

  return {
    getProductByGtin,
    getImpactScoreCalculation,
    getFilterableFieldsForVertical,
    getSortableFieldsForVertical,
    searchProducts,
    searchProductCards,
    countProducts,
    searchGlobalProducts,
    fetchSearchSuggestions,
  }
}
