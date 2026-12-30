<template>
  <div class="category-results-toolbar">
    <v-progress-linear
      v-if="loading"
      class="category-results-toolbar__loading"
      color="primary"
      indeterminate
      height="2"
      data-testid="results-toolbar-loading"
    />

    <div
      class="category-results-toolbar__section category-results-toolbar__section--left"
    >
      <v-btn
        v-if="showFiltersButton"
        :id="FILTERS_DRAWER_BUTTON_ID"
        :class="breakpointClasses.mobileOnly"
        color="primary"
        variant="flat"
        prepend-icon="mdi-filter-variant"
        data-testid="results-toolbar-filter-button"
        :aria-label="t('category.products.openFilters')"
        @click="emit('toggle-filters')"
      >
        {{ t('category.products.openFilters') }}
        <v-badge
          v-if="filtersCount"
          :content="filtersCount"
          color="primary"
          inline
          class="ms-2"
        />
      </v-btn>

      <v-btn
        v-if="showReopenButton"
        :id="FILTERS_REOPEN_BUTTON_ID"
        :class="breakpointClasses.desktopInlineFlex"
        color="action-secondary"
        variant="outlined"
        prepend-icon="mdi-filter-variant"
        data-testid="results-toolbar-reopen-filters"
        @click="emit('reopen-filters')"
      >
        {{ t('category.products.openFilters') }}
      </v-btn>

      <CategoryResultsCount v-if="showResultsCount" :count="resultsCount" />

      <v-chip
        v-if="activeFiltersCount"
        class="category-results-toolbar__active-count"
        :class="showFiltersButton ? breakpointClasses.desktopInlineFlex : null"
        color="action-secondary"
        variant="outlined"
        size="small"
        prepend-icon="mdi-filter-check-outline"
        data-testid="results-toolbar-active-count"
      >
        {{ activeFiltersCount }}
      </v-chip>

      <div v-if="showSort" class="category-results-toolbar__sort">
        <div class="category-results-toolbar__sort-select">
          <v-tooltip
            location="bottom"
            :text="t('category.products.tooltips.sortField')"
          >
            <template #activator="{ props: sortSelectProps }">
              <v-select
                v-bind="sortSelectProps"
                :model-value="sortField"
                :items="sortItems"
                :label="t('category.products.sortLabel')"
                item-title="title"
                item-value="value"
                clearable
                :disabled="!hasSortItems"
                hide-details
                density="comfortable"
                data-testid="results-toolbar-sort-select"
                :menu-props="{
                  contentClass: 'category-results-toolbar__sort-menu',
                }"
                @update:model-value="emit('update:sortField', $event)"
              />
            </template>
          </v-tooltip>
        </div>
        <v-btn-toggle
          v-model="internalSortOrder"
          class="category-results-toolbar__sort-order"
          density="comfortable"
          data-testid="results-toolbar-sort-order"
        >
          <v-btn value="asc" :aria-label="t('category.products.sortOrderAsc')">
            <v-icon icon="mdi-sort-ascending" />
            <v-tooltip
              activator="parent"
              location="bottom"
              :text="t('category.products.tooltips.sortAscending')"
            />
          </v-btn>
          <v-btn
            value="desc"
            :aria-label="t('category.products.sortOrderDesc')"
          >
            <v-icon icon="mdi-sort-descending" />
            <v-tooltip
              activator="parent"
              location="bottom"
              :text="t('category.products.tooltips.sortDescending')"
            />
          </v-btn>
        </v-btn-toggle>
      </div>
    </div>

    <div
      v-if="showViewToggle || $slots.activeFilters"
      class="category-results-toolbar__section category-results-toolbar__section--right"
      :class="$slots.activeFilters ? undefined : breakpointClasses.desktopFlex"
    >
      <v-btn-toggle
        v-if="showViewToggle"
        v-model="internalViewMode"
        mandatory
        class="category-results-toolbar__view-toggle"
        :class="breakpointClasses.desktopInlineFlex"
        data-testid="results-toolbar-view-toggle"
      >
        <v-btn value="cards" :aria-label="t('category.products.viewCards')">
          <v-icon icon="mdi-view-grid" />
          <v-tooltip
            activator="parent"
            location="bottom"
            :text="t('category.products.tooltips.viewCards')"
          />
        </v-btn>
        <v-btn value="list" :aria-label="t('category.products.viewList')">
          <v-icon icon="mdi-view-list" />
          <v-tooltip
            activator="parent"
            location="bottom"
            :text="t('category.products.tooltips.viewList')"
          />
        </v-btn>
        <v-btn value="table" :aria-label="t('category.products.viewTable')">
          <v-icon icon="mdi-table" />
          <v-tooltip
            activator="parent"
            location="bottom"
            :text="t('category.products.tooltips.viewTable')"
          />
        </v-btn>
      </v-btn-toggle>

      <div
        v-if="$slots.activeFilters"
        class="category-results-toolbar__active-filters"
      >
        <slot name="activeFilters" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { CategoryViewMode } from '~/utils/_category-filter-state'
