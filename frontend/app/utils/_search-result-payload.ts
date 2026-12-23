import type {
  GlobalSearchResponseDto,
  GlobalSearchResultDto,
  ProductAggregatedPriceDto,
  ProductAttributesDto,
  ProductDto,
  ProductOffersDto,
  ProductResourcesDto,
  ProductScoresDto,
  ProductSearchResponseDto,
  VerticalConfigDto,
} from '~~/shared/api-client'

/** Copy of `source` restricted to `keys`, without the absent values. */
const pickDefined = <T extends object, K extends keyof T>(
  source: T | null | undefined,
  keys: readonly K[]
): Pick<T, K> | undefined => {
  if (!source) {
    return undefined
  }

  return Object.fromEntries(
    keys.flatMap(key => (source[key] === undefined ? [] : [[key, source[key]]]))
  ) as Pick<T, K>
}

/** Offer fields of front-api `ProductCardOfferDto`. */
const CARD_OFFER_KEYS = [
  'datasourceName',
  'favicon',
  'url',
  'condition',
  'affiliationToken',
  'price',
  'currency',
  'shortPrice',
  'quantityInStock',
] as const satisfies readonly (keyof ProductAggregatedPriceDto)[]

const slimOffer = (offer: ProductAggregatedPriceDto | undefined) =>
  pickDefined(offer, CARD_OFFER_KEYS)

const slimOffers = (
  offers: ProductOffersDto | undefined
): ProductOffersDto | undefined => {
  if (!offers) {
    return undefined
  }

  const byCondition = offers.offersByCondition
    ? Object.fromEntries(
        Object.entries(offers.offersByCondition).map(([condition, list]) => [
          condition,
          list?.map(offer => slimOffer(offer) ?? {}),
        ])
      )
    : undefined

  return {
    ...pickDefined(offers, [
      'offersCount',
      'newTrend',
      'occasionTrend',
    ] as const),
    ...pickDefined(
      {
        bestPrice: slimOffer(offers.bestPrice),
        bestNewOffer: slimOffer(offers.bestNewOffer),
        bestOccasionOffer: slimOffer(offers.bestOccasionOffer),
        offersByCondition: byCondition,
      },
      [
        'bestPrice',
        'bestNewOffer',
        'bestOccasionOffer',
        'offersByCondition',
      ] as const
    ),
  } as ProductOffersDto
}

const slimAttributes = (
  attributes: ProductAttributesDto | undefined
): ProductAttributesDto | undefined => {
  if (!attributes) {
    return undefined
  }

  const indexed = attributes.indexedAttributes
    ? Object.fromEntries(
        Object.entries(attributes.indexedAttributes).map(([key, attribute]) => [
          key,
          pickDefined(attribute, [
            'name',
            'value',
            'label',
            'numericValue',
          ] as const),
        ])
      )
    : undefined

  return pickDefined(
    {
      referentialAttributes: attributes.referentialAttributes,
      indexedAttributes: indexed,
    },
    ['referentialAttributes', 'indexedAttributes'] as const
  ) as ProductAttributesDto
}

const slimResources = (
  resources: ProductResourcesDto | undefined
): ProductResourcesDto | undefined => {
  if (!resources) {
    return undefined
  }

  const firstImage = pickDefined(resources.images?.[0], [
    'url',
    'originalUrl',
  ] as const)

  return {
    ...pickDefined(resources, ['coverImagePath', 'externalCover'] as const),
    ...(firstImage ? { images: [firstImage] } : {}),
  } as ProductResourcesDto
}

const slimScores = (
  scores: ProductScoresDto | undefined
): ProductScoresDto | undefined => {
  if (!scores) {
    return undefined
  }

  const ecoscore = pickDefined(scores.scores?.ECOSCORE, [
    'id',
    'value',
  ] as const)

  return {
    ...(ecoscore ? { scores: { ECOSCORE: ecoscore } } : {}),
    ...pickDefined(scores, ['impactScore'] as const),
  } as ProductScoresDto
}

/**
 * Reduce a product to the fields of a listing card.
 *
 * The search page is server-rendered, so every product it receives is
 * serialised into the HTML payload. Its results render through the listing
 * components (card grid, list, table), which only read the fields of front-api
 * `ProductCardDto` (front-api `README.md`, "Listing cards"; checked by
 * `ListingCardPayload.spec.ts`). This is the same projection as
 * `ProductCardMappingService`, except that every indexed attribute is kept
 * (without its sourcing): results span several verticals.
 *
 * @param product full product returned by the search API
 * @returns the product with the card fields only
 */
