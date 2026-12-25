<template>
  <div class="refine-column" data-testid="refine-column">
    <CategoryRefineGroup
      v-for="group in column.groups"
      :key="group.id"
      class="refine-column__section"
      :group="group"
      :counts="counts"
      :show-other="folds.some(({ key }) => key === group.other?.key)"
      :data-testid="`refine-group-${group.id}`"
      @open="(page, event) => emit('open', page, event)"
      @toggle="state => emit('toggle', state)"
      @other="openFold"
    />

    <CategoryRefineFold
      v-for="{ key, field, title } in folds"
      :key="key"
      :ref="fold => setFoldRef(key, fold)"
      class="refine-column__section refine-column__section--fold"
      :model-value="openFolds.has(key)"
      :title="title"
      :ready="hasAggregations"
      :testid="`refine-fold-${key}`"
      @update:model-value="open => setFold(key, open)"
    >
      <CategoryFilterList
        :fields="[field]"
        v-bind="listProps"
        hide-titles
        @update-range="updateRange"
        @update-terms="updateTerms"
      />
    </CategoryRefineFold>

    <CategoryRefineFold
      v-if="moreSections.length"
      class="refine-column__section refine-column__section--fold"
      :model-value="openFolds.has(MORE_FILTERS)"
      :title="t('category.refine.moreFilters')"
      :ready="hasAggregations"
      testid="refine-fold-more"
      @update:model-value="open => setFold(MORE_FILTERS, open)"
    >
      <div
        v-for="section in moreSections"
        :key="section.title"
        class="refine-column__more"
      >
        <h4 class="refine-column__more-title">{{ section.title }}</h4>
        <CategoryFilterList
          :fields="section.fields"
          v-bind="listProps"
          @update-range="updateRange"
          @update-terms="updateTerms"
        />
      </div>
    </CategoryRefineFold>
  </div>
</template>

<script setup lang="ts">
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  Filter,
  ProductFieldOptionsResponse,
  VerticalConfigFullDto,
} from '~~/shared/api-client'
import {
  buildRefineColumn,
  type RefinePage,
  type RefineState,
} from '~/utils/_category-refine'
import { resolveFilterFieldTitle } from '~/utils/_field-localization'
import { refineFieldKey, type RefineField } from '~/utils/_refine-fields'

import CategoryRefineFold from './CategoryRefineFold.vue'
import CategoryRefineGroup from './CategoryRefineGroup.vue'

// The sliders and the lists of values load when the visitor opens a filter, not with the page.
const CategoryFilterList = defineAsyncComponent(
  () => import('../filters/CategoryFilterList.vue')
)

const props = defineProps<{
  category: VerticalConfigFullDto
  activeSubCategoryId: string | null
  state: RefineState
  /** Folded filters, their values asked with the list by the page. */
  fields: RefineField[]
  /** Whether the visitor sees the column: its numbers are asked only then. */
  visible: boolean
  filterOptions: ProductFieldOptionsResponse | null
  aggregations: AggregationResponseDto[]
  baselineAggregations: AggregationResponseDto[]
}>()

const emit = defineEmits<{
  open: [RefinePage, MouseEvent]
  toggle: [RefineState]
  'update:filters': [Filter[]]
}>()

const { t } = useI18n()

const column = computed(() =>
  buildRefineColumn({
    category: props.category,
    activeSubCategoryId: props.activeSubCategoryId,
    state: props.state,
    conditionLabels: {
      new: t('category.filters.condition.new'),
      used: t('category.filters.condition.used'),
    },
  })
)

const counts = useRefineCounts(
  () => props.category.id,
  () => column.value.groups,
  () => props.visible
)

const byField = (aggregations: AggregationResponseDto[]) =>
  Object.fromEntries(
    aggregations.flatMap(aggregation =>
      aggregation.field ? [[aggregation.field, aggregation]] : []
    )
  ) as Record<string, AggregationResponseDto>

