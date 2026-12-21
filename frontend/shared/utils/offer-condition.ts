import type { Filter, FilterRequestDto } from '~~/shared/api-client'

/**
 * Offer conditions of front-api (`ProductCondition`). Readers know two buckets: new, and second-hand, which is
 * every condition other than `NEW`, refurbished included (GOU-4578, GOU-4579).
 *
 * Conditions are read as plain strings: each generated DTO has its own condition enum, and the search filters
 * and facets carry no enum at all.
 */
export const OFFER_CONDITIONS: readonly string[] = [
  'NEW',
  'OCCASION',
  'REFURBISHED',
]

/** Field of the offer conditions in the search filters and facets. */
export const OFFER_CONDITION_FIELD = 'price.conditions'

/** Condition that stands for the whole second-hand bucket in the filters, the links and the facets. */
const SECOND_HAND_CONDITION = 'OCCASION'
const SECOND_HAND_CONDITIONS = OFFER_CONDITIONS.filter(
  condition => condition !== 'NEW'
)

export type OfferBucket = 'new' | 'occasion'

/** Bucket of a condition, or null when the offer has none: it belongs to neither. */
export const resolveOfferBucket = (
  condition: string | null | undefined
): OfferBucket | null => {
  const normalized = condition?.trim().toUpperCase()
  if (!normalized) {
    return null
  }
  return normalized === 'NEW' ? 'new' : 'occasion'
}

export const isRefurbished = (condition: string | null | undefined): boolean =>
  condition === 'REFURBISHED'

/**
 * Offers of a bucket. front-api indexes `offersByCondition` by exact condition, each list cheapest first: the
 * second-hand lists are merged in the same order.
 *
 * An offer whose merchant changes its state from used to refurbished is served under both for up to two days
 * (GOU-4580): the same page is one offer, the refurbished one.
 */
export const offersOfBucket = <
  T extends { price?: number | null; url?: string | null },
>(
  offersByCondition: Record<string, T[]> | null | undefined,
  bucket: OfferBucket
): T[] => {
  const lists = Object.entries(offersByCondition ?? {})
    .filter(
      ([condition, offers]) =>
        resolveOfferBucket(condition) === bucket && Array.isArray(offers)
    )
    .sort(([a], [b]) => Number(isRefurbished(b)) - Number(isRefurbished(a)))
    .map(([, offers]) => offers)

  if (lists.length < 2) {
    return lists[0] ?? []
  }

  const urls = new Set<string>()
  return lists
    .flat()
    .filter(({ url }) => !url || (!urls.has(url) && Boolean(urls.add(url))))
    .sort((a, b) => (a.price ?? Infinity) - (b.price ?? Infinity))
}

/** Key of a condition facet: the second-hand conditions share the one the filters send. */
export const resolveConditionFacetKey = (condition: string): string =>
  resolveOfferBucket(condition) === 'occasion'
    ? SECOND_HAND_CONDITION
    : condition

const widenSecondHandFilter = (filter: Filter): Filter =>
  filter?.field === OFFER_CONDITION_FIELD &&
  filter.operator === 'term' &&
  Array.isArray(filter.terms) &&
  filter.terms.some(
    term => typeof term === 'string' && resolveOfferBucket(term) === 'occasion'
  )
    ? {
        ...filter,
        terms: [...new Set([...filter.terms, ...SECOND_HAND_CONDITIONS])],
      }
    : filter

/**
 * Makes the « occasion » filter match every second-hand condition. The pages and their links only carry
 * `OCCASION`, while front-api compares exact terms (several terms of a filter are alternatives): the server
 * routes widen the filter just before the search, so links shared before `REFURBISHED` existed follow too.
 * The body comes from the browser unchecked: what is not a filter is left to front-api to refuse.
 */
export const widenSecondHandFilters = (
  request: FilterRequestDto | undefined
): FilterRequestDto | undefined =>
  request && {
    ...request,
    ...(Array.isArray(request.filters) && {
      filters: request.filters.map(widenSecondHandFilter),
    }),
    ...(Array.isArray(request.filterGroups) && {
      filterGroups: request.filterGroups.map(group => ({
        ...group,
        ...(Array.isArray(group?.must) && {
          must: group.must.map(widenSecondHandFilter),
        }),
        ...(Array.isArray(group?.should) && {
          should: group.should.map(widenSecondHandFilter),
        }),
      })),
    }),
  }