export const slimSearchProduct = (product: ProductDto): ProductDto =>
  pickDefined(
    {
      gtin: product.gtin,
      slug: product.slug,
      fullSlug: product.fullSlug,
      base: pickDefined(product.base, [
        'gtin',
        'vertical',
        'bestName',
        'coverImagePath',
      ] as const),
      identity: pickDefined(product.identity, [
        'brand',
        'model',
        'bestName',
      ] as const),
      names: pickDefined(product.names, ['displayName', 'cardName'] as const),
      attributes: slimAttributes(product.attributes),
      resources: slimResources(product.resources),
      scores: slimScores(product.scores),
      offers: slimOffers(product.offers),
    },
    [
      'gtin',
      'slug',
      'fullSlug',
      'base',
      'identity',
      'names',
      'attributes',
      'resources',
      'scores',
      'offers',
    ] as const
  ) as ProductDto

const slimResults = (
  results: GlobalSearchResultDto[] | undefined
): GlobalSearchResultDto[] | undefined =>
  results?.map(result =>
    result.product
      ? { ...result, product: slimSearchProduct(result.product) }
      : result
  )

/**
 * Slim every product of a global search response (vertical groups and
 * products without a vertical) with {@link slimSearchProduct}.
 *
 * @param response global search response, or null when no search ran
 * @returns the same response with slimmed products
 */
export const slimGlobalSearchResponse = (
  response: GlobalSearchResponseDto | null
): GlobalSearchResponseDto | null => {
  if (!response) {
    return response
  }

  return {
    ...response,
    verticalGroups: response.verticalGroups?.map(group => ({
      ...group,
      results: slimResults(group.results),
    })),
    missingVerticalResults: slimResults(response.missingVerticalResults),
    accessoryResults: slimResults(response.accessoryResults),
  }
}

/**
 * Slim the products of a product search response with
 * {@link slimSearchProduct}, keeping aggregations and paging untouched.
 *
 * @param response product search response, or null when no search ran
 * @returns the same response with slimmed products
 */
export const slimProductSearchResponse = (
  response: ProductSearchResponseDto | null
): ProductSearchResponseDto | null => {
  if (!response?.products?.data) {
    return response
  }

  return {
    ...response,
    products: {
      ...response.products,
      data: response.products.data.map(slimSearchProduct),
    },
  }
}

/**
 * Keep the aggregations and the paging of a product search response, without
 * its products: the search page reads only those when a query is typed (the
 * products shown come from the global search).
 *
 * @param response product search response, or null when no search ran
 * @returns the same response with an empty product list
 */
export const aggregationsOnlySearchResponse = (
  response: ProductSearchResponseDto | null
): ProductSearchResponseDto | null => {
  if (!response?.products?.data) {
    return response
  }

  return { ...response, products: { ...response.products, data: [] } }
}

const SEARCH_VERTICAL_KEYS = [
  'id',
  'verticalHomeTitle',
  'verticalHomeUrl',
  'popularAttributes',
] as const satisfies readonly (keyof VerticalConfigDto)[]

/**
 * Vertical fields the search page reads: group title and link, card chips
 * (`popularAttributes`), category suggestion link.
 *
 * @param vertical vertical config of `/api/categories`
 * @returns the vertical restricted to those fields
 */
export const pickSearchVerticalFields = (
  vertical: VerticalConfigDto
): VerticalConfigDto =>
  pickDefined(vertical, SEARCH_VERTICAL_KEYS) as VerticalConfigDto

/**
 * Vertical fields of the search page with the illustrated grid of its empty state (search v2, GOU-4710): those of
 * {@link pickSearchVerticalFields}, plus what `CategoryIllustratedGrid` reads (state, order, image, icon).
 *
 * @param vertical vertical config of `/api/categories`
 * @returns the vertical restricted to those fields
 */
export const pickSearchGridVerticalFields = (
  vertical: VerticalConfigDto
): VerticalConfigDto =>
  pickDefined(vertical, [
    ...SEARCH_VERTICAL_KEYS,
    'enabled',
    'order',
    'imageSmall',
    'mdiIcon',
  ] as const) as VerticalConfigDto
