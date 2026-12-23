<template>
  <div
    class="category-results-toolbar"
    :class="{ 'category-results-toolbar--compact': compact }"
  >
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

      <CategoryResultsCount v-if="showResultsCount" :count="resultsCount" />

      <v-chip
        v-if="activeFiltersCount"
        class="category-results-toolbar__active-count"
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

      <NuxtLink
        v-if="showSort && !compact"
        class="category-results-toolbar__ranking-link"
        :to="rankingPolicyPath"
        data-testid="results-toolbar-ranking-link"
      >
        <v-icon icon="mdi-information-outline" size="small" />
        {{ t('category.products.rankingPolicyLink') }}
      </NuxtLink>
    </div>

    <div
      v-if="showSearch && !compact"
      class="category-results-toolbar__section category-results-toolbar__section--center"
    >
      <div
        class="category-results-toolbar__search category-results-toolbar__search--v1"
      >
        <v-tooltip
          location="bottom"
          :text="t('category.products.tooltips.search')"
        >
          <template #activator="{ props: searchProps }">
            <v-text-field
              v-bind="searchProps"
              :model-value="searchTerm"
              :label="t('category.products.searchPlaceholder')"
              prepend-inner-icon="mdi-magnify"
              clearable
              hide-details
              density="comfortable"
              class="category-results-toolbar__search-input"
              data-testid="results-toolbar-search-input"
              @update:model-value="emit('update:searchTerm', $event)"
            />
          </template>
        </v-tooltip>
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
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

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

const props = withDefaults(
  defineProps<{
    /**
     * Vuetify breakpoint from which the desktop controls show. The media query
     * decides, not a `useDisplay()` flag: the server only guesses the device
     * from the User-Agent, and a guess that differs from the viewport made the
     * toolbar jump at hydration (GOU-3204).
     */
    desktopBreakpoint?: 'md' | 'lg'
    resultsCount: number
    viewMode: CategoryViewMode
    sortItems: SortOption[]
    sortField: string | null
    sortOrder: 'asc' | 'desc'
    searchTerm?: string
    showSearch?: boolean
    showSort?: boolean
    showViewToggle?: boolean
    showResultsCount?: boolean
    showFiltersButton?: boolean
    filtersCount?: number
    activeFiltersCount?: number
    loading?: boolean
    /**
     * DA phase 4 list bar (GOU-4708): one line (filters, count, sort), no search
     * field and no ranking link. The page then renders `CategoryResultsNote`
     * under the list, which carries that link (art. D111-6 C. conso).
     */
    compact?: boolean
  }>(),
  {
    desktopBreakpoint: 'lg',
    searchTerm: '',
    showSearch: true,
    showSort: true,
    showViewToggle: true,
    showResultsCount: true,
    showFiltersButton: false,
    filtersCount: 0,
    activeFiltersCount: 0,
    loading: false,
    compact: false,
  }
)

const emit = defineEmits<{
  'toggle-filters': []
  'update:searchTerm': [string]
  'update:sortField': [string | null]
  'update:sortOrder': ['asc' | 'desc']
  'update:viewMode': [CategoryViewMode]
}>()

const { t, locale } = useI18n()

// Ranking criteria page (art. D111-6 C. conso), linked next to the sort control.
const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath(
    'ranking-and-listing',
    normalizeLocale(locale.value)
  )
)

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
.category-results-toolbar
  position: sticky
  top: 76px
  z-index: 4
  display: flex
  flex-direction: column
  gap: var(--space-12)
  margin-bottom: var(--space-16)
  width: 100%
  background: rgba(var(--v-theme-surface-page), 0.96)
  padding: var(--space-12)
  border-radius: var(--radius-card, 8px)
  border: 1px solid rgba(var(--v-theme-border-subtle), 0.32)
  box-shadow: var(--shadow-2, 0 10px 24px -20px rgba(var(--v-theme-shadow-primary-600), 0.36))
  backdrop-filter: blur(10px)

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
    justify-content: flex-start

  &__section--center
    justify-content: center
    flex-grow: 1

  &__section--right
    justify-content: flex-end

  &__sort
    display: flex
    flex-wrap: nowrap
    align-items: center
    gap: var(--space-8)

  // A floor: the grid column of the desktop toolbar gives its free room to the search, and a
  // select without one shrank to 47 px, label and value hidden (GOU-4706).
  &__sort-select
    flex: 0 1 220px
    min-width: 200px

  &__sort-order
    flex-shrink: 0
    overflow: visible
    border-radius: var(--radius-control, 8px)
    border: 1px solid rgba(var(--v-theme-border-primary), 0.15)
    background: rgba(var(--v-theme-surface-page), 0.4)

  &__ranking-link
    display: inline-flex
    align-items: center
    gap: var(--space-4)
    font-size: 0.8125rem
    color: rgb(var(--v-theme-text-secondary))
    text-decoration: underline
    text-underline-offset: 2px

    &:hover,
    &:focus-visible
      color: rgb(var(--v-theme-action-secondary))

  &__search
    flex: 1 1 100%
    min-width: 0
    max-width: 520px

  &__search-input
    width: 100%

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

