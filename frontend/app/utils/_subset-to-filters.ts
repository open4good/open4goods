import type {
  Filter,
  FilterGroup,
  FilterRequestDto,
  SubsetCriteria,
  VerticalSubsetDto,
} from '~~/shared/api-client'
import type { DeepReadonly } from 'vue'

const parseNumericValue = (value: string | undefined): number | undefined => {
  if (value == null) {
    return undefined
  }

  const parsed = Number.parseFloat(value)

  return Number.isFinite(parsed) ? parsed : undefined
}

const convertCriteria = (
  criteria: DeepReadonly<SubsetCriteria> | undefined
): Filter | null => {
  if (
    criteria?.field &&
    (criteria.fromPercent != null || criteria.toPercent != null)
  ) {
    return {
      field: criteria.field,
      operator: 'rankingPercentile',
      min: criteria.fromPercent,
      max: criteria.toPercent,
    }
  }

  if (!criteria?.field || !criteria.operator) {
    return null
  }

  if (criteria.operator === 'EQUALS') {
    if (!criteria.value) {
      return null
    }

    return {
      field: criteria.field,
      operator: 'term',
      terms: [criteria.value],
    }
  }

  if (criteria.operator === 'CONTAINS') {
    if (!criteria.value) {
      return null
    }

    return {
      field: criteria.field,
      operator: 'contains',
      terms: [criteria.value],
    }
  }

  const numericValue = parseNumericValue(criteria.value)

  if (numericValue == null) {
    return null
  }

  // Strict operators keep their bound exclusive end to end: LOWER_THAN 8 must
  // not match 8 (GOU-2586). The *_OR_EQUAL operators stay inclusive.
  if (criteria.operator === 'LOWER_THAN') {
    return {
      field: criteria.field,
      operator: 'range',
      max: numericValue,
      maxExclusive: true,
    }
  }

  if (criteria.operator === 'LOWER_THAN_OR_EQUAL') {
    return {
      field: criteria.field,
      operator: 'range',
      max: numericValue,
    }
  }

  if (criteria.operator === 'GREATER_THAN') {
    return {
      field: criteria.field,
      operator: 'range',
      min: numericValue,
      minExclusive: true,
    }
  }

  if (criteria.operator === 'GREATER_THAN_OR_EQUAL') {
    return {
      field: criteria.field,
      operator: 'range',
      min: numericValue,
    }
  }

  return null
}

export const convertSubsetCriteriaToFilters = (
  subset: DeepReadonly<VerticalSubsetDto>
): Filter[] => {
  return convertCriteriaListToFilters(subset.criterias ?? [])
}

export const convertCriteriaListToFilters = (
  criterias: readonly DeepReadonly<SubsetCriteria>[]
): Filter[] => {
  return criterias
    .map(criteria => convertCriteria(criteria))
    .filter((filter): filter is Filter => Boolean(filter))
}

const normalizeTerms = (terms: string[] | undefined): string[] => {
  return (terms ?? []).map(term => `${term}`)
}

const areTermFiltersEqual = (left: Filter, right: Filter): boolean => {
  const leftTerms = normalizeTerms(left.terms)
  const rightTerms = normalizeTerms(right.terms)

  if (leftTerms.length !== rightTerms.length) {
    return false
  }

  const sortedLeft = [...leftTerms].sort()
  const sortedRight = [...rightTerms].sort()

  return sortedLeft.every((value, index) => value === sortedRight[index])
}

const areRangeFiltersEqual = (left: Filter, right: Filter): boolean => {
  return (
    (left.min ?? null) === (right.min ?? null) &&
    (left.max ?? null) === (right.max ?? null) &&
    Boolean(left.minExclusive) === Boolean(right.minExclusive) &&
    Boolean(left.maxExclusive) === Boolean(right.maxExclusive)
  )
}

