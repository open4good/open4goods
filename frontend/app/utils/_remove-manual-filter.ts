import type { Filter } from '~~/shared/api-client'

/**
 * Removes one value of a term filter, or the range filter of a field. A term
 * filter goes away with its last value. The given filters are not mutated.
 */
export const removeManualFilter = (
  filters: Filter[],
  field: string,
  type: 'term' | 'range',
  term: string | null
): Filter[] =>
  filters.flatMap(filter => {
    if (filter.field !== field || filter.operator !== type) {
      return [filter]
    }

    if (type === 'range') {
      return []
    }

    const terms = (filter.terms ?? []).filter(value => value !== term)
    return terms.length ? [{ ...filter, terms }] : []
  })
