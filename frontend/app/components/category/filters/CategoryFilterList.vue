<template>
  <div :class="['category-filter-list', `category-filter-list--${mode}`]">
    <!-- Grid Mode (Mobile Drawer) -->
    <template v-if="mode === 'grid'">
      <component
        :is="resolveComponent(field)"
        v-for="(field, index) in fields"
        :key="field.mapping ?? field.title ?? index"
        :field="field"
        :aggregation="aggregations[field.mapping ?? '']"
        :baseline-aggregation="baselineAggregations[field.mapping ?? '']"
        :model-value="findActiveFilter(field.mapping)"
        :hide-title="hideTitles || undefined"
        class="category-filter-list__item"
        @update:model-value="onFilterChange(field, $event)"
      />
    </template>

    <!-- Bar Mode (Desktop) -->
    <template v-else-if="mode === 'bar'">
      <div
        v-for="(field, index) in fields"
        :key="field.mapping ?? field.title ?? index"
      >
        <v-menu
          :close-on-content-click="false"
          location="bottom start"
          offset="8"
        >
          <template #activator="{ props: menuProps }">
            <v-btn
              v-bind="menuProps"
              variant="tonal"
              :color="isFilterActive(field.mapping) ? 'primary' : undefined"
              class="category-filter-list__bar-btn"
              prepend-icon="mdi-filter-variant"
              rounded="pill"
            >
              {{ field.title }}
              <v-badge
                v-if="isFilterActive(field.mapping)"
                dot
                color="primary"
                inline
                class="ms-2"
              />
              <v-icon icon="mdi-chevron-down" end size="small" />
            </v-btn>
          </template>

          <v-card
            min-width="300"
            max-width="400"
            class="pa-4"
            rounded="xl"
            elevation="3"
          >
            <component
              :is="resolveComponent(field)"
              :field="field"
              :aggregation="aggregations[field.mapping ?? '']"
              :baseline-aggregation="baselineAggregations[field.mapping ?? '']"
              :model-value="findActiveFilter(field.mapping)"
              @update:model-value="onFilterChange(field, $event)"
            />
          </v-card>
        </v-menu>
      </div>
    </template>

    <!-- Row Mode (Legacy/Fallback) -->
    <template v-else>
      <v-row density="comfortable" class="category-filter-list__row">
        <v-col
          v-for="(field, index) in fields"
          :key="field.mapping ?? field.title ?? index"
          cols="12"
          sm="6"
          class="category-filter-list__col"
        >
          <component
            :is="resolveComponent(field)"
            :field="field"
            :aggregation="aggregations[field.mapping ?? '']"
            :baseline-aggregation="baselineAggregations[field.mapping ?? '']"
            :model-value="findActiveFilter(field.mapping)"
            @update:model-value="onFilterChange(field, $event)"
          />
        </v-col>
      </v-row>
    </template>
  </div>
</template>

<script setup lang="ts">
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  Filter,
} from '~~/shared/api-client'
import CategoryFilterNumeric from './CategoryFilterNumeric.vue'
import CategoryFilterCompetition from './CategoryFilterCompetition.vue'
import CategoryFilterTerms from './CategoryFilterTerms.vue'

const props = withDefaults(
  defineProps<{
    fields: FieldMetadataDto[]
    aggregations: Record<string, AggregationResponseDto>
    baselineAggregations?: Record<string, AggregationResponseDto>
    activeFilters: Filter[]
    mode?: 'grid' | 'row' | 'bar'
    /** The block around the list already names its only field (grid mode). */
    hideTitles?: boolean
  }>(),
  {
    baselineAggregations: () => ({}) as Record<string, AggregationResponseDto>,
    mode: 'grid',
    hideTitles: false,
  }
)

const emit = defineEmits<{
  'update-range': [field: string, payload: { min?: number; max?: number }]
  'update-terms': [field: string, terms: string[]]
}>()

const resolveComponent = (field: FieldMetadataDto) => {
  if (field.mapping === 'offersCount') {
    return CategoryFilterCompetition
  }

  return field.valueType === 'numeric'
    ? CategoryFilterNumeric
    : CategoryFilterTerms
}

const findActiveFilter = (field?: string | null) => {
  return props.activeFilters.find(filter => filter.field === field) ?? null
}

const isFilterActive = (field?: string | null): boolean => {
  return !!findActiveFilter(field)
}

const onFilterChange = (field: FieldMetadataDto, filter: Filter | null) => {
  const mapping = field.mapping
  if (!mapping) {
    return
  }

  if (!filter) {
    if (field.valueType === 'numeric') {
      emit('update-range', mapping, { min: undefined, max: undefined })
    } else {
      emit('update-terms', mapping, [])
    }
    return
  }

  if (filter.operator === 'range') {
    emit('update-range', mapping, { min: filter.min, max: filter.max })
    return
  }

  emit('update-terms', mapping, filter.terms ?? [])
}
</script>

<style scoped lang="sass">
.category-filter-list
  display: flex
  flex-direction: column
  gap: var(--space-24)

  &--grid
    display: grid
    grid-template-columns: repeat(auto-fit, minmax(min(280px, 100%), 1fr))
    align-items: stretch

  &--bar
    flex-direction: row
    flex-wrap: wrap
    gap: var(--space-12)
    align-items: center
    justify-content: center


  &--row
    display: block

  &__row
    align-items: stretch

  &__col
    min-width: 480px

  &__item
    display: flex
    flex-direction: column
    min-width: 0

  &__bar-btn
    text-transform: none
    font-weight: 600
    letter-spacing: 0

  &__search-toggle
    align-items: center
    :deep(.v-btn)
      text-transform: none
      font-weight: 600
      padding-inline: var(--space-16)
</style>