export const areFiltersEquivalent = (left: Filter, right: Filter): boolean => {
  if (left.field !== right.field || left.operator !== right.operator) {
    return false
  }

  if (left.operator === 'term' && right.operator === 'term') {
    return areTermFiltersEqual(left, right)
  }

  if (left.operator === 'range' && right.operator === 'range') {
    return areRangeFiltersEqual(left, right)
  }

  return false
}

export const mergeFiltersWithoutDuplicates = (
  existing: Filter[],
  additions: Filter[]
): Filter[] => {
  if (!additions.length) {
    return [...existing]
  }

  const merged = [...existing]

  additions.forEach(candidate => {
    if (!merged.some(entry => areFiltersEquivalent(entry, candidate))) {
      merged.push(candidate)
    }
  })

  return merged
}

const mergeRangeClauses = (filters: Filter[]): Filter[] => {
  if (!filters.length) {
    return []
  }

  const mergedRanges = new Map<
    string,
    {
      min?: number
      max?: number
      minExclusive?: boolean
      maxExclusive?: boolean
    }
  >()
  const mergedFilters: Filter[] = []

  for (const filter of filters) {
    if (filter.operator === 'range' && filter.field) {
      const existing = mergedRanges.get(filter.field) ?? {}
      // A bound keeps the exclusivity of the clause it comes from.
      const hasMin = filter.min != null
      const hasMax = filter.max != null
      mergedRanges.set(filter.field, {
        min: hasMin ? filter.min : existing.min,
        max: hasMax ? filter.max : existing.max,
        minExclusive: hasMin ? filter.minExclusive : existing.minExclusive,
        maxExclusive: hasMax ? filter.maxExclusive : existing.maxExclusive,
      })
    } else {
      mergedFilters.push(filter)
    }
  }

  for (const [field, bounds] of mergedRanges.entries()) {
    mergedFilters.push({
      field,
      operator: 'range',
      min: bounds.min,
      max: bounds.max,
      ...(bounds.minExclusive ? { minExclusive: true } : {}),
      ...(bounds.maxExclusive ? { maxExclusive: true } : {}),
    })
  }

  return mergedFilters
}

export const getRemainingSubsetFilters = (
  subset: VerticalSubsetDto | undefined,
  removedIndex: number
): Filter[] => {
  if (!subset) {
    return []
  }

  return convertSubsetCriteriaToFilters(subset).filter(
    (_, index) => index !== removedIndex
  )
}

export const buildFilterRequestFromSubsets = (
  subsets: readonly DeepReadonly<VerticalSubsetDto>[],
  activeSubsetIds: string[]
): FilterRequestDto => {
  const seen = new Set<string>()
  const groupedFilters = new Map<string, Filter[]>()

  activeSubsetIds
    .map(subsetId => subsets.find(candidate => candidate.id === subsetId))
    .filter(
      (subset): subset is DeepReadonly<VerticalSubsetDto> =>
        Boolean(subset) && !seen.has(subset.id) && seen.add(subset.id)
    )
    .forEach(subset => {
      const mergedClauses = mergeRangeClauses(
        convertSubsetCriteriaToFilters(subset)
      )
      if (!mergedClauses.length) {
        return
      }

      const groupKey = subset.group ?? subset.id
      const existingClauses = groupedFilters.get(groupKey) ?? []
      groupedFilters.set(
        groupKey,
        mergeFiltersWithoutDuplicates(existingClauses, mergedClauses)
      )
    })

  const filterGroups: FilterGroup[] = Array.from(groupedFilters.values())
    .map(clauses => ({ should: clauses }))
    .filter(group => Boolean(group.should?.length))

  if (!filterGroups.length) {
    return {}
  }

  return { filterGroups }
}

export const buildFilterRequestFromCriteria = (
  criterias: SubsetCriteria[]
): FilterRequestDto => {
  const filters = mergeRangeClauses(convertCriteriaListToFilters(criterias))

  if (!filters.length) {
    return {}
  }

  return { filters }
}