@media (min-width: 960px)
  .category-results-toolbar
    display: grid
    grid-template-columns: minmax(280px, auto) minmax(260px, 1fr) auto
    align-items: center
    gap: var(--space-12)

  .category-results-toolbar__section
    flex-wrap: nowrap

  .category-results-toolbar__section--center
    justify-content: center

  .category-results-toolbar__section--right
    justify-content: flex-end

  .category-results-toolbar__search
    flex: 0 1 460px

@media (max-width: 959px)
  .category-results-toolbar
    position: sticky
    top: 64px
    border-radius: 0
    margin-inline: calc(-1 * var(--space-12))
    width: calc(100% + 2 * var(--space-12))

  .category-results-toolbar__section--center
    justify-content: center

  .category-results-toolbar__section--right
    justify-content: flex-end

  // Full row: the sort options load after hydration, so a width taken from the
  // selected label would grow at hydration (GOU-3204).
  .category-results-toolbar__sort
    flex: 1 1 100%
    width: auto

  .category-results-toolbar__sort-select
    flex: 1 1 auto
    min-width: 130px

  .category-results-toolbar__active-filters
    max-width: 100%

// Compact bar (GOU-4708): one line on an opaque page surface, a rule under it.
.category-results-toolbar--compact
  flex-direction: row
  flex-wrap: wrap
  align-items: center
  gap: var(--space-8)
  margin-bottom: var(--space-12)
  padding: var(--space-8) var(--space-12)
  background: rgb(var(--v-theme-surface-page))
  border: 0
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 0
  box-shadow: none
  backdrop-filter: none

  .category-results-toolbar__section--left
    flex: 1 1 auto
    flex-wrap: nowrap
    gap: var(--space-8)
    min-width: 0

  // The paragraph margin of the count pushed it off the centre of the row.
  :deep(.category-page__results-count)
    margin: 0
    white-space: nowrap

// Under the desktop breakpoint, the scoped `display: flex` outranked `d-none`: an empty row (GOU-4714).
@media (max-width: 839.98px)
  .category-results-toolbar--compact .category-results-toolbar__section--right.d-md-flex
    display: none

@media (max-width: 1144.98px)
  .category-results-toolbar--compact .category-results-toolbar__section--right.d-lg-flex
    display: none

@media (min-width: 960px)
  .category-results-toolbar--compact
    grid-template-columns: minmax(0, 1fr) auto

  // The search column is gone: the select takes a width that shows "Score d'impact".
  .category-results-toolbar--compact .category-results-toolbar__sort-select
    flex-basis: 260px

// Mobile: Filters, count and sort fit 360 px; the order toggle and the clear
// icon of the select stay on the desktop bar, as on the approved mock-up (GOU-4593).
@media (max-width: 959px)
  .category-results-toolbar--compact .category-results-toolbar__sort
    flex: 0 1 168px
    margin-inline-start: auto

  .category-results-toolbar--compact .category-results-toolbar__sort-select
    min-width: 0

  .category-results-toolbar--compact .category-results-toolbar__sort-order,
  .category-results-toolbar--compact .category-results-toolbar__sort-select :deep(.v-field__clearable)
    display: none

  // Active filters, when the page gives them, go on a second line.
  .category-results-toolbar--compact .category-results-toolbar__section--right
    flex: 1 1 100%

  .category-results-toolbar--compact [data-testid='results-toolbar-filter-button']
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

// DA v1 : le libellé de v-field est à l'opacité 0,6 de Vuetify sur un texte à 87 % (2,72:1) → text.tertiary opaque.
.category-results-toolbar__search--v1 :deep(.v-field .v-label)
  opacity: 1
  color: rgb(var(--v-theme-text-tertiary))
</style>
