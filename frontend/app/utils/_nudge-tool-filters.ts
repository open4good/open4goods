import type {
  Filter,
  FilterRequestDto,
  NudgeToolScoreDto,
} from '~~/shared/api-client'

import type { DeepReadonly } from 'vue'
import { mergeFiltersWithoutDuplicates } from './_subset-to-filters'
import type { LegacyFilterGroup } from './_merge-filter-requests'

export type ProductConditionChoice = 'new' | 'occasion'
export type ProductConditionSelection = ProductConditionChoice[]

const PRODUCT_STATE_FIELD = 'price.conditions'

export const buildConditionFilter = (
  choices: ProductConditionSelection
): Filter | null => {
  if (!choices.length) {
    return null
  }

  const terms = Array.from(
    new Set(choices.map(choice => (choice === 'new' ? 'NEW' : 'OCCASION')))
  )

  return {
    field: PRODUCT_STATE_FIELD,
    operator: 'term',
    terms,
  }
}

export const buildScoreFilters = (
  scores: readonly DeepReadonly<NudgeToolScoreDto>[],
  selectedNames: string[]
): Filter[] => {
  if (!selectedNames.length) {
    return []
  }

  return selectedNames.flatMap((name): Filter[] => {
    const matchedScore = scores.find(candidate => candidate.scoreName === name)
    if (!matchedScore) {
      return []
    }

    if (
      matchedScore.fromPercent != undefined ||
      matchedScore.toPercent != undefined
    ) {
      return [
        {
          field: `scores.${name}.ranking`,
          operator: 'rankingPercentile',
          min: matchedScore.fromPercent,
          max: matchedScore.toPercent,
        },
      ]
    }

    if (!matchedScore.scoreMinValue || matchedScore.disabled) {
      return []
    }

    return [
      {
        field: `scores.${name}.value`,
        operator: 'range',
        min: matchedScore.scoreMinValue,
      },
    ]
  })
}

export const buildNudgeFilterRequest = (
  baseFilters: Filter[],
  conditionFilter: Filter | null,
  scoreFilters: Filter[],
  subsetFilterGroups: LegacyFilterGroup[]
): FilterRequestDto => {
  const withCondition = conditionFilter
    ? mergeFiltersWithoutDuplicates(baseFilters, [conditionFilter])
    : [...baseFilters]

  const enriched = mergeFiltersWithoutDuplicates(withCondition, [
    ...scoreFilters,
  ])
  const filterGroups = subsetFilterGroups
    .map(group => ({
      must: group.must ?? group.filters ?? [],
      should: group.should ?? [],
    }))
    .filter(
      group => (group.must?.length ?? 0) > 0 || (group.should?.length ?? 0) > 0
    )

  return {
    ...(enriched.length ? { filters: enriched } : {}),
    ...(filterGroups.length ? { filterGroups } : {}),
  }
}