import CategoryResultsCount from '~/components/category/CategoryResultsCount.vue'
import {
  FILTERS_DRAWER_BUTTON_ID,
  FILTERS_REOPEN_BUTTON_ID,
} from '~~/shared/constants/category-filters'

type SortItem = {
  title: string
  value: string
}

type SortGroupItem =
  | {
      type: 'subheader'
      title: string
    }
  | {
      type: 'divider'
    }

type SortOption = SortItem | SortGroupItem

/**
 * List bar of the category and search pages (DA phase 4, GOU-4708): one line,
 * filters, count and sort. The page renders `CategoryResultsNote` under its
 * list, which carries the ranking criteria link (art. D111-6 C. conso).
 */
const props = withDefaults(
  defineProps<{
    /**
     * Vuetify breakpoint from which the desktop controls show. The media query
     * decides, not a `useDisplay()` flag: the server renders the same HTML for
     * every device (GOU-5597), and a flag that changes in the browser made the
     * toolbar jump at hydration (GOU-3204).
     */
    desktopBreakpoint?: 'md' | 'lg'
    resultsCount: number
    viewMode: CategoryViewMode
    sortItems: SortOption[]
    sortField: string | null
    sortOrder: 'asc' | 'desc'
    showSort?: boolean
    showViewToggle?: boolean
    showResultsCount?: boolean
    showFiltersButton?: boolean
    /** Desktop button that brings the collapsed filters column back. */
    showReopenButton?: boolean
    filtersCount?: number
    activeFiltersCount?: number
    loading?: boolean
  }>(),
  {
    desktopBreakpoint: 'lg',
    showSort: true,
    showViewToggle: true,
    showResultsCount: true,
    showFiltersButton: false,
    showReopenButton: false,
    filtersCount: 0,
    activeFiltersCount: 0,
    loading: false,
  }
)

const emit = defineEmits<{
  'toggle-filters': []
  'reopen-filters': []
  'update:sortField': [string | null]
  'update:sortOrder': ['asc' | 'desc']
  'update:viewMode': [CategoryViewMode]
}>()

const { t } = useI18n()

// Written out so the Vuetify utility guard (tests/vuetify-utilities.spec.ts) sees them.
const BREAKPOINT_CLASSES = {
  md: {
    mobileOnly: 'd-md-none',
    desktopFlex: 'd-none d-md-flex',
    desktopInlineFlex: 'd-none d-md-inline-flex',
  },
  lg: {
    mobileOnly: 'd-lg-none',
    desktopFlex: 'd-none d-lg-flex',
    desktopInlineFlex: 'd-none d-lg-inline-flex',
  },
} as const

const breakpointClasses = computed(
  () => BREAKPOINT_CLASSES[props.desktopBreakpoint]
)

const internalViewMode = computed({
  get: () => props.viewMode,
  set: value => emit('update:viewMode', value),
})

const internalSortOrder = computed({
  get: () => props.sortOrder,
  set: value => emit('update:sortOrder', value),
})

const availableSortItems = computed(() =>
  props.sortItems.filter(
    (item): item is SortItem => 'value' in item && Boolean(item.value)
  )
)

const hasSortItems = computed(() => availableSortItems.value.length > 0)
</script>