const listProps = computed(() => ({
  aggregations: byField(props.aggregations),
  baselineAggregations: byField(props.baselineAggregations),
  activeFilters: props.state.filters,
}))

const hasAggregations = computed(
  () => props.aggregations.length > 0 || props.baselineAggregations.length > 0
)

/** Without values, a filter would open on an empty block. Until they are there, the filter is shown. */
const isUsable = (mapping: string): boolean => {
  const { aggregations, baselineAggregations } = listProps.value
  return (
    !hasAggregations.value ||
    props.state.filters.some(filter => filter.field === mapping) ||
    [aggregations[mapping], baselineAggregations[mapping]].some(aggregation =>
      aggregation?.buckets?.some(({ count, missing }) => count && !missing)
    )
  )
}

const folds = computed(() => {
  const wanted = new Set([
    ...(props.category.refineFilters ?? []),
    ...column.value.groups.flatMap(({ other }) => other?.key ?? []),
  ])
  return props.fields
    .filter(({ key, field }) => wanted.has(key) && isUsable(field.mapping))
    .map(entry => ({
      ...entry,
      title: resolveFilterFieldTitle(entry.field, t),
    }))
})

const moreSections = computed(() => {
  const offered = new Set([
    ...column.value.keys,
    ...props.fields.map(({ key }) => key),
  ])
  const remaining = (fields: FieldMetadataDto[] | null | undefined) =>
    (fields ?? []).filter(
      ({ mapping }, index, all) =>
        mapping &&
        !offered.has(refineFieldKey(mapping)) &&
        // Same score on another scale.
        !mapping.endsWith('.relativ.value') &&
        all.findIndex(field => field.mapping === mapping) === index &&
        isUsable(mapping)
    )

  return [
    {
      title: t('category.filters.globalTitle'),
      fields: remaining(props.filterOptions?.global),
    },
    {
      title: t('category.filters.impactTitle'),
      fields: remaining(props.filterOptions?.impact),
    },
    {
      title: t('category.filters.technicalTitle'),
      fields: remaining(props.filterOptions?.technical),
    },
  ].filter(({ fields }) => fields.length)
})

const MORE_FILTERS = 'more'
const openFolds = reactive(new Set<string>())
const foldRefs = new Map<string, InstanceType<typeof CategoryRefineFold>>()

const setFoldRef = (key: string, fold: unknown) => {
  if (fold) {
    foldRefs.set(key, fold as InstanceType<typeof CategoryRefineFold>)
  } else {
    foldRefs.delete(key)
  }
}

const setFold = (key: string, open: boolean) => {
  if (open) {
    openFolds.add(key)
  } else {
    openFolds.delete(key)
  }
}

const openFold = async (key: string) => {
  setFold(key, true)
  await nextTick()
  foldRefs.get(key)?.focus()
}

/** A size chosen above and one set here are the same filter, on two fields of the index: the last one wins. */
const replaceFilter = (field: string, next: Filter | null) => {
  const key = refineFieldKey(field)
  emit('update:filters', [
    ...props.state.filters.filter(
      filter => refineFieldKey(filter.field) !== key
    ),
    ...(next ? [next] : []),
  ])
}

const updateRange = (
  field: string,
  { min, max }: { min?: number; max?: number }
) =>
  replaceFilter(
    field,
    min == null && max == null ? null : { field, operator: 'range', min, max }
  )

const updateTerms = (field: string, terms: string[]) =>
  replaceFilter(field, terms.length ? { field, operator: 'term', terms } : null)
</script>

<style scoped lang="sass">
.refine-column
  display: flex
  flex-direction: column

  &__section
    padding-block: var(--space-12)
    border-top: 1px solid rgb(var(--v-theme-border-subtle))

    &--fold
      padding-block: 0

  &__more
    display: flex
    flex-direction: column
    gap: var(--space-16)

  &__more-title
    margin: 0
    font-size: 0.875rem
    font-weight: 700
    color: rgb(var(--v-theme-text-secondary))
</style>
