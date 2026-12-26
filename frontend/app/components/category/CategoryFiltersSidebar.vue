<template>
  <div
    class="category-page__filters-content"
    :class="{
      'category-page__filters-content--refine-drawer':
        refine && showMobileActions,
    }"
  >
    <header
      v-if="showHeader"
      class="category-page__filters-header"
      data-testid="category-filters-sidebar-header"
    >
      <div class="category-page__filters-header-copy">
        <h2 v-if="refine" class="category-page__filters-refine-heading">
          {{ t('category.refine.title') }}
        </h2>
        <p v-else class="category-page__filters-heading">
          {{ t('category.filters.advanced') }}
        </p>
        <v-chip
          v-if="activeFiltersCount && !refine"
          color="action-secondary"
          variant="outlined"
          size="small"
          prepend-icon="mdi-filter-check-outline"
          data-testid="category-filters-active-count"
        >
          {{ activeFiltersCount }}
        </v-chip>
      </div>
      <div class="category-page__filters-header-actions">
        <v-tooltip
          v-if="activeFiltersCount && !refine"
          :text="t('category.filters.clearAllTooltip')"
          location="bottom"
        >
          <template #activator="{ props: clearProps }">
            <v-btn
              v-bind="clearProps"
              icon="mdi-filter-off-outline"
              variant="text"
              density="comfortable"
              :aria-label="t('category.filters.clearAllTooltip')"
              data-testid="category-filters-clear"
              @click="emit('clear-mobile')"
            />
          </template>
        </v-tooltip>
        <v-tooltip
          v-if="showCollapseButton"
          :text="t('category.filters.toggle.hide')"
          location="bottom"
        >
          <template #activator="{ props: collapseProps }">
            <v-btn
              v-bind="collapseProps"
              :id="FILTERS_COLLAPSE_BUTTON_ID"
              icon="mdi-chevron-left"
              variant="text"
              density="comfortable"
              :aria-label="t('category.filters.toggle.hide')"
              data-testid="category-filters-collapse"
              @click="emit('collapse')"
            />
          </template>
        </v-tooltip>
        <v-btn
          v-if="refine && showMobileActions"
          :id="FILTERS_CLOSE_BUTTON_ID"
          icon="mdi-close"
          variant="text"
          :aria-label="t('category.refine.close')"
          data-testid="category-filters-close"
          @click="emit('apply-mobile')"
        />
      </div>
    </header>

    <v-text-field
      v-if="showFilterSearch && !refine"
      :model-value="filterSearchTerm"
      class="category-page__filters-search"
      density="compact"
      variant="outlined"
      hide-details
      clearable
      prepend-inner-icon="mdi-magnify"
      :label="t('category.filters.searchLabel')"
      data-testid="category-filters-search"
      @update:model-value="
        value => emit('update:filterSearchTerm', String(value ?? ''))
      "
    />

    <CategoryRefineColumn
      v-if="refine"
      v-bind="refine"
      :filter-options="props.filterOptions"
      :aggregations="props.aggregations"
      :baseline-aggregations="props.baselineAggregations"
      @open="(page, event) => emit('refine-open', page, event)"
      @toggle="state => emit('refine-toggle', state)"
      @update:filters="
        filters => emit('update:filters', filters.length ? { filters } : {})
      "
    />

    <CategoryFiltersPanel
      v-else
      :filter-options="props.filterOptions"
      :aggregations="props.aggregations"
      :baseline-aggregations="props.baselineAggregations"
      :filters="props.filters"
      :impact-expanded="props.impactExpanded"
      :technical-expanded="props.technicalExpanded"
      :search-term="filterSearchTerm"
      @update:filters="value => emit('update:filters', value)"
      @update:impact-expanded="value => emit('update:impactExpanded', value)"
      @update:technical-expanded="
        value => emit('update:technicalExpanded', value)
      "
    />

    <CategoryAdminFiltersPanel
      v-if="shouldShowAdminPanel"
      :fields="adminFields"
      :aggregations="props.aggregations"
      :baseline-aggregations="props.baselineAggregations"
      :filters="props.filters"
      @update:filters="value => emit('update:filters', value)"
    />

    <div v-if="$slots.extra" class="category-page__filters-extra">
      <slot name="extra" />
    </div>

    <div v-if="showMobileActions" class="category-page__filters-actions">
      <v-btn block color="primary" class="mb-2" @click="emit('apply-mobile')">
        {{
          refine
            ? t('category.refine.showProducts')
            : t('category.filters.mobileApply')
        }}
      </v-btn>
      <v-btn
        v-if="!refine || activeFiltersCount"
        block
        variant="text"
        @click="emit('clear-mobile')"
      >
        {{ t('category.filters.mobileClear') }}
      </v-btn>
    </div>

    <template v-if="hasDocumentation">
      <v-divider class="my-4" />
      <CategoryDocumentationRail
        class="category-page__documentation-block"
        :wiki-pages="wikiPages"
        :guide-slugs="guideSlugs"
        :guide-titles="props.guideTitles"
        :vertical-home-url="props.verticalHomeUrl"
      />
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, hydrateOnIdle } from 'vue'
import { useI18n } from 'vue-i18n'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'
import type { RefinePage, RefineState } from '~/utils/_category-refine'
import type { RefineField } from '~/utils/_refine-fields'
import {
  FILTERS_CLOSE_BUTTON_ID,
  FILTERS_COLLAPSE_BUTTON_ID,
} from '~~/shared/constants/category-filters'
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  FilterRequestDto,
  ProductFieldOptionsResponse,
  VerticalConfigFullDto,
  WikiPageConfig,
} from '~~/shared/api-client'
// In the first screen, and updated by the facets while the page hydrates: a lazily hydrated component would then be
// emptied and rendered again (GOU-5128).
import CategoryRefineColumn from './refine/CategoryRefineColumn.vue'