<style scoped lang="sass">
// One line on an opaque page surface, a rule under it (GOU-4708).
.category-results-toolbar
  position: sticky
  top: 76px
  z-index: 4
  display: flex
  flex-wrap: wrap
  align-items: center
  gap: var(--space-8)
  margin-bottom: var(--space-12)
  width: 100%
  background: rgb(var(--v-theme-surface-page))
  padding: var(--space-8) var(--space-12)
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

  // The paragraph margin of the count pushed it off the centre of the row.
  :deep(.category-page__results-count)
    margin: 0
    white-space: nowrap

  &__loading
    position: absolute
    inset-inline: 0
    top: 0
    border-radius: var(--radius-card, 8px) var(--radius-card, 8px) 0 0
    overflow: hidden

  &__section
    display: flex
    flex-wrap: wrap
    align-items: center
    gap: var(--space-12)

  &__section--left
    flex: 1 1 auto
    flex-wrap: nowrap
    justify-content: flex-start
    gap: var(--space-8)
    min-width: 0

  &__section--right
    justify-content: flex-end

  &__sort
    display: flex
    flex-wrap: nowrap
    align-items: center
    gap: var(--space-8)

  // A width that shows "Score d'impact", with a floor: a select without one shrank to 47 px, label and value
  // hidden (GOU-4706).
  &__sort-select
    flex: 0 1 260px
    min-width: 200px

  &__sort-order
    flex-shrink: 0
    overflow: visible
    border-radius: var(--radius-control, 8px)
    border: 1px solid rgba(var(--v-theme-border-primary), 0.15)
    background: rgba(var(--v-theme-surface-page), 0.4)

  &__view-toggle
    border-radius: var(--radius-control, 8px)
    border: 1px solid rgba(var(--v-theme-border-primary), 0.15)
    background: rgba(var(--v-theme-surface-page), 0.4)

  &__active-count
    font-weight: 700

  &__active-filters
    max-width: min(42vw, 520px)
    min-width: 0
    overflow: hidden

    :deep(.category-active-filters)
      gap: var(--space-4)

    :deep(.category-active-filters__list)
      max-height: 2.5rem
      overflow: hidden

// Under the desktop breakpoint, the scoped `display: flex` outranked `d-none`: an empty row (GOU-4714).
@media (max-width: 839.98px)
  .category-results-toolbar__section--right.d-md-flex
    display: none

@media (max-width: 1144.98px)
  .category-results-toolbar__section--right.d-lg-flex
    display: none

@media (min-width: 960px)
  .category-results-toolbar
    display: grid
    grid-template-columns: minmax(0, 1fr) auto

  .category-results-toolbar__section
    flex-wrap: nowrap

// Mobile: Filters, count and sort fit 360 px without a filter; the order toggle and the clear
// icon of the select stay on the desktop bar, as on the approved mock-up (GOU-4593).
@media (max-width: 959px)
  .category-results-toolbar
    top: 64px
    margin-inline: calc(-1 * var(--space-12))
    width: calc(100% + 2 * var(--space-12))

  .category-results-toolbar__section--left
    flex-wrap: wrap

  // A fixed basis: the sort options load after hydration, so a width taken from the
  // selected label would grow at hydration (GOU-3204). It is also the floor: with less room,
  // beside the badge of the filters at 360 px, the sort takes its own line (GOU-5646).
  .category-results-toolbar__sort
    flex: 1 1 112px
    max-width: 360px
    margin-inline-start: auto

  .category-results-toolbar__sort-select
    flex: 1 1 auto
    min-width: 0

  .category-results-toolbar__sort-order,
  .category-results-toolbar__sort-select :deep(.v-field__clearable)
    display: none

  // Active filters, when the page gives them, go on a second line.
  .category-results-toolbar__section--right
    flex: 1 1 100%

  .category-results-toolbar__active-filters
    max-width: 100%

  .category-results-toolbar [data-testid='results-toolbar-filter-button']
    min-width: 0
    padding-inline: var(--space-12)

:deep(.category-results-toolbar__sort-menu .v-list-subheader)
  font-size: 0.7rem
  font-weight: 700
  letter-spacing: 0.08em
  text-transform: uppercase
  color: rgb(var(--v-theme-text-tertiary))

:deep(.category-results-toolbar__sort-menu .v-divider)
  margin: var(--space-4) 0
</style>
