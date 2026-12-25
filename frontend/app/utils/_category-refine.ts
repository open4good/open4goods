import type {
  Filter,
  FilterRequestDto,
  RefineGroupDto,
  RefineOptionDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'
import { OFFER_CONDITION_FIELD } from '~~/shared/utils/offer-condition'

import { mergeFilterRequests } from './_merge-filter-requests'
import { refineFieldKey } from './_refine-fields'
import {
  areFiltersEquivalent,
  buildFilterRequestFromCriteria,
  buildFilterRequestFromSubsets,
  mergeFiltersWithoutDuplicates,
} from './_subset-to-filters'

/** What the visitor chose on a category page, as the address holds it. */
export interface RefineState {
  filters: Filter[]
  subsetIds: string[]
}

/** Page of a sub-category or of its parent, opened with the choices to keep. */
export interface RefinePage {
  href: string
  /** Null for the parent category. */
  subCategoryId: string | null
  /** The page the visitor is on. */
  current: boolean
  state: RefineState
}

export interface RefineChoice {
  /** Unique in the column, also the name of its count. */
  key: string
  label: string
  hint: string | null
  active: boolean
  /** The page of a sub-category, or a filter applied in place. */
  link: Omit<RefinePage, 'state'> | null
  /** State once the choice is made, without the previous choice of the group. */
  state: RefineState
  /** Filters of the number shown with the choice. */
  countFilters: FilterRequestDto | undefined
}

export interface RefineGroup {
  id: string
  title: string
  layout: 'tiles' | 'rows'
  helpLink: { label: string; url: string } | null
  choices: RefineChoice[]
  /** State without any choice of the group: second click on a choice, « Toutes les tailles ». */
  clearedState: RefineState
  /** The parent category, on the page of one of the choices. */
  parentHref: string | null
  /** Filter for the values no choice covers. */
  other: { label: string; key: string } | null
}

export interface RefineColumn {
  groups: RefineGroup[]
  /** Fields the groups already offer, not repeated in the other filters. */
  keys: string[]
}

type RefineCategory = Pick<
  VerticalConfigFullDto,
  'refineGroups' | 'subCategories' | 'subsets' | 'verticalHomeUrl'
>

interface RefineInput {
  category: RefineCategory
  activeSubCategoryId: string | null
  state: RefineState
  conditionLabels: { new: string; used: string }
}

/** A choice of the configuration with what it filters on. */
interface ResolvedOption {
  id: string
  label: string
  hint: string | null
  filters: Filter[]
  subsetId: string | null
  subCategory: { id: string; slug: string } | null
}

interface ResolvedGroup {
  config: RefineGroupDto
  options: ResolvedOption[]
  keys: Set<string>
}

/** « 500 à 1 000 € » breaks after « à », never inside the amount. */
const keepNumbersWhole = (label: string) =>
  label.replace(/([\d<>≤≥]) (?=[\d€])/g, '$1\u00a0')

const resolveOption = (
  category: RefineCategory,
  option: RefineOptionDto
): ResolvedOption | null => {
  const subCategory = category.subCategories?.find(
    ({ id }) => id && id === option.subCategory
  )
  const subset = category.subsets?.find(({ id }) => id && id === option.subset)
  const id = subCategory?.id ?? subset?.id
  const filters =
    buildFilterRequestFromCriteria(
      subCategory?.activatedFilters ?? subset?.criterias ?? []
    ).filters ?? []

  if (
    !id ||
    !option.label ||
    !filters.length ||
    (subCategory && !subCategory.slug)
  ) {
    return null
  }

  return {
    id,
    label: keepNumbersWhole(option.label),
    hint: option.hint ?? null,
    filters,
    subsetId: subCategory ? null : id,
    subCategory: subCategory?.slug ? { id, slug: subCategory.slug } : null,
  }
}

const conditionOptions = (
  labels: RefineInput['conditionLabels']
): ResolvedOption[] =>
  [
    { id: 'NEW', label: labels.new },
    { id: 'OCCASION', label: labels.used },
  ].map(({ id, label }) => ({
    id,
    label,
    hint: null,
    filters: [{ field: OFFER_CONDITION_FIELD, operator: 'term', terms: [id] }],
    subsetId: null,
    subCategory: null,
  }))

/**
 * Fields a group decides on: the one it opens for the other values, else those most of its choices share. A choice can
 * carry one more field (« Pose libre » asks for 9 place settings): that field stays a filter of its own.
 */
const resolveGroupKeys = (
  group: RefineGroupDto,
  options: ResolvedOption[]
): Set<string> => {
  if (group.other?.field) {
    return new Set([group.other.field])
  }

  const uses = options.flatMap(option => [
    ...new Set(option.filters.map(filter => refineFieldKey(filter.field))),
  ])
  const shared = Math.min(2, options.length)
  return new Set(
    uses.filter(key => uses.filter(use => use === key).length >= shared)
  )
}

const includesFilter = (filters: Filter[], candidate: Filter) =>
  filters.some(filter => areFiltersEquivalent(filter, candidate))

const isChosen = (option: ResolvedOption, state: RefineState): boolean =>
  option.subsetId
    ? state.subsetIds.includes(option.subsetId)
    : option.filters.every(filter => includesFilter(state.filters, filter))

/** Builds the groups of the « Affiner votre choix » column (GOU-5128) for a page and the choices made on it. */
export const buildRefineColumn = ({
  category,
  activeSubCategoryId,
  state,
  conditionLabels,
}: RefineInput): RefineColumn => {
  const resolved = (category.refineGroups ?? [])
    .map((config): ResolvedGroup => {
      const options =
        config.type === 'condition'
          ? conditionOptions(conditionLabels)
          : (config.options ?? [])
              .map(option => resolveOption(category, option))
              .filter(option => option !== null)
      return { config, options, keys: resolveGroupKeys(config, options) }
    })
    .filter(({ config, options }) => config.id && options.length)

  const homeHref = category.verticalHomeUrl
    ? `/${category.verticalHomeUrl}`
    : null

  /** Drops the choice of a group, whatever made it: a choice, a filter or an older subset on the same field. */
  const withoutGroup = (group: ResolvedGroup): RefineState => {
    // Two groups can share a field (the cooling and the volume of the fridges): the other one keeps its choice.
    const keptByOthers = resolved
      .filter(other => other !== group)
      .flatMap(other => other.options)
      .filter(option => !option.subsetId && isChosen(option, state))
      .flatMap(option => option.filters)
    const ownFilters = group.options
      .filter(option => !option.subsetId && isChosen(option, state))
      .flatMap(option => option.filters)

    return {
      filters: state.filters.filter(
        filter =>
          includesFilter(keptByOthers, filter) ||
          !(
            group.keys.has(refineFieldKey(filter.field)) ||
            includesFilter(ownFilters, filter)
          )
      ),
      subsetIds: state.subsetIds.filter(id => {
        const criterias =
          category.subsets?.find(subset => subset.id === id)?.criterias ?? []
        return !(
          group.options.some(option => option.subsetId === id) ||
          (criterias.length > 0 &&
            criterias.every(({ field }) =>
              group.keys.has(refineFieldKey(field))
            ))
        )
      }),
    }
  }

  const toFilterRequest = (
    base: Filter[],
    { filters, subsetIds }: RefineState
  ) =>
    mergeFilterRequests(
      { filters: base },
      mergeFilterRequests(
        buildFilterRequestFromSubsets(category.subsets ?? [], subsetIds),
        { filters }
      )
    )

  const pageFilters =
    buildFilterRequestFromCriteria(
      category.subCategories?.find(({ id }) => id === activeSubCategoryId)
        ?.activatedFilters ?? []
    ).filters ?? []

  const groups = resolved.map((group): RefineGroup => {
    const { config, options } = group
    const isPageGroup =
      activeSubCategoryId !== null &&
      options.some(option => option.subCategory?.id === activeSubCategoryId)
    // The choices of the category page, and those of the group a sub-category page belongs to, open pages.
    const opensPages = activeSubCategoryId === null || isPageGroup
    const clearedState = withoutGroup(group)

    return {
      id: config.id ?? '',
      title: config.title ?? '',
      layout: config.layout === 'rows' ? 'rows' : 'tiles',
      helpLink:
        config.helpLink?.url && config.helpLink.label
          ? { label: config.helpLink.label, url: config.helpLink.url }
          : null,
      clearedState,
      parentHref: isPageGroup ? homeHref : null,
      other:
        !isPageGroup && config.other?.field && config.other.label
          ? { label: config.other.label, key: config.other.field }
          : null,
      choices: options.map((option): RefineChoice => {
        const link =
          option.subCategory && opensPages && homeHref
            ? {
                href: `${homeHref}/${option.subCategory.slug}`,
                subCategoryId: option.id,
                current: option.id === activeSubCategoryId,
              }
            : null
        const nextState: RefineState = option.subsetId
          ? {
              ...clearedState,
              subsetIds: [...clearedState.subsetIds, option.subsetId],
            }
          : {
              ...clearedState,
              filters: mergeFiltersWithoutDuplicates(
                clearedState.filters,
                option.filters
              ),
            }

        return {
          key: `${config.id}:${option.id}`,
          label: keepNumbersWhole(option.label),
          hint: option.hint,
          active: link?.current || (!isPageGroup && isChosen(option, state)),
          link,
          state: link ? clearedState : nextState,
          countFilters: link
            ? toFilterRequest(option.filters, clearedState)
            : toFilterRequest(pageFilters, nextState),
        }
      }),
    }
  })

  return {
    groups,
    keys: [...new Set(resolved.flatMap(({ keys }) => [...keys]))],
  }
}