// Secondary filters stay server-rendered (indexable links) but hydrate late (GOU-2724). Once the page is idle, not on
// scroll: the column scrolls on its own, they would come into view still in the theme of the server.
const CategoryFiltersPanel = defineLazyHydratedComponent(
  () => import('./CategoryFiltersPanel.vue'),
  hydrateOnIdle(2000)
)
const CategoryDocumentationRail = defineLazyHydratedComponent(
  () => import('./CategoryDocumentationRail.vue'),
  hydrateOnIdle(2000)
)
const CategoryAdminFiltersPanel = defineLazyHydratedComponent(
  () => import('./CategoryAdminFiltersPanel.vue'),
  hydrateOnIdle(2000)
)
const props = withDefaults(
  defineProps<{
    filterOptions: ProductFieldOptionsResponse | null
    aggregations: AggregationResponseDto[]
    baselineAggregations?: AggregationResponseDto[]
    filters: FilterRequestDto | null
    impactExpanded: boolean
    technicalExpanded: boolean
    showMobileActions: boolean
    hasDocumentation: boolean
    wikiPages: WikiPageConfig[]
    guideSlugs?: string[]
    guideTitles?: Record<string, string>
    verticalHomeUrl?: string | null
    showAdminPanel?: boolean
    adminFilterFields?: FieldMetadataDto[]
    activeFiltersCount?: number
    showHeader?: boolean
    showCollapseButton?: boolean
    showFilterSearch?: boolean
    filterSearchTerm?: string
    /** « Affiner votre choix »: the choices of the category in place of the advanced filters (GOU-5128). */
    refine?: {
      category: VerticalConfigFullDto
      activeSubCategoryId: string | null
      state: RefineState
      fields: RefineField[]
      visible: boolean
    } | null
  }>(),
  {
    baselineAggregations: () => [],
    showAdminPanel: false,
    adminFilterFields: () => [],
    guideSlugs: () => [],
    guideTitles: () => ({}),
    verticalHomeUrl: null,
    activeFiltersCount: 0,
    showHeader: false,
    showCollapseButton: false,
    showFilterSearch: false,
    filterSearchTerm: '',
    refine: null,
  }
)

const emit = defineEmits<{
  'update:filters': [FilterRequestDto]
  'update:impactExpanded': [boolean]
  'update:technicalExpanded': [boolean]
  'update:filterSearchTerm': [string]
  'apply-mobile': []
  'clear-mobile': []
  collapse: []
  'refine-open': [RefinePage, MouseEvent]
  'refine-toggle': [RefineState]
}>()

const { t } = useI18n()

const wikiPages = computed(() => props.wikiPages ?? [])
const guideSlugs = computed(() => props.guideSlugs ?? [])
const hasDocumentation = computed(() => props.hasDocumentation)
const showMobileActions = computed(() => props.showMobileActions)
const filterSearchTerm = computed(() => props.filterSearchTerm ?? '')
const adminFields = computed(() => props.adminFilterFields ?? [])
const shouldShowAdminPanel = computed(
  () => props.showAdminPanel && adminFields.value.length > 0
)
</script>

<style scoped lang="sass">
.category-page__filters-content
  display: flex
  flex-direction: column
  gap: var(--space-16)
  flex: 1 1 auto

.category-page__filters-refine-heading
  margin: 0
  font-size: 1.125rem
  font-weight: 700
  line-height: 1.3
  color: rgb(var(--v-theme-text-primary))

.category-page__filters-content--refine-drawer
  --refine-target-size: 2.75rem
  overflow-y: visible

  // Always at hand in the mobile drawer, whose content scrolls.
  .category-page__filters-actions
    position: sticky
    bottom: 0
    z-index: 1
    padding-block: var(--space-8)
    background: rgb(var(--v-theme-surface-card))

    :deep(.v-btn)
      min-height: var(--refine-target-size)

.category-page__filters-header
  display: flex
  align-items: center
  justify-content: space-between
  gap: var(--space-12)

.category-page__filters-header-copy
  display: flex
  align-items: center
  gap: var(--space-8)
  min-width: 0

.category-page__filters-heading
  margin: 0
  font-size: 0.88rem
  font-weight: 700
  line-height: 1.2
  color: rgb(var(--v-theme-text-primary))

.category-page__filters-header-actions
  display: inline-flex
  align-items: center
  gap: var(--space-4)
  flex: 0 0 auto

.category-page__filters-search
  width: 100%
</style>
