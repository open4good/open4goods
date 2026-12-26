<template>
  <div class="category-page">
    <CategoryHero
      v-if="category"
      :title="pageTitle"
      :description="isBannerReduced ? null : pageDescription"
      :sentence="bannerSentence"
      :breadcrumbs="pageBreadcrumbs"
      banner="gradient"
      compact
      :reduced="isRefineColumnEnabled && isSubCategoryPage"
      :right-info-card="activeSubCategory?.heroBlock ?? null"
      :subcategories="
        isSubCategoryPage || isBannerReduced ? null : relatedSubCategories
      "
      :parent-url="
        !isSubCategoryPage && category?.verticalHomeUrl
          ? `/${category.verticalHomeUrl}`
          : null
      "
    />

    <v-dialog
      v-model="isNudgeWizardOpen"
      scrollable
      max-width="980"
      transition="dialog-bottom-transition"
    >
      <NudgeToolWizard
        v-if="category"
        placement="category"
        :initial-category-id="category.id"
        :initial-filters="manualFilters"
        :initial-subsets="activeSubsetIds"
        :verticals="[category]"
        @navigate="handleNudgeNavigate"
      />
    </v-dialog>

    <v-container
      v-if="category"
      fluid
      class="category-page__container category-page__container--column pt-4 pb-6"
    >
      <CategorySizeGuideLink
        v-if="!isRefineColumnEnabled && !isSubCategoryPage"
        class="mb-2"
        :vertical-id="category.id"
      />

      <div
        v-if="
          !isRefineColumnEnabled &&
          !isSubCategoryPage &&
          (hasFastFilters || isDesktop)
        "
        class="category-page__fast-filters mb-3"
        :class="{
          'category-page__fast-filters--desktop-only': !hasFastFilters,
        }"
      >
        <div class="category-page__fast-filters-row">
          <v-tooltip v-if="isDesktop" :text="filtersToggleLabel">
            <template #activator="{ props: tooltipProps }">
              <v-btn
                class="category-page__fast-filters-toggle"
                :class="{
                  'category-page__fast-filters-toggle--collapsed':
                    filtersCollapsed,
                  'category-page__fast-filters-toggle--expanded':
                    !filtersCollapsed,
                }"
                icon
                variant="text"
                v-bind="tooltipProps"
                :aria-label="filtersToggleLabel"
                :aria-pressed="(!filtersCollapsed).toString()"
                @click="onToggleFiltersVisibility"
              >
                <v-icon
                  icon="mdi-filter-variant"
                  size="40"
                  class="category-page__fast-filters-toggle-icon"
                  :class="{
                    'category-page__fast-filters-toggle-icon--collapsed':
                      filtersCollapsed,
                    'category-page__fast-filters-toggle-icon--expanded':
                      !filtersCollapsed,
                  }"
                />
              </v-btn>
            </template>
          </v-tooltip>
          <span
            v-if="isDesktop"
            class="category-page__fast-filters-label text-label-large font-weight-bold text-medium-emphasis cursor-pointer text-no-wrap"
            role="button"
            tabindex="0"
            @click="onToggleFiltersVisibility"
            @keydown.enter="onToggleFiltersVisibility"
            @keydown.space.prevent="onToggleFiltersVisibility"
          >
            {{ $t('category.filters.advanced') }}
          </span>

          <CategoryFastFilters
            class="category-page__fast-filters-groups"
            :subsets="category.subsets ?? []"
            :active-subset-ids="activeSubsetIds"
            @toggle-subset="onToggleSubset"
            @reset="onResetSubsets"
          />
        </div>
      </div>

      <!--
        The mobile drawer sits outside the layout grid: the empty placeholder
        <ClientOnly> renders on the server would be a grid row and push the
        results down until hydration (GOU-3204).
      -->
      <template v-if="!isDesktop">
        <ClientOnly>
          <!-- Each filter changes the URL hash: the drawer must not close on every route change (GOU-4911). -->
          <v-navigation-drawer
            v-model="filtersDrawer"
            disable-route-watcher
            :width="360"
            location="start"
            class="category-page__filters-drawer"
            temporary
          >
            <CategoryFiltersSidebar
              :filter-options="filterOptions"
              :aggregations="currentAggregations"
              :baseline-aggregations="baselineAggregations"
              :filters="manualFilters"
              :impact-expanded="impactExpanded"
              :technical-expanded="technicalExpanded"
              :show-mobile-actions="true"
              :has-documentation="hasDocumentation"
              :wiki-pages="category?.wikiPages ?? []"
              :guide-slugs="category?.guides ?? []"
              :guide-titles="guideTitles"
              :vertical-home-url="category?.verticalHomeUrl"
              :show-admin-panel="showAdminFilters"
              :admin-filter-fields="adminFilterFields"
              :active-filters-count="activeFiltersCount"
              :show-header="true"
              :show-filter-search="true"
              :filter-search-term="filterSearchTerm"
              :refine="refineColumn"
              @refine-open="onRefineOpen"
              @refine-toggle="onRefineToggle"
              @update:filters="onFiltersChange"
              @update:filter-search-term="filterSearchTerm = $event"
              @update:impact-expanded="
                (value: boolean) => (impactExpanded = value)
              "
              @update:technical-expanded="
                (value: boolean) => (technicalExpanded = value)
              "
              @apply-mobile="applyMobileFilters"
              @clear-mobile="clearAllFilters"
            >
              <template #extra>
                <div class="category-page__filters-cta">
                  <CategoryEcoscoreCard
                    :vertical-home-url="category?.verticalHomeUrl"
                    :category-name="categoryDisplayName"
                  />
                  <CtaCard
                    class="category-page__assistant-cta"
                    icon="mdi-robot-outline"
                    :title="$t('category.filters.assistant.title')"
                    :subtitle="$t('category.filters.assistant.description')"
                    :aria-label="$t('category.filters.assistant.ariaLabel')"
                    clickable
                    @click="isNudgeWizardOpen = true"
                  />
                  <CategoryRelatedSubcategoriesCard
                    v-if="isSubCategoryPage"
                    :subcategories="relatedSubCategories"
                    :active-subcategory-id="activeSubCategory?.id"
                    :active-subcategory-slug="activeSubCategory?.slug"
                    :parent-url="category?.verticalHomeUrl"
                  />
                </div>
              </template>
            </CategoryFiltersSidebar>
          </v-navigation-drawer>
        </ClientOnly>
      </template>

      <div
        ref="layoutRef"
        class="category-page__layout"
        :class="{ 'category-page__layout--desktop': isDesktop }"
        :style="layoutStyle"
      >
        <template v-if="isDesktop">
          <aside
            ref="filtersSidebarRef"
            class="category-page__filters-surface"
            :class="{
              'category-page__filters-surface--collapsed':
                !isFiltersColumnVisible,
            }"
            role="complementary"
            :aria-label="$t('category.products.openFilters')"
            :aria-hidden="!isFiltersColumnVisible"
            :inert="!isFiltersColumnVisible"
            :style="filtersStyle"
          >
            <CategoryFiltersSidebar
              :filter-options="filterOptions"
              :aggregations="currentAggregations"
              :baseline-aggregations="baselineAggregations"
              :filters="manualFilters"
              :impact-expanded="impactExpanded"
              :technical-expanded="technicalExpanded"
              :show-mobile-actions="false"
              :has-documentation="hasDocumentation"
              :wiki-pages="category?.wikiPages ?? []"
              :guide-slugs="category?.guides ?? []"
              :guide-titles="guideTitles"
              :vertical-home-url="category?.verticalHomeUrl"
              :show-admin-panel="showAdminFilters"
              :admin-filter-fields="adminFilterFields"
              :active-filters-count="activeFiltersCount"
              :show-header="true"
              :show-collapse-button="true"
              :show-filter-search="true"
              :filter-search-term="filterSearchTerm"
              :refine="refineColumn"
              @refine-open="onRefineOpen"
              @refine-toggle="onRefineToggle"
              @update:filters="onFiltersChange"
              @update:filter-search-term="filterSearchTerm = $event"
              @update:impact-expanded="
                (value: boolean) => (impactExpanded = value)
              "
              @update:technical-expanded="
                (value: boolean) => (technicalExpanded = value)
              "
              @clear-mobile="clearAllFilters"
              @collapse="onCollapseFilters"
            >
              <template #extra>
                <div class="category-page__filters-cta">
                  <CategoryEcoscoreCard
                    :vertical-home-url="category?.verticalHomeUrl"
                    :category-name="categoryDisplayName"
                  />
                  <CtaCard
                    class="category-page__assistant-cta"
                    icon="mdi-robot-outline"
                    :title="$t('category.filters.assistant.title')"
                    :subtitle="$t('category.filters.assistant.description')"
                    :aria-label="$t('category.filters.assistant.ariaLabel')"
                    clickable
                    @click="isNudgeWizardOpen = true"
                  />
                  <CategoryRelatedSubcategoriesCard
                    v-if="isSubCategoryPage"
                    :subcategories="relatedSubCategories"
                    :active-subcategory-id="activeSubCategory?.id"
                    :active-subcategory-slug="activeSubCategory?.slug"
                    :parent-url="category?.verticalHomeUrl"
                  />
                </div>
              </template>
            </CategoryFiltersSidebar>
          </aside>

          <div
            ref="filtersResizerRef"
            class="category-page__filters-resizer"
            :class="{
              'category-page__filters-resizer--collapsed':
                !isFiltersColumnVisible,
            }"
            role="separator"
            aria-orientation="vertical"
            :tabindex="isFiltersColumnVisible ? 0 : -1"
            @pointerdown="onResizeHandlePointerDown"
          />
        </template>

        <section
          class="category-page__results"
          itemscope
          itemprop="mainEntity"
          itemtype="https://schema.org/ItemList"
        >
          <meta itemprop="name" :content="seoTitle" />
          <meta itemprop="numberOfItems" :content="String(resultsCount)" />

          <CategoryResultsToolbar
            :results-count="resultsCount"
            :view-mode="viewMode"
            :sort-items="sortItems"
            :sort-field="sortField"
            :sort-order="sortOrder"
            :show-filters-button="true"
            :show-reopen-button="
              isRefineColumnEnabled && isDesktop && filtersCollapsed
            "
            :filters-count="activeFiltersCount"
            :active-filters-count="activeFiltersCount"
            :loading="loadingProducts"
            @toggle-filters="filtersDrawer = true"
            @reopen-filters="onReopenFilters"
            @update:sort-field="onToolbarSortFieldUpdate"
            @update:sort-order="onToolbarSortOrderUpdate"
            @update:view-mode="viewMode = $event"
          >
            <template v-if="hasActiveFilters" #activeFilters>
              <CategoryActiveFilters
                class="category-page__toolbar-active-filters"
                :filters="manualFilters"
                :subset-clauses="activeSubsetClauses"
                :field-metadata="filterFieldMap"
                :value-labels="aggregationValueLabels"
                @remove-filter="onRemoveManualFilter"
                @remove-subset-clause="onRemoveSubsetClause"
                @clear-all="clearAllFilters"
              />
            </template>
          </CategoryResultsToolbar>

          <v-alert
            v-if="productError"
            type="error"
            variant="tonal"
            border="start"
            class="mb-4"
          >
            {{ productError }}
            <template #append>
              <v-btn
                variant="text"
                prepend-icon="mdi-refresh"
                @click="fetchProducts()"
              >
                {{ $t('common.actions.retry') }}
              </v-btn>
            </template>
          </v-alert>

          <template v-if="loadingProducts">
            <template v-if="viewMode === 'cards'">
              <v-row class="mb-6">
                <v-col
                  v-for="n in skeletonCardCount"
                  :key="`card-skeleton-${n}`"
                  cols="12"
                  sm="6"
                  md="6"
                  lg="4"
                  xl="3"
                >
                  <v-skeleton-loader
                    type="image, article"
                    rounded="xl"
                    class="h-100"
                  />
                </v-col>
              </v-row>
            </template>
            <template v-else-if="viewMode === 'list'">
              <v-skeleton-loader
                v-for="n in 6"
                :key="`list-skeleton-${n}`"
                type="list-item-two-line"
                class="mb-2"
              />
            </template>
            <template v-else>
              <v-skeleton-loader type="table" class="mb-4" />
            </template>
          </template>

          <!--
            A failed search shows only the error above: the previous listing is
            not kept underneath, it may carry another sort or other filters
            than the ones displayed in the toolbar (GOU-1940).
          -->
          <template v-else-if="!productError">
            <v-fade-transition hide-on-leave>
              <component
                :is="viewComponent"
                :key="viewMode"
                v-bind="viewComponentProps"
                class="mb-6"
                @update:sort-field="onTableSortFieldUpdate"
                @update:sort-order="onTableSortOrderUpdate"
              />
            </v-fade-transition>

            <div
              v-if="!currentProducts.length"
              class="category-page__empty-state"
            >
              <div class="category-page__empty-icon-wrapper">
                <v-icon
                  icon="mdi-magnify-scan"
                  size="84"
                  class="category-page__empty-icon"
                />
              </div>
              <h3 class="text-title-large font-weight-bold mt-6 mb-2">
                {{ $t('category.products.noResults') }}
              </h3>
              <p
                class="text-body-large text-medium-emphasis mb-6 max-width-400 mx-auto"
              >
                {{ $t('category.products.noResultsHelper') }}
              </p>
              <v-btn
                variant="flat"
                color="primary"
                prepend-icon="mdi-filter-off-outline"
                size="large"
                rounded="pill"
                class="px-8 shadow-primary"
                @click="clearAllFilters"
              >
                {{ $t('category.filters.clearAllTooltip') }}
              </v-btn>
            </div>

            <CategoryPagination
              v-if="pageCount > 1"
              :length="pageCount"
              :current="pageNumber + 1"
              :build-to="buildPageLocation"
              class="category-page__pagination"
            />
            <!--
              The bar has no ranking criteria link (art. D111-6 C. conso): under the list and its
              pagination, as on the search page (GOU-4817).
            -->
            <CategoryResultsNote
              v-if="currentProducts.length"
              :show-not-rated-notice="showNotRatedAfterRatedNotice"
            />
          </template>

          <!--
            Editorial read-more is rendered outside the loadingProducts v-if/v-else
            so it is never torn down on a client-side product refetch. Re-mounting
            it would force <MDC> to re-parse its markdown on the client and lose the
            SSR-rendered content, making the body text disappear. It stays visually
            at the bottom of the results column.
          -->
          <section
            v-if="hasReadMore"
            class="category-page__read-more"
            :aria-labelledby="readMoreHeadingId"
          >
            <div class="category-page__read-more-header">
              <v-avatar
                class="category-page__read-more-icon"
                color="surface-primary-120"
                size="40"
              >
                <v-icon icon="mdi-book-open-page-variant-outline" size="22" />
              </v-avatar>
              <h2
                :id="readMoreHeadingId"
                class="category-page__read-more-title"
              >
                {{ readMoreTitle }}
              </h2>
            </div>
            <div v-if="readMoreShortText" class="category-page__read-more-copy">
              <MDC :value="readMoreShortText" />
            </div>
            <v-expand-transition v-if="readMoreLongText">
              <div
                v-show="isReadMoreExpanded"
                :id="readMoreContentId"
                class="category-page__read-more-copy category-page__read-more-copy--long"
              >
                <MDC :value="readMoreLongText" />
              </div>
            </v-expand-transition>
            <v-btn
              v-if="readMoreLongText"
              class="category-page__read-more-toggle"
              variant="text"
              color="action-secondary"
              :append-icon="
                isReadMoreExpanded ? 'mdi-chevron-up' : 'mdi-chevron-down'
              "
              :aria-expanded="isReadMoreExpanded.toString()"
              :aria-controls="readMoreContentId"
              @click="isReadMoreExpanded = !isReadMoreExpanded"
            >
              {{
                isReadMoreExpanded
                  ? $t('category.readMore.showLess')
                  : $t('category.readMore.showMore')
              }}
            </v-btn>
          </section>

          <div
            v-if="questionsEnabled && verticalId"
            class="d-flex justify-center my-6"
            data-test="category-question-ask"
          >
            <QuestionAskButton :vertical-id="verticalId" source="category" />
          </div>

          <!--
            Hub editorial block (GOU-2716), rendered only when the vertical has a
            published file in content/category-hubs/. Its Top 5 is the SSR listing,
            which uses the default ImpactScore sort without filters on a hub, one
            line per model; the block loads the next page once if the first holds
            fewer than 5 models (GOU-4605). Page 1 only: on `?page=N` the listing
            is not the top of the ranking, and the intro and FAQ would be
            duplicated on every paginated URL.
          -->
          <CategoryHubEditorial
            v-if="!isSubCategoryPage && verticalId && initialPageNumber === 0"
            :vertical-id="verticalId"
            :vertical-home-url="category.verticalHomeUrl"
            :category-name="categoryDisplayName"
            :sub-categories="relatedSubCategories"
            :guides="category.guides ?? []"
            :ranked-products="hubRankedProducts"
            :ranked-total="hubRankedTotal"
            :fallback-text="
              isBannerReduced ? category.verticalHomeDescription : null
            "
          />
          <CategoryQuestionsBlock
            v-if="!isSubCategoryPage && verticalId && initialPageNumber === 0"
            :vertical-id="verticalId"
            :category-name="categoryDisplayName"
          />
        </section>
      </div>
    </v-container>

    <v-container v-else fluid class="py-8">
      <v-skeleton-loader type="image, article" />
    </v-container>

    <v-alert
      v-if="errorMessage"
      type="error"
      variant="tonal"
      border="start"
      class="mx-auto my-6"
      max-width="640"
    >
      {{ errorMessage }}
    </v-alert>
  </div>
</template>

<script setup lang="ts">
import { createBackendUnavailableError } from '~/utils/ssr-backend-error'
import {
  computed,
  defineAsyncComponent,
  hydrateOnIdle,
  onBeforeUnmount,
  onMounted,
  ref,
  toRaw,
  useId,
  watch,
} from 'vue'
import {
  StorageSerializers,
  useDebounceFn,
  useEventListener,
  useStorage,
} from '@vueuse/core'
import { useDisplay } from 'vuetify'
import {
  isNavigationFailure,
  type RouteLocation,
  type RouteLocationAsPath,
} from 'vue-router'
import type {
  AggregationRequestDto,
  AggregationResponseDto,
  Agg,
  AttributeConfigDto,
  FieldMetadataDto,
  Filter,
  FilterRequestDto,
  ProductCardSearchResponseDto,
  ProductFieldOptionsResponse,
  SortRequestDto,
  VerticalConfigFullDto,
  VerticalSubsetDto,
} from '~~/shared/api-client'
import type { ProductCardsPayload } from '~~/shared/types/product-cards'
import { AggTypeEnum } from '~~/shared/api-client/models/Agg'

import CategoryActiveFilters from '~/components/category/CategoryActiveFilters.vue'
import CategoryFastFilters from '~/components/category/CategoryFastFilters.vue'
import CategoryHero from '~/components/category/CategoryHero.vue'
import { buildCategoryBreadcrumbs } from '~/utils/category-breadcrumbs'
import CategoryQuestionsBlock from '~/components/category/CategoryQuestionsBlock.vue'
import CategoryFiltersSidebar from '~/components/category/CategoryFiltersSidebar.vue'
import CategorySizeGuideLink from '~/components/category/CategorySizeGuideLink.vue'
import CategoryResultsToolbar from '~/components/category/CategoryResultsToolbar.vue'
import CategoryResultsNote from '~/components/category/CategoryResultsNote.vue'
import { shouldShowNotRatedAfterRatedNotice } from '~/utils/_impact-score-v2'
import CategoryProductTable from '~/components/category/products/CategoryProductTable.vue'
import ListProductGrid from '~/components/product/ListProductGrid.vue'
import {
  CATEGORY_DEFAULT_VIEW_MODE,
  CATEGORY_PAGE_SIZES,
} from '~/constants/category'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import { KEEP_SCROLL_STATE } from '~/constants/scroll'
import { useCategories } from '~/composables/categories/useCategories'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'
import { useAuth } from '~/composables/useAuth'
import { useAnalytics } from '~/composables/useAnalytics'
import type { ListProductClickContext } from '~/composables/useListProductClick'
import {
  buildCategoryHash,
  deserializeCategoryHashState,
  type CategoryHashState,
  type CategoryViewMode,
} from '~/utils/_category-filter-state'
import { mergeFilterRequests } from '~/utils/_merge-filter-requests'
import { removeManualFilter } from '~/utils/_remove-manual-filter'
import { collectAggregationValueLabels } from '~/utils/_aggregation-value-labels'
import {
  buildFilterRequestFromSubsets,
  buildFilterRequestFromCriteria,
  convertSubsetCriteriaToFilters,
  getRemainingSubsetFilters,
  mergeFiltersWithoutDuplicates,
} from '~/utils/_subset-to-filters'
import type { CategorySubsetClause } from '~/types/category-subset'
import {
  resolveFilterFieldTitle,
  resolveSortFieldTitle,
} from '~/utils/_field-localization'
import { buildCategoryItemListJsonLd } from '~/utils/category-jsonld'
import {
  deduplicateFieldMetadataList,
  normalizeFieldOptionsResponse,
} from '~/utils/_field-options-normalizer'
import type { RefinePage, RefineState } from '~/utils/_category-refine'
import {
  buildAttributeFieldMap,
  buildRefineFields,
} from '~/utils/_refine-fields'
import { deduplicateSortItemsByTitle } from '~/utils/_sort-options-normalizer'
import {
  CATEGORY_INITIAL_SORT,
  matchesCategoryInitialSort,
} from '~/utils/_category-initial-sort'
import { hasAdminAccess } from '~~/shared/utils/_roles'
import { unlinkPagesOutsideEdition } from '~~/shared/utils/editorial-links'
import { toEditionPaths } from '~~/shared/utils/hreflang'
import { normalizeLocale } from '~~/shared/utils/localized-routes'
import { isDesktopRequest } from '~~/shared/utils/ssr-device'
import {
  FILTERS_CLOSE_BUTTON_ID,
  FILTERS_COLLAPSE_BUTTON_ID,
  FILTERS_DRAWER_BUTTON_ID,
  FILTERS_REOPEN_BUTTON_ID,
  isFiltersCollapsedCookie,
  resolveFiltersCollapsedCookieName,
} from '~~/shared/constants/category-filters'
import { resolveCategorySeoMeta } from '~/utils/seo/category-meta'
import { resolveCategoryRobots } from '~/utils/seo/category-robots'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'

// Below-the-fold blocks stay server-rendered but hydrate late; the wizard only
// loads when the dialog opens (GOU-2851, same pattern as GOU-2724).
const CategoryHubEditorial = defineLazyHydratedComponent(
  () => import('~/components/category/CategoryHubEditorial.vue')
)
const CategoryPagination = defineLazyHydratedComponent(
  () => import('~/components/category/CategoryPagination.vue')
)
// The filters column scrolls on its own: on scroll, its cards would come into view
// before they hydrate, still in the theme of the server.
const CategoryEcoscoreCard = defineLazyHydratedComponent(
  () => import('~/components/category/CategoryEcoscoreCard.vue'),
  hydrateOnIdle(2000)
)
const CategoryRelatedSubcategoriesCard = defineLazyHydratedComponent(
  () => import('~/components/category/CategoryRelatedSubcategoriesCard.vue'),
  hydrateOnIdle(2000)
)
const CtaCard = defineLazyHydratedComponent(
  () => import('~/components/shared/CtaCard.vue'),
  hydrateOnIdle(2000)
)
const NudgeToolWizard = defineAsyncComponent(
  () => import('~/components/nudge-tool/NudgeToolWizard.vue')
)

const route = useRoute()
const { $fetch: csrfFetch } = useNuxtApp()
const router = useRouter()
const { locale, t } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const requestURL = useRequestURL()
const { isLoggedIn, roles } = useAuth()
const { trackFilterChange, trackSortUsage } = useAnalytics()

type FilterChangeOverrides = Partial<Parameters<typeof trackFilterChange>[0]>

const { editRoles } = useRuntimeConfig().public
const isAdmin = computed(
  () =>
    isLoggedIn.value && hasAdminAccess(roles.value, { allowedRoles: editRoles })
)
const ADMIN_EXCLUDED_FIELD = 'excludedCauses'

const adminFilterFields = computed<FieldMetadataDto[]>(() => {
  if (!isAdmin.value) {
    return []
  }

  return [
    {
      mapping: ADMIN_EXCLUDED_FIELD,
      title: t('category.admin.filters.excludedCauses.title'),
      description: t('category.admin.filters.excludedCauses.helper'),
      valueType: 'text',
    },
  ]
})

const showAdminFilters = computed(() => adminFilterFields.value.length > 0)

const display = useDisplay()

const initialIsDesktop = useState<boolean>(
  'category-page-initial-is-desktop',
  () => {
    if (import.meta.server) {
      const headers = useRequestHeaders(['user-agent', 'cf-device-type'])

      return isDesktopRequest({
        cfDeviceType: headers['cf-device-type'],
        userAgent: headers['user-agent'],
      })
    }

    return display.lgAndUp.value
  }
)

const isHydrated = ref(false)

onMounted(() => {
  isHydrated.value = true
})

// Vuetify measures the screen after the whole app is mounted: until then its
// width is 0, and following it would remove the column for about 100 ms.
const isDesktop = computed(() =>
  isHydrated.value && display.width.value > 0
    ? display.lgAndUp.value
    : initialIsDesktop.value
)
const filtersDrawer = ref(false)

const props = defineProps<{ slug: string; subCategorySlug?: string | null }>()
const slug = props.slug
const subCategorySlug = props.subCategorySlug ?? null
const slugPattern = /^[\p{Ll}0-9-]+$/u

if (
  !slugPattern.test(slug) ||
  (subCategorySlug && !slugPattern.test(subCategorySlug))
) {
  throw createError({ statusCode: 404, statusMessage: 'Page not found' })
}

const {
  currentCategory,
  error: categoriesError,
  selectCategoryBySlug,
} = useCategories()

const { data: categoryData, error: categoryError } = await useAsyncData(
  `category-detail-${slug}`,
  async () => {
    try {
      return await selectCategoryBySlug(slug)
    } catch (err) {
      // CategoryResolutionError means the category list itself could not be
      // fetched (backend failure): that is not a missing page, it falls through
      // to the 503 below.
      if (err instanceof Error && err.name === 'CategoryNotFoundError') {
        throw createError({
          statusCode: 404,
          message: err.message,
          cause: err,
          fatal: false,
        })
      }

      console.error('Error resolving category detail for slug:', slug, err)
      throw err
    }
  },
  { server: true, immediate: true }
)

if (categoryError.value && import.meta.server) {
  const resolvedError = categoryError.value as {
    statusCode?: number
    statusMessage?: string
  }

  if (resolvedError.statusCode !== 404) {
    // Backend failure while rendering: 503 + Retry-After, never a 200 page
    // (nor a noindex) built from a missing category detail.
    throw createBackendUnavailableError(categoryError.value, useRequestEvent())
  }

  throw createError({
    statusCode: 404,
    message: resolvedError.statusMessage ?? 'Failed to load category',
    cause: categoryError.value,
    fatal: false,
  })
}

const category = computed<VerticalConfigFullDto | null>(() => {
  if (categoryData.value) {
    return categoryData.value
  }

  const fallback = currentCategory.value
  return fallback ? (toRaw(fallback) as VerticalConfigFullDto) : null
})

// Already loaded for the footer: no request of its own.
const verticalsLinks = await useVerticalsLinks()
const guideTitles = computed<Record<string, string>>(() =>
  Object.fromEntries(
    (
      verticalsLinks.value.find(({ id }) => id === category.value?.id)
        ?.guides ?? []
    ).flatMap(({ slug, title }) => (title ? [[slug, title]] : []))
  )
)

const errorMessage = computed(() => categoriesError.value)
const activeSubCategory = computed(() => {
  if (!subCategorySlug) {
    return null
  }

  return (
    category.value?.subCategories?.find(
      subCategory => subCategory.slug === subCategorySlug
    ) ?? null
  )
})
const isSubCategoryPage = computed(() => Boolean(activeSubCategory.value))

if (subCategorySlug && !activeSubCategory.value) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Sub-category not found',
  })
}

const hasFastFilters = computed(
  () => (category.value?.subsets?.length ?? 0) > 0
)

const heroImage = computed(() => {
  if (!category.value) {
    return null
  }

  return (
    activeSubCategory.value?.image ??
    category.value.imageMedium ??
    category.value.imageSmall ??
    category.value.imageLarge ??
    null
  )
})

const siteName = computed(() => String(t('siteIdentity.siteName')))
const pageTitle = computed(
  () =>
    activeSubCategory.value?.h1Title ??
    category.value?.verticalHomeTitle ??
    siteName.value
)
const toEditionText = (text: string | null | undefined): string =>
  unlinkPagesOutsideEdition(text ?? '', normalizeLocale(locale.value))
const pageDescription = computed(() =>
  toEditionText(
    activeSubCategory.value?.description ??
      category.value?.verticalHomeDescription
  )
)
const isReadMoreExpanded = ref(false)
const readMoreHeadingId = useId()
const readMoreContentId = useId()
const readMore = computed(() => activeSubCategory.value?.readMore ?? null)
const readMoreTitle = computed(
  () => readMore.value?.title?.trim() || pageTitle.value
)
const readMoreShortText = computed(() =>
  toEditionText(readMore.value?.shortText?.trim())
)
const readMoreLongText = computed(() =>
  toEditionText(readMore.value?.longText?.trim())
)
const hasReadMore = computed(
  () => Boolean(readMoreShortText.value) || Boolean(readMoreLongText.value)
)
const pageBreadcrumbs = computed(() =>
  buildCategoryBreadcrumbs({
    homeTitle: t('navigation.home'),
    category: category.value,
    leaf: activeSubCategory.value
      ? {
          title:
            activeSubCategory.value.h1Title ?? activeSubCategory.value.slug,
          link: route.path,
        }
      : null,
  })
)
const categoryDisplayName = computed(
  () =>
    activeSubCategory.value?.h1Title ??
    category.value?.verticalHomeTitle ??
    category.value?.verticalMetaTitle ??
    category.value?.verticalHomeDescription ??
    siteName.value
)
const relatedSubCategories = computed(() => category.value?.subCategories ?? [])
const subCategoryBaseFilters = computed<FilterRequestDto | undefined>(() => {
  const activatedFilters = activeSubCategory.value?.activatedFilters ?? []

  if (!activatedFilters.length) {
    return undefined
  }

  const filterRequest = buildFilterRequestFromCriteria(activatedFilters)
  return filterRequest.filters?.length || filterRequest.filterGroups?.length
    ? filterRequest
    : undefined
})
const shouldRestrictCategoryProducts = computed(
  () => category.value?.enabled === false && !isLoggedIn.value
)
const parsePageParam = (value: unknown): number => {
  const raw = Array.isArray(value) ? value[0] : value
  const parsed = Number.parseInt(String(raw ?? ''), 10)
  return Number.isFinite(parsed) && parsed > 1 ? parsed : 1
}
// 1-based page requested through `?page=N` (crawlable pagination, rendered in SSR).
const queryPage = computed(() => parsePageParam(route.query.page))
const basePageUrl = computed(() =>
  new URL(route.path, requestURL.origin).toString()
)
// Self-referencing canonical per page: page 1 carries no parameter.
const buildPageUrl = (page: number) =>
  page > 1 ? `${basePageUrl.value}?page=${page}` : basePageUrl.value
const canonicalUrl = computed(() => buildPageUrl(queryPage.value))
const categorySeoMeta = computed(() =>
  resolveCategorySeoMeta({
    category: category.value,
    subCategory: activeSubCategory.value,
    siteName: siteName.value,
  })
)
const seoTitle = computed(() => categorySeoMeta.value.title)
const seoDescription = computed(() => categorySeoMeta.value.description)
const robotsContent = computed(() =>
  resolveCategoryRobots({
    category: category.value,
    subCategory: activeSubCategory.value,
    isLoggedIn: isLoggedIn.value,
    edition: normalizeLocale(locale.value),
  })
)
// `alternates` are the URLs of the first page of the category: a sub-category and `?page=N` have none.
useHreflang(() =>
  isSubCategoryPage.value || queryPage.value > 1
    ? {}
    : toEditionPaths(category.value?.alternates)
)
const ogTitle = computed(() => categorySeoMeta.value.ogTitle)
const ogDescription = computed(() => categorySeoMeta.value.ogDescription)
const ogImage = computed(() => {
  if (!heroImage.value) {
    return undefined
  }

  try {
    return new URL(heroImage.value, requestURL.origin).toString()
  } catch (error) {
    console.error('Invalid hero image URL', error)
    return undefined
  }
})

useSeoMeta({
  title: () => seoTitle.value,
  description: () => seoDescription.value,
  ogTitle: () => ogTitle.value,
  ogDescription: () => ogDescription.value,
  ogUrl: () => canonicalUrl.value,
  ogImage: () => ogImage.value,
  ogSiteName: () => siteName.value,
  ogImageAlt: () => pageTitle.value,
})

useHead(() => ({
  meta: robotsContent.value
    ? [{ name: 'robots', content: robotsContent.value }]
    : [],
}))

useHead(() => ({
  meta: [
    {
      key: 'og:type',
      property: 'og:type',
      content: 'product.group',
    },
  ],
}))

const breadcrumbJsonLd = computed(() => {
  if (!pageBreadcrumbs.value.length) {
    return null
  }

  const elements = pageBreadcrumbs.value.map((item, index) => {
    const href = item.link
      ? new URL(item.link, requestURL.origin).toString()
      : basePageUrl.value

    return {
      '@type': 'ListItem',
      position: index + 1,
      name: item.title ?? siteName.value,
      item: href,
    }
  })

  return {
    '@context': 'https://schema.org',
    '@type': 'BreadcrumbList',
    itemListElement: elements,
  }
})

const toAbsoluteUrl = (value?: string | null) => {
  if (!value) {
    return undefined
  }

  try {
    return new URL(value, requestURL.origin).toString()
  } catch (error) {
    if (import.meta.dev) {
      console.warn('Failed to build absolute URL for product entry.', error)
    }

    return undefined
  }
}

type StructuredDataScript = {
  key: string
  type: 'application/ld+json'
  innerHTML: string
}

const verticalId = computed(() => category.value?.id ?? null)
// Gates the whole "Poser ma question" block, so a disabled flag leaves no empty spacer.
const runtimeConfig = useRuntimeConfig()
const questionsEnabled = computed(() =>
  Boolean(runtimeConfig.public.questionsEnabled)
)
// « Affiner votre choix » column in place of the fast filters (GOU-5128).
const isRefineColumnEnabled = Boolean(
  runtimeConfig.public.categoryRefineColumnEnabled
)

const productError = ref<string | null>(null)

const initialPageNumber = queryPage.value - 1

const { data: initialProductsData, error: initialProductsError } =
  await useAsyncData(
    `category-products-${slug}-${subCategorySlug ?? 'base'}-${initialPageNumber}`,
    async () => {
      if (!verticalId.value) {
        return null
      }

      // Listing cards (GOU-2710): about 4 KB per product instead of the
      // ~50 KB full DTO, which weighed most of the page payload.
      return await csrfFetch<ProductCardSearchResponseDto>(
        '/api/products/cards',
        {
          method: 'POST',
          body: {
            verticalId: verticalId.value,
            pageNumber: initialPageNumber,
            pageSize: CATEGORY_PAGE_SIZES[CATEGORY_DEFAULT_VIEW_MODE],
            sort: CATEGORY_INITIAL_SORT,
            filters: subCategoryBaseFilters.value,
          } satisfies ProductCardsPayload,
        }
      )
    },
    { server: true, immediate: true }
  )

if (initialProductsError.value) {
  // Surface the failure instead of silently rendering an empty "0 produits"
  // page: without this, a backend/CSRF error during SSR looks identical to a
  // category that genuinely has no matching products.
  if (import.meta.server) {
    console.error(
      `[CategoryPage] Failed to load products for vertical "${verticalId.value}" (slug: ${slug}):`,
      initialProductsError.value
    )
  }
  productError.value = t('category.products.fetchError')
}

const productsData = ref<ProductCardSearchResponseDto | null>(
  initialProductsData.value ?? null
)
watch(initialProductsData, value => {
  if (value) {
    productsData.value = value
  }
})

const baselineAggregationMap = ref<Record<string, AggregationResponseDto>>({})

const baselineAggregations = computed(() =>
  Object.values(baselineAggregationMap.value)
)

const { data: filterOptionsData, execute: loadFilterOptions } =
  useLazyAsyncData(
    `category-filter-options-${slug}`,
    async () => {
      if (!verticalId.value) {
        return null
      }

      return await $fetch<ProductFieldOptionsResponse>(
        `/api/products/fields/filters/${encodeURIComponent(verticalId.value)}`
      )
    },
    // Server-rendered so the filters sidebar/toolbar are populated at first paint
    // instead of expanding after hydration (CWV: CLS). verticalId resolves from
    // the awaited, SSR'd category data above. Stays lazy: non-blocking on
    // client-side navigation.
    { server: true, immediate: true, watch: [verticalId] }
  )

const { data: sortOptionsData, execute: loadSortOptions } = useLazyAsyncData(
  `category-sort-options-${slug}`,
  async () => {
    if (!verticalId.value) {
      return null
    }

    return await $fetch<ProductFieldOptionsResponse>(
      `/api/products/fields/sortable/${encodeURIComponent(verticalId.value)}`
    )
  },
  // Server-rendered so the sort control is populated at first paint instead of
  // reflowing the toolbar after hydration (CWV: CLS). Stays lazy on navigation.
  { server: true, immediate: true, watch: [verticalId] }
)

const filterOptions = computed(() =>
  normalizeFieldOptionsResponse(filterOptionsData.value)
)
const sortOptions = computed(() =>
  normalizeFieldOptionsResponse(sortOptionsData.value)
)

const FILTERS_VISIBILITY_STORAGE_KEY = resolveFiltersCollapsedCookieName(
  isRefineColumnEnabled
)

const filtersVisibilityCookie = useCookie<string | null>(
  FILTERS_VISIBILITY_STORAGE_KEY,
  {
    sameSite: 'lax',
    path: '/',
    // Raw `true` / `false`, as read by the server (no JSON encoding).
    encode: value => value ?? '',
    decode: value => value ?? null,
  }
)

const filtersCollapsedState = useStorage<boolean>(
  FILTERS_VISIBILITY_STORAGE_KEY,
  isFiltersCollapsedCookie(filtersVisibilityCookie.value),
  undefined,
  {
    serializer: StorageSerializers.boolean,
  }
)

const syncFiltersCollapsedCookie = (value: boolean) => {
  const cookieValue = value ? 'true' : 'false'

  if (filtersVisibilityCookie.value !== cookieValue) {
    filtersVisibilityCookie.value = cookieValue
  }
}

// SSR only reads the cookie: writing it would emit a Set-Cookie and make the
// page uncacheable (GOU-2805). The client writes it on user action, or to
// restore a non-default stored preference.
if (import.meta.client && filtersCollapsedState.value) {
  syncFiltersCollapsedCookie(true)
}

watch(filtersCollapsedState, value => {
  syncFiltersCollapsedCookie(value)
})

const filtersCollapsed = computed<boolean>({
  get: () => filtersCollapsedState.value,
  set: value => {
    filtersCollapsedState.value = value
  },
})
const filtersToggleLabel = computed(() =>
  filtersCollapsed.value
    ? t('category.filters.toggle.show')
    : t('category.filters.toggle.hide')
)
const isFiltersColumnVisible = computed(
  () => isDesktop.value && !filtersCollapsed.value
)

const FILTERS_PANEL_STORAGE_KEY = 'category-page-filters-width'
const DEFAULT_FILTERS_PANEL_WIDTH = 300
const MIN_FILTERS_PANEL_WIDTH = 260
const MAX_FILTERS_PANEL_WIDTH = 480
const RESIZER_COLUMN_WIDTH = 12

const clampFiltersPanelWidth = (value: number | null | undefined): number => {
  const numericValue =
    typeof value === 'number' && !Number.isNaN(value)
      ? value
      : DEFAULT_FILTERS_PANEL_WIDTH

  return Math.min(
    MAX_FILTERS_PANEL_WIDTH,
    Math.max(MIN_FILTERS_PANEL_WIDTH, numericValue)
  )
}

const filtersPanelWidth = useStorage<number>(
  FILTERS_PANEL_STORAGE_KEY,
  DEFAULT_FILTERS_PANEL_WIDTH
)

filtersPanelWidth.value = clampFiltersPanelWidth(filtersPanelWidth.value)

const layoutRef = ref<HTMLElement | null>(null)
const filtersSidebarRef = ref<HTMLElement | null>(null)
const filtersResizerRef = ref<HTMLElement | null>(null)
const isResizing = ref(false)

const layoutStyle = computed(() => {
  if (!isDesktop.value) {
    return {}
  }

  const width = clampFiltersPanelWidth(filtersPanelWidth.value)
  const activeWidth = isFiltersColumnVisible.value ? width : 0
  const resizerHitbox = isFiltersColumnVisible.value ? RESIZER_COLUMN_WIDTH : 0

  // The columns themselves come from the stylesheet, behind the `lg` media
  // query: a desktop render served to a narrow screen keeps one column
  // (GOU-3204).
  return {
    '--filters-column-gap': isFiltersColumnVisible.value ? '1rem' : '0',
    '--filters-panel-width': `${width}px`,
    '--filters-active-width': `${activeWidth}px`,
    '--filters-resizer-hitbox': `${resizerHitbox}px`,
  }
})

const filtersStyle = computed(() => {
  if (!isDesktop.value) {
    return {}
  }

  const width = clampFiltersPanelWidth(filtersPanelWidth.value)
  const activeWidth = isFiltersColumnVisible.value ? width : 0

  return {
    width: `${activeWidth}px`,
    maxWidth: `${width}px`,
  }
})

let activePointerId: number | null = null
let initialPointerX = 0
let initialPanelWidth = clampFiltersPanelWidth(filtersPanelWidth.value)

let stopPointerMove: (() => void) | undefined
let stopPointerUp: (() => void) | undefined
let stopPointerCancel: (() => void) | undefined

const removePointerListeners = () => {
  stopPointerMove?.()
  stopPointerMove = undefined
  stopPointerUp?.()
  stopPointerUp = undefined
  stopPointerCancel?.()
  stopPointerCancel = undefined

  if (activePointerId !== null) {
    filtersResizerRef.value?.releasePointerCapture?.(activePointerId)
  }
}

const onPointerMove = (event: PointerEvent) => {
  if (
    !isResizing.value ||
    (activePointerId !== null && event.pointerId !== activePointerId)
  ) {
    return
  }

  event.preventDefault()

  const deltaX = event.clientX - initialPointerX
  const nextWidth = clampFiltersPanelWidth(initialPanelWidth + deltaX)
  filtersPanelWidth.value = nextWidth
}

const onPointerEnd = (event: PointerEvent) => {
  if (
    !isResizing.value ||
    (activePointerId !== null && event.pointerId !== activePointerId)
  ) {
    return
  }

  isResizing.value = false
  activePointerId = null
  initialPointerX = 0
  initialPanelWidth = clampFiltersPanelWidth(filtersPanelWidth.value)

  if (event.pointerId !== undefined) {
    filtersResizerRef.value?.releasePointerCapture?.(event.pointerId)
  }

  removePointerListeners()
}

const onResizeHandlePointerDown = (event: PointerEvent) => {
  if (!isDesktop.value || !isFiltersColumnVisible.value) {
    return
  }

  event.preventDefault()

  removePointerListeners()

  isResizing.value = true
  activePointerId = event.pointerId
  initialPointerX = event.clientX
  const sidebarRect = filtersSidebarRef.value?.getBoundingClientRect()
  initialPanelWidth = sidebarRect
    ? clampFiltersPanelWidth(sidebarRect.width)
    : clampFiltersPanelWidth(filtersPanelWidth.value)

  filtersPanelWidth.value = initialPanelWidth

  filtersResizerRef.value?.setPointerCapture?.(event.pointerId)

  if (!stopPointerMove) {
    stopPointerMove = useEventListener(window, 'pointermove', onPointerMove)
  }

  if (!stopPointerUp) {
    stopPointerUp = useEventListener(window, 'pointerup', onPointerEnd)
  }

  if (!stopPointerCancel) {
    stopPointerCancel = useEventListener(window, 'pointercancel', onPointerEnd)
  }
}

watch(
  isDesktop,
  (value, previous) => {
    if (value) {
      filtersDrawer.value = false

      if (previous === false) {
        initialPanelWidth = clampFiltersPanelWidth(filtersPanelWidth.value)
      }

      return
    }

    filtersDrawer.value = false
    removePointerListeners()
    isResizing.value = false
    activePointerId = null
    initialPointerX = 0
    initialPanelWidth = clampFiltersPanelWidth(filtersPanelWidth.value)
  },
  { immediate: true }
)

watch(filtersCollapsed, collapsed => {
  if (collapsed) {
    removePointerListeners()
    isResizing.value = false
    activePointerId = null
    initialPointerX = 0
  }
})

const onToggleFiltersVisibility = () => {
  filtersCollapsed.value = !filtersCollapsed.value
}

/** Once the button that had the focus is gone, the one that undoes its action takes it. */
const focusOnceShown = async (id: string) => {
  await nextTick()
  document.getElementById(id)?.focus()
}

const onCollapseFilters = () => {
  filtersCollapsed.value = true
  if (isRefineColumnEnabled) {
    focusOnceShown(FILTERS_REOPEN_BUTTON_ID)
  }
}

const onReopenFilters = () => {
  filtersCollapsed.value = false
  focusOnceShown(FILTERS_COLLAPSE_BUTTON_ID)
}

if (isRefineColumnEnabled) {
  watch(filtersDrawer, isOpen => {
    if (!isDesktop.value) {
      focusOnceShown(
        isOpen ? FILTERS_CLOSE_BUTTON_ID : FILTERS_DRAWER_BUTTON_ID
      )
    }
  })
}

const viewMode = ref<CategoryViewMode>(CATEGORY_DEFAULT_VIEW_MODE)
const pageNumber = ref(initialPageNumber)
const sortField = ref<string | null>(null)
const sortOrder = ref<'asc' | 'desc'>('desc')
const activeSubsetIds = ref<string[]>([])
const manualFilters = ref<FilterRequestDto>({})
const isNudgeWizardOpen = ref(false)
const impactExpanded = ref(false)
const technicalExpanded = ref(false)
const filterSearchTerm = ref('')
const lastAppliedDefaultSort = ref<string | null>(null)

const areFiltersEqual = (
  left: FilterRequestDto,
  right: FilterRequestDto
): boolean => {
  const leftFilters = left.filters ?? []
  const rightFilters = right.filters ?? []

  if (leftFilters.length !== rightFilters.length) {
    return false
  }

  return leftFilters.every((filter, index) => {
    const other = rightFilters[index]
    return JSON.stringify(filter) === JSON.stringify(other)
  })
}

const extractFilterFields = (filters: FilterRequestDto): string[] => {
  const fields = (filters.filters ?? [])
    .map(filter => filter.field)
    .filter((field): field is string => Boolean(field))

  return Array.from(new Set(fields))
}

const emitFilterChange = (overrides: FilterChangeOverrides) => {
  trackFilterChange({
    categoryId: category.value?.id ?? null,
    categorySlug: slug,
    action: overrides.action ?? 'updated',
    source: overrides.source ?? null,
    filtersCount: overrides.filtersCount ?? manualFilters.value.filters?.length,
    filterFields:
      overrides.filterFields ?? extractFilterFields(manualFilters.value),
    subsetIds: overrides.subsetIds ?? activeSubsetIds.value,
    subCategoryId: overrides.subCategoryId,
  })
}

function arraysEqual<T>(left: T[], right: T[]): boolean {
  if (left.length !== right.length) {
    return false
  }

  return left.every((value, index) => value === right[index])
}

const subsetMap = computed(() => {
  const map = new Map<string, VerticalSubsetDto>()
  const availableSubsets = category.value?.subsets ?? []

  availableSubsets
    .filter((subset): subset is VerticalSubsetDto =>
      Boolean(subset && subset.id)
    )
    .forEach(subset => {
      if (subset.id) {
        map.set(subset.id, subset)
      }
    })

  return map
})

const DEFAULT_SUBSET_GROUP_KEY = 'ungrouped'

const getSubsetGroupKey = (
  subset: VerticalSubsetDto | undefined | null
): string => {
  return subset?.group ?? DEFAULT_SUBSET_GROUP_KEY
}

const normalizeActiveSubsetIds = (subsetIds: string[]): string[] => {
  const seenGroups = new Set<string>()
  const normalized: string[] = []

  subsetIds.forEach(subsetId => {
    const subset = subsetMap.value.get(subsetId)
    const groupKey = subset ? getSubsetGroupKey(subset) : subsetId
    if (seenGroups.has(groupKey)) {
      return
    }

    seenGroups.add(groupKey)
    normalized.push(subsetId)
  })

  return normalized
}

/**
 * List state without what the page shows by default: the default list has an empty hash, and no `sort` means the
 * default sort, read or written (GOU-5082).
 */
const toCanonicalState = (state: CategoryHashState): CategoryHashState => {
  const sort = state.sort?.sorts?.[0]
  const sortEntry = { field: sort?.field, order: sort?.order ?? 'desc' }
  const isDefaultSort =
    !sortEntry.field ||
    (sortEntry.field === defaultSortField.value && sortEntry.order === 'desc')

  return {
    filters: state.filters?.filters?.length
      ? { filters: state.filters.filters }
      : undefined,
    activeSubsets: state.activeSubsets,
    view: state.view === CATEGORY_DEFAULT_VIEW_MODE ? undefined : state.view,
    sort: isDefaultSort ? undefined : { sorts: [sortEntry] },
    impactExpanded: state.impactExpanded || undefined,
    technicalExpanded: state.technicalExpanded || undefined,
  }
}

/** What the page applies of the hash. The `search` term of an older link is ignored, nothing could clear it (GOU-4817). */
const readAddressState = (): CategoryHashState => {
  const payload = deserializeCategoryHashState(route.hash.slice(1))

  return toCanonicalState({
    ...payload,
    filters: {
      filters: payload?.filters?.filters
        ?.map(filter => ({ ...filter }))
        .filter(
          filter => isAdmin.value || filter.field !== ADMIN_EXCLUDED_FIELD
        ),
    },
    activeSubsets: normalizeActiveSubsetIds(payload?.activeSubsets ?? []),
  })
}

const applyAddressState = () => {
  const state = readAddressState()
  const sort = state.sort?.sorts?.[0]

  viewMode.value = state.view ?? CATEGORY_DEFAULT_VIEW_MODE

  if (sort?.field) {
    sortField.value = sort.field
    sortOrder.value = sort.order ?? 'desc'
  } else {
    applyDefaultSort()
  }

  const nextFilters = state.filters ?? {}
  if (!areFiltersEqual(manualFilters.value, nextFilters)) {
    manualFilters.value = nextFilters
  }

  const nextActiveSubsets = state.activeSubsets ?? []
  if (!arraysEqual(activeSubsetIds.value, nextActiveSubsets)) {
    activeSubsetIds.value = nextActiveSubsets
  }

  impactExpanded.value = state.impactExpanded ?? false
  technicalExpanded.value = state.technicalExpanded ?? false
}

const subsetFilters = computed(() =>
  buildFilterRequestFromSubsets(
    category.value?.subsets ?? [],
    activeSubsetIds.value
  )
)

const buildSubsetClauseLabel = (filter: Filter): string => {
  const mapping = filter.field ?? ''
  const fallbackField = mapping || 'field'
  const metadata = mapping ? filterFieldMap.value[mapping] : undefined
  const fieldLabel =
    resolveFilterFieldTitle(metadata, t, fallbackField) || fallbackField

  if (filter.operator === 'term') {
    const term = filter.terms?.[0] ?? ''
    return term ? `${fieldLabel}: ${term}` : fieldLabel
  }

  const bounds: string[] = []

  if (typeof filter.min === 'number') {
    bounds.push(
      t(
        filter.minExclusive
          ? 'category.fastFilters.operator.strictlyGreaterThan'
          : 'category.fastFilters.operator.greaterThan',
        { value: filter.min }
      )
    )
  }

  if (typeof filter.max === 'number') {
    bounds.push(
      t(
        filter.maxExclusive
          ? 'category.fastFilters.operator.strictlyLowerThan'
          : 'category.fastFilters.operator.lowerThan',
        { value: filter.max }
      )
    )
  }

  if (!bounds.length) {
    return fieldLabel
  }

  return `${fieldLabel}: ${bounds.join(' · ')}`
}

const activeSubsetClauses = computed<CategorySubsetClause[]>(() => {
  return activeSubsetIds.value.flatMap(subsetId => {
    const subset = subsetMap.value.get(subsetId)
    if (!subset) {
      return []
    }

    const filters = convertSubsetCriteriaToFilters(subset)

    return filters.map((filter, index) => ({
      id: `${subsetId}-${index}`,
      subsetId,
      filter,
      index,
      label: buildSubsetClauseLabel(filter),
    }))
  })
})

const hasActiveFilters = computed(() => {
  const manualCount = manualFilters.value.filters?.length ?? 0
  return manualCount > 0 || activeSubsetClauses.value.length > 0
})

const activeFiltersCount = computed(
  () =>
    (manualFilters.value.filters?.length ?? 0) +
    activeSubsetClauses.value.length
)

const combinedFilters = computed<FilterRequestDto | undefined>(() =>
  mergeFilterRequests(
    subCategoryBaseFilters.value,
    mergeFilterRequests(subsetFilters.value, manualFilters.value)
  )
)

const pageSize = computed(() => CATEGORY_PAGE_SIZES[viewMode.value])

const hasSortOptions = computed(() => {
  const options = sortOptions.value
  return Boolean(
    options?.global?.length ||
    options?.impact?.length ||
    options?.technical?.length
  )
})

type SortFieldItem = {
  title: string
  value: string
}

type SortMenuItem =
  | SortFieldItem
  | {
      type: 'subheader'
      title: string
    }
  | {
      type: 'divider'
    }

type PrimarySortStrategy = {
  key: string
  candidates: readonly string[]
  matcher?: RegExp
}

const PRIMARY_SORT_STRATEGY: readonly PrimarySortStrategy[] = [
  {
    key: 'relevance',
    candidates: ['_score', 'relevance', 'scores.RELEVANCE.value'],
  },
  {
    key: 'impact',
    candidates: [ECOSCORE_RELATIVE_FIELD],
  },
  {
    key: 'price',
    candidates: ['price.minPrice.price'],
  },
  {
    key: 'popularity',
    candidates: ['offersCount', 'offers.offersCount', 'popularity'],
  },
  {
    key: 'novelty',
    candidates: ['createdAt', 'updatedAt', 'releaseDate', 'dateCreated'],
    matcher: /(created|updated|release|novel|new|date)/i,
  },
]

type SortFieldEntry = {
  mapping: string
  field: FieldMetadataDto
}

const allSortFieldEntries = computed<SortFieldEntry[]>(() => {
  const fields = [
    ...(sortOptions.value?.global ?? []),
    ...(sortOptions.value?.impact ?? []),
    ...(sortOptions.value?.technical ?? []),
  ]

  const seen = new Set<string>()

  return fields
    .filter(
      field => typeof field.mapping === 'string' && Boolean(field.mapping)
    )
    .filter(field => {
      const mapping = field.mapping as string

      if (seen.has(mapping)) {
        return false
      }

      seen.add(mapping)
      return true
    })
    .map(field => ({
      mapping: field.mapping as string,
      field,
    }))
})

const sortFieldEntries = computed(() => allSortFieldEntries.value)

const sortFieldItems = computed<SortFieldItem[]>(() => {
  const fieldMap = new Map(
    sortFieldEntries.value.map(entry => [entry.mapping, entry.field])
  )

  if (fieldMap.size === 0) {
    return [
      {
        value: ECOSCORE_RELATIVE_FIELD,
        title: t('category.products.sort.fields.impactScore'),
      },
    ]
  }

  const items = sortFieldEntries.value
    .map(entry => ({
      value: entry.mapping,
      title: resolveSortFieldTitle(entry.field, t),
    }))
    .sort((a, b) => a.title.localeCompare(b.title))

  return deduplicateSortItemsByTitle(items)
})

const primarySortItems = computed<SortFieldItem[]>(() => {
  const byValue = new Map(sortFieldItems.value.map(item => [item.value, item]))
  const primary: SortFieldItem[] = []
  const used = new Set<string>()

  PRIMARY_SORT_STRATEGY.forEach(strategy => {
    let selected: SortFieldItem | undefined

    for (const candidate of strategy.candidates) {
      const current = byValue.get(candidate)
      if (current) {
        selected = current
        break
      }
    }

    if (!selected && strategy.matcher) {
      selected = sortFieldItems.value.find(item =>
        strategy.matcher?.test(item.value)
      )
    }

    if (selected && !used.has(selected.value)) {
      primary.push(selected)
      used.add(selected.value)
    }
  })

  return primary
})

const advancedSortItems = computed<SortFieldItem[]>(() => {
  const primaryValues = new Set(primarySortItems.value.map(item => item.value))

  return sortFieldItems.value.filter(item => !primaryValues.has(item.value))
})

const defaultSortField = computed<string | null>(() => {
  const firstItem = primarySortItems.value[0] ?? advancedSortItems.value[0]

  if (firstItem) {
    return firstItem.value
  }

  return hasSortOptions.value ? null : ECOSCORE_RELATIVE_FIELD
})

const sortItems = computed<SortMenuItem[]>(() => {
  if (sortFieldItems.value.length === 0) {
    return []
  }

  const items: SortMenuItem[] = []
  const defaultField = defaultSortField.value

  const withDefaultLabel = (option: SortFieldItem): SortFieldItem => {
    if (option.value !== defaultField) {
      return option
    }

    return {
      ...option,
      title: t('category.products.sort.defaultLabel', { label: option.title }),
    }
  }

  const group = (title: string, options: SortFieldItem[]) => {
    if (!options.length) {
      return
    }

    if (items.length > 0) {
      items.push({ type: 'divider' })
    }

    items.push({ type: 'subheader', title })
    items.push(...options.map(withDefaultLabel))
  }

  group(t('category.products.sort.groups.main'), primarySortItems.value)
  group(t('category.products.sort.groups.advanced'), advancedSortItems.value)

  return items
})

const applyDefaultSort = () => {
  if (!defaultSortField.value) {
    sortField.value = null
    sortOrder.value = 'desc'
    lastAppliedDefaultSort.value = null
    return false
  }

  sortField.value = defaultSortField.value
  sortOrder.value = 'desc'
  lastAppliedDefaultSort.value = defaultSortField.value
  return true
}
const sortFieldMap = computed<Record<string, FieldMetadataDto>>(() => {
  return sortFieldEntries.value.reduce<Record<string, FieldMetadataDto>>(
    (accumulator, entry) => {
      accumulator[entry.mapping] = entry.field
      return accumulator
    },
    {}
  )
})

watch(defaultSortField, (value, previous) => {
  if (!value) {
    if (!sortField.value) {
      sortOrder.value = 'desc'
    }
    lastAppliedDefaultSort.value = null
    return
  }

  if (
    !sortField.value ||
    sortField.value === previous ||
    sortField.value === lastAppliedDefaultSort.value
  ) {
    applyDefaultSort()
  }
})

const isUnavailableSort = (field: string | null | undefined): boolean =>
  Boolean(field && hasSortOptions.value && !(field in sortFieldMap.value))

// A shared link may carry a field the API does not sort on (any more), which it answers with a 400: once the
// sortable fields are known, fall back on the default sort (GOU-4871).
const resetUnavailableSort = () => {
  if (isUnavailableSort(sortField.value)) {
    applyDefaultSort()
  }
}

watch([sortField, sortFieldMap], resetUnavailableSort)

const sortRequest = computed<SortRequestDto | undefined>(() => {
  if (!sortField.value) {
    return undefined
  }

  return {
    sorts: [
      {
        field: sortField.value,
        order: sortOrder.value,
      },
    ],
  }
})

const currentProducts = computed(() => productsData.value?.products?.data ?? [])
// The SSR page of a hub, never the refetched one: the hub Top 5 keeps the
// default ImpactScore ranking whatever the filters or sort chosen afterwards.
const hubRankedProducts = computed(
  () => initialProductsData.value?.products?.data ?? []
)
const hubRankedTotal = computed(
  () => initialProductsData.value?.products?.page?.totalElements ?? null
)

// GOU-5129: with the column, the banner of a category holds one sentence. The column and the footer carry its
// links, the block under the list its text.
const isBannerReduced = computed(
  () => isRefineColumnEnabled && !isSubCategoryPage.value
)
const bannerSentence = computed(() => {
  const criteria = category.value?.comparisonCriteria?.trim()
  if (!isBannerReduced.value || !criteria) {
    return null
  }
  // The total of the category, whatever the filters.
  const total = hubRankedTotal.value
  return total
    ? translatePlural('category.hero.comparison', total, {
        count: new Intl.NumberFormat(locale.value).format(total),
        criteria,
      })
    : t('category.hero.comparisonWithoutCount', { criteria })
})

const showNotRatedAfterRatedNotice = computed(() =>
  shouldShowNotRatedAfterRatedNotice(sortField.value, currentProducts.value)
)
const resultsCount = computed(
  () => productsData.value?.products?.page?.totalElements ?? 0
)

const productListJsonLd = computed(() =>
  buildCategoryItemListJsonLd({
    name: seoTitle.value,
    numberOfItems: resultsCount.value,
    url: canonicalUrl.value,
    productUrls: currentProducts.value
      .slice(0, 20)
      .map(product => toAbsoluteUrl(product.fullSlug)),
  })
)

const structuredDataScripts = computed(() => {
  const scripts: StructuredDataScript[] = []

  if (breadcrumbJsonLd.value) {
    scripts.push({
      key: 'category-breadcrumb-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(breadcrumbJsonLd.value),
    })
  }

  if (productListJsonLd.value) {
    scripts.push({
      key: 'category-product-list-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(productListJsonLd.value),
    })
  }

  return scripts
})

let structuredDataHeadEntry: ReturnType<typeof useHead> | null = null

watch(
  structuredDataScripts,
  scripts => {
    structuredDataHeadEntry?.dispose?.()

    if (!scripts.length) {
      structuredDataHeadEntry = null
      return
    }

    structuredDataHeadEntry = useHead({
      script: scripts,
    })
  },
  { immediate: true }
)

const pageCount = computed(
  () => productsData.value?.products?.page?.totalPages ?? 1
)

useHead(() => ({
  link: [
    { rel: 'canonical', href: canonicalUrl.value },
    ...(queryPage.value > 1
      ? [{ rel: 'prev' as const, href: buildPageUrl(queryPage.value - 1) }]
      : []),
    ...(queryPage.value < pageCount.value
      ? [{ rel: 'next' as const, href: buildPageUrl(queryPage.value + 1) }]
      : []),
  ],
}))
const currentAggregations = computed<AggregationResponseDto[]>(
  () => productsData.value?.aggregations ?? []
)

// Labels of the value codes shown by the active filter chips (ADR 0025, section 10)
const aggregationValueLabels = computed(() =>
  collectAggregationValueLabels([
    ...Object.values(baselineAggregationMap.value),
    ...currentAggregations.value,
  ])
)

const captureBaselineAggregations = (
  aggregations: AggregationResponseDto[] | null | undefined
) => {
  if (!aggregations || !aggregations.length) {
    baselineAggregationMap.value = {}
    return
  }

  baselineAggregationMap.value = aggregations.reduce<
    Record<string, AggregationResponseDto>
  >((accumulator, aggregation) => {
    if (aggregation.field) {
      accumulator[aggregation.field] = aggregation
    }

    return accumulator
  }, {})
}

watch(
  () => ({
    aggregations: productsData.value?.aggregations ?? null,
    manualFiltersCount: manualFilters.value.filters?.length ?? 0,
  }),
  (state, previous) => {
    if (state.manualFiltersCount !== 0) {
      return
    }

    if (!state.aggregations || !state.aggregations.length) {
      baselineAggregationMap.value = {}
      return
    }

    if (state.aggregations === previous?.aggregations) {
      return
    }

    captureBaselineAggregations(state.aggregations)
  },
  { immediate: true }
)

watch(
  () => verticalId.value,
  () => {
    baselineAggregationMap.value = {}
  }
)

const hasDocumentation = computed(() => {
  const wikiCount = category.value?.wikiPages?.length ?? 0
  const guideCount = category.value?.guides?.length ?? 0

  return wikiCount + guideCount > 0
})

const tableFields = computed<FieldMetadataDto[]>(() => {
  const fields: FieldMetadataDto[] = [
    ...(filterOptions.value?.global ?? []),
    ...(filterOptions.value?.impact ?? []),
    ...(filterOptions.value?.technical ?? []),
  ]

  if (adminFilterFields.value.length) {
    fields.push(...adminFilterFields.value)
  }

  return deduplicateFieldMetadataList(fields)
})

const filterFieldMap = computed<Record<string, FieldMetadataDto>>(() => {
  return tableFields.value.reduce<Record<string, FieldMetadataDto>>(
    (accumulator, field) => {
      if (field.mapping) {
        accumulator[String(field.mapping)] = field
      }

      return accumulator
    },
    // The choices of the column filter on fields the filters API does not list.
    isRefineColumnEnabled && category.value
      ? buildAttributeFieldMap(category.value)
      : {}
  )
})

const refineFields = computed(() =>
  isRefineColumnEnabled && category.value
    ? buildRefineFields(category.value, filterOptions.value)
    : []
)

const refineColumn = computed(() =>
  isRefineColumnEnabled && category.value
    ? {
        category: category.value,
        activeSubCategoryId: activeSubCategory.value?.id ?? null,
        state: {
          filters: manualFilters.value.filters ?? [],
          subsetIds: activeSubsetIds.value,
        },
        fields: refineFields.value,
        visible: isFiltersColumnVisible.value || filtersDrawer.value,
      }
    : null
)

const combinedFieldMap = computed<Record<string, FieldMetadataDto>>(() => ({
  ...filterFieldMap.value,
  ...sortFieldMap.value,
}))

// List cards on mobile and desktop (GOU-4357); the table is a desktop view.
const showsTable = computed(() => isDesktop.value && viewMode.value === 'table')

const viewComponent = computed(() =>
  showsTable.value ? CategoryProductTable : ListProductGrid
)

const popularAttributes = computed(
  () => category.value?.popularAttributes ?? []
)

const attributeKeys = computed(() => {
  const technical = category.value?.technicalFilters ?? []
  const eco = category.value?.ecoFilters ?? []

  return Array.from(
    new Set(
      [...technical, ...eco].filter((entry): entry is string => Boolean(entry))
    )
  )
})

const attributeConfigMap = computed<Record<string, AttributeConfigDto>>(() => {
  const configs = category.value?.attributesConfig?.configs ?? []

  return configs.reduce<Record<string, AttributeConfigDto>>(
    (accumulator, config) => {
      if (config?.key) {
        accumulator[config.key] = config
      }

      return accumulator
    },
    {}
  )
})

const viewComponentProps = computed(() => {
  const base = {
    products: currentProducts.value,
    popularAttributes: popularAttributes.value,
  }

  if (showsTable.value) {
    return {
      ...base,
      itemsPerPage: pageSize.value,
      sortField: sortField.value,
      sortOrder: sortOrder.value,
      attributeKeys: attributeKeys.value,
      attributeConfigs: attributeConfigMap.value,
      fieldMetadata: combinedFieldMap.value,
    }
  }

  const listTracking: ListProductClickContext = {
    pageType: isSubCategoryPage.value ? 'subcategory' : 'category',
    vertical: verticalId.value,
    offset: pageNumber.value * pageSize.value,
  }

  return {
    ...base,
    titleTag: 'h2' as const,
    nofollowLinks: shouldRestrictCategoryProducts.value,
    disabled: shouldRestrictCategoryProducts.value,
    listTracking,
  }
})

const loadingProducts = ref(false)
const hasHydrated = ref(false)

const skeletonCardCount = computed(() => (isDesktop.value ? 9 : 4))

const isDefaultQueryState = computed(() => {
  const hasDefaultFilters = !manualFilters.value.filters?.length
  const hasDefaultSubsets = activeSubsetIds.value.length === 0
  const hasDefaultPaging =
    pageNumber.value === initialPageNumber &&
    viewMode.value === CATEGORY_DEFAULT_VIEW_MODE
  const hasDefaultSort =
    (sortField.value === null ||
      sortField.value === lastAppliedDefaultSort.value) &&
    sortOrder.value === 'desc'

  return (
    hasDefaultFilters && hasDefaultSubsets && hasDefaultPaging && hasDefaultSort
  )
})

const isUsingInitialProductsData = computed(() => {
  if (!initialProductsData.value) {
    return false
  }

  return (
    // `productsData` is a deep `ref` (reactive proxy) while `initialProductsData` keeps the raw
    // object: compare raw values, otherwise the SSR list is always considered stale.
    toRaw(productsData.value) === toRaw(initialProductsData.value) &&
    isDefaultQueryState.value &&
    matchesCategoryInitialSort(sortField.value, sortOrder.value)
  )
})

const shouldFetchFreshProducts = computed(
  () => hasHydrated.value && !isUsingInitialProductsData.value
)

const NON_AGGREGATABLE_FIELDS = new Set([
  'attributes.referentielAttributes.MODEL',
])

// Condition and brand are surfaced through dedicated controls (offers-state toggle and the
// Marque block) rather than the grouped field options, so their aggregations must be requested
// explicitly to keep the counts populated.
const ALWAYS_AGGREGATED_FIELDS: FieldMetadataDto[] = [
  { mapping: 'price.conditions', title: null, valueType: 'text' },
  {
    mapping: 'attributes.referentielAttributes.BRAND',
    title: null,
    valueType: 'text',
  },
]

const buildAggregationRequest = (
  options: ProductFieldOptionsResponse | null,
  extraFields: FieldMetadataDto[] = []
): AggregationRequestDto | undefined => {
  const fields = [
    ...(options?.global ?? []),
    ...(options?.impact ?? []),
    ...(options?.technical ?? []),
    ...ALWAYS_AGGREGATED_FIELDS,
    ...extraFields,
  ]

  const seen = new Set<string>()
  const aggs: Agg[] = []

  fields.forEach(field => {
    if (
      !field.mapping ||
      seen.has(field.mapping) ||
      NON_AGGREGATABLE_FIELDS.has(field.mapping)
    ) {
      return
    }

    seen.add(field.mapping)

    const agg: Agg = {
      name: field.mapping,
      field: field.mapping,
      type:
        field.valueType === 'numeric' ? AggTypeEnum.Range : AggTypeEnum.Terms,
    }

    if (field.aggregationConfiguration?.buckets != null) {
      agg.buckets = field.aggregationConfiguration.buckets
    }

    if (field.aggregationConfiguration?.interval != null) {
      agg.step = field.aggregationConfiguration.interval
    }

    aggs.push(agg)
  })

  return aggs.length ? { aggs } : undefined
}

// `silent` refreshes the data (aggregations) without showing skeletons nor surfacing errors,
// so the SSR-rendered list stays visible.
let productsRequestId = 0

const fetchProducts = async ({ silent = false }: { silent?: boolean } = {}) => {
  if (!verticalId.value || !hasHydrated.value) {
    return
  }

  const requestId = ++productsRequestId

  if (!silent) {
    loadingProducts.value = true
    productError.value = null
  }

  try {
    const response = await csrfFetch<ProductCardSearchResponseDto>(
      '/api/products/cards',
      {
        method: 'POST',
        body: {
          verticalId: verticalId.value,
          pageNumber: pageNumber.value,
          pageSize: pageSize.value,
          sort: sortRequest.value,
          filters: combinedFilters.value,
          aggs: buildAggregationRequest(filterOptions.value, [
            ...adminFilterFields.value,
            ...refineFields.value.map(({ field }) => field),
          ]),
        } satisfies ProductCardsPayload,
      }
    )

    // A newer request (user action during the silent refresh) wins.
    if (requestId !== productsRequestId) {
      return
    }
    productsData.value = response
  } catch (error) {
    console.error(
      `[CategoryPage] Failed to search products for vertical "${verticalId.value}":`,
      error
    )
    if (!silent && requestId === productsRequestId) {
      productsData.value = null
      productError.value = t('category.products.fetchError')
    }
  } finally {
    if (!silent && requestId === productsRequestId) {
      loadingProducts.value = false
    }
  }
}

const debouncedFetch = useDebounceFn(() => {
  if (import.meta.client) {
    fetchProducts()
  }
}, 250)

watch(
  [viewMode, sortField, sortOrder, manualFilters, activeSubsetIds, pageNumber],
  () => {
    if (shouldFetchFreshProducts.value) {
      debouncedFetch()
    }
  },
  { deep: true }
)

watch(
  () => filterOptions.value,
  value => {
    if (value && shouldFetchFreshProducts.value) {
      fetchProducts()
    }
  }
)

watch(isAdmin, value => {
  if (!value) {
    const existing = manualFilters.value.filters ?? []
    const filtered = existing.filter(
      filter => filter.field !== ADMIN_EXCLUDED_FIELD
    )

    if (filtered.length !== existing.length) {
      manualFilters.value = filtered.length ? { filters: filtered } : {}
    }

    return
  }

  if (shouldFetchFreshProducts.value) {
    debouncedFetch()
  }
})

const listState = computed(() =>
  toCanonicalState({
    filters: manualFilters.value,
    activeSubsets: activeSubsetIds.value,
    view: viewMode.value,
    sort: sortRequest.value,
    impactExpanded: impactExpanded.value,
    technicalExpanded: technicalExpanded.value,
  })
)
const listHash = computed(() => buildCategoryHash(listState.value))

const resolveSortGroup = (
  field: string | null
): 'primary' | 'advanced' | 'unknown' => {
  if (!field) {
    return 'unknown'
  }

  if (primarySortItems.value.some(item => item.value === field)) {
    return 'primary'
  }

  if (advancedSortItems.value.some(item => item.value === field)) {
    return 'advanced'
  }

  return 'unknown'
}

const trackSortUsageEvent = (
  action: 'exposed' | 'selected' | 'order-updated',
  overrides: {
    selectedField?: string | null
    sortOrder?: 'asc' | 'desc'
  } = {}
) => {
  trackSortUsage({
    categoryId: category.value?.id ?? null,
    categorySlug: slug,
    action,
    selectedField: overrides.selectedField ?? sortField.value,
    selectedGroup: resolveSortGroup(overrides.selectedField ?? sortField.value),
    sortOrder: overrides.sortOrder ?? sortOrder.value,
    defaultField: defaultSortField.value,
    primaryOptions: primarySortItems.value.map(item => item.value),
    advancedOptions: advancedSortItems.value.map(item => item.value),
    totalOptions: sortFieldItems.value.length,
  })
}

const onToolbarSortFieldUpdate = (selected: string | null) => {
  // A cleared sort is the default one.
  const field = selected ?? defaultSortField.value
  if (sortField.value === field) {
    return
  }

  sortField.value = field
  trackSortUsageEvent('selected', { selectedField: field })
}

const onToolbarSortOrderUpdate = (order: 'asc' | 'desc') => {
  if (sortOrder.value === order) {
    return
  }

  sortOrder.value = order
  trackSortUsageEvent('order-updated', { sortOrder: order })
}
const onTableSortFieldUpdate = (field: string | null) => {
  onToolbarSortFieldUpdate(field)
}

const onTableSortOrderUpdate = (order: 'asc' | 'desc') => {
  onToolbarSortOrderUpdate(order)
}

const buildPageLocation = (page: number) => {
  const query = { ...route.query }
  if (page > 1) {
    query.page = String(page)
  } else {
    delete query.page
  }
  // The server does not know the hash: its links, and the first ones of the browser, go without.
  const hash = hasHydrated.value ? listHash.value : ''
  return { path: route.path, query, ...(hash ? { hash } : {}) }
}

/** The state without the folded sections of the filters, which do not change the list. */
const buildListKey = (state: CategoryHashState) =>
  buildCategoryHash({
    ...state,
    impactExpanded: undefined,
    technicalExpanded: undefined,
  })

// The address is the source of truth: links, back and forward go through it, and the list follows.
watch([() => route.hash, queryPage], () => {
  pageNumber.value = queryPage.value - 1
  applyAddressState()
})

/** The address asked for by the page, until its navigation ends. */
let requestedAddress: RouteLocation | null = null

const writeAddress = (
  navigate: typeof router.push,
  location: RouteLocationAsPath
) => {
  const requested = router.resolve(location)
  requestedAddress = requested

  navigate({ ...location, state: { [KEEP_SCROLL_STATE]: true } })
    .catch(error => {
      if (!isNavigationFailure(error)) {
        console.error('Failed to update the category address.', error)
      }
    })
    .finally(() => {
      if (requestedAddress === requested) {
        requestedAddress = null
      }
    })
}

// The only place that writes the address, page and hash together: one gesture is one history entry (GOU-5082).
// States are compared, not strings: a state read from the address writes nothing, however the link spells it.
watch([listHash, pageNumber, hasHydrated, () => route.hash], () => {
  if (!import.meta.client || !hasHydrated.value) {
    return
  }

  const addressState = readAddressState()
  const isSameList =
    buildListKey(listState.value) === buildListKey(addressState)
  const isSamePage = pageNumber.value === queryPage.value - 1

  if (
    isSameList &&
    isSamePage &&
    listHash.value === buildCategoryHash(addressState)
  ) {
    // The visitor came back to the current address before the requested one was reached: asking for the current one
    // cancels the other, which would apply the undone choice again (GOU-5164). Without `force`, vue-router sees a
    // duplicate and scrolls to the top.
    if (requestedAddress && requestedAddress.fullPath !== route.fullPath) {
      const { path, query, hash } = route
      writeAddress(router.replace, { path, query, hash, force: true })
    }
    return
  }

  // "Back" must not find a refused sort again, nor stop at a section unfolded in the filters.
  const isRefusedSort = isUnavailableSort(addressState.sort?.sorts?.[0]?.field)
  const isGesture = !isRefusedSort && !(isSameList && isSamePage)
  // Another list starts on its first page.
  const page = isGesture && !isSameList ? 1 : pageNumber.value + 1

  writeAddress(
    isGesture ? router.push : router.replace,
    buildPageLocation(page)
  )
})

onMounted(async () => {
  applyAddressState()

  if (verticalId.value) {
    try {
      await Promise.all([loadFilterOptions(), loadSortOptions()])
      resetUnavailableSort()
      trackSortUsageEvent('exposed')
    } catch (err) {
      console.error('Failed to load filter/sort options:', err)
    }
  }

  hasHydrated.value = true

  if (verticalId.value) {
    try {
      // Default state: keep the SSR list and fetch once, silently, to get the aggregations
      // (the SSR request is sent without `aggs`).
      await fetchProducts({ silent: isUsingInitialProductsData.value })
    } catch (err) {
      console.error('Failed to fetch initial products:', err)
    }
  }
})

onBeforeUnmount(() => {
  structuredDataHeadEntry?.dispose?.()
  structuredDataHeadEntry = null
  removePointerListeners()
})

watch(verticalId, (id, previousId) => {
  if (import.meta.client && id) {
    loadFilterOptions()
    loadSortOptions()
  }

  if (id && id !== previousId) {
    applyAddressState()
  }
})

watch(subsetMap, () => {
  const normalized = normalizeActiveSubsetIds(activeSubsetIds.value)
  if (!arraysEqual(activeSubsetIds.value, normalized)) {
    activeSubsetIds.value = normalized
  }
})

const onToggleSubset = (subsetId: string, active: boolean) => {
  const subset = subsetMap.value.get(subsetId)
  const next = new Set(activeSubsetIds.value)

  if (active) {
    if (subset) {
      const targetGroup = getSubsetGroupKey(subset)

      next.forEach(id => {
        if (id === subsetId) {
          return
        }

        const candidate = subsetMap.value.get(id)
        if (candidate && getSubsetGroupKey(candidate) === targetGroup) {
          next.delete(id)
        }
      })
    }

    next.add(subsetId)
  } else {
    next.delete(subsetId)
  }

  const nextActiveSubsets = normalizeActiveSubsetIds(Array.from(next))
  activeSubsetIds.value = nextActiveSubsets
  emitFilterChange({
    action: active ? 'subset-enabled' : 'subset-disabled',
    source: 'fast-filters',
    subsetIds: nextActiveSubsets,
  })
}

const onRemoveSubsetClause = (clause: CategorySubsetClause) => {
  activeSubsetIds.value = normalizeActiveSubsetIds(
    activeSubsetIds.value.filter(id => id !== clause.subsetId)
  )
  emitFilterChange({
    action: 'subset-removed',
    source: 'active-filters',
    subsetIds: activeSubsetIds.value,
  })

  const subset = subsetMap.value.get(clause.subsetId)
  const remainingFilters = getRemainingSubsetFilters(subset, clause.index)

  if (!remainingFilters.length) {
    return
  }

  const currentManualFilters = manualFilters.value.filters ?? []
  const merged = mergeFiltersWithoutDuplicates(
    currentManualFilters,
    remainingFilters
  )

  manualFilters.value = merged.length ? { filters: merged } : {}
}

const onRemoveManualFilter = (
  field: string,
  type: 'term' | 'range',
  term: string | null
) => {
  const next = removeManualFilter(
    manualFilters.value.filters ?? [],
    field,
    type,
    term
  )

  manualFilters.value = next.length ? { filters: next } : {}
  emitFilterChange({
    action: 'manual-removed',
    source: 'active-filters',
    filterFields: field ? [field] : undefined,
  })
}

const onResetSubsets = () => {
  activeSubsetIds.value = []
}

const onFiltersChange = (filters: FilterRequestDto) => {
  manualFilters.value = filters
  emitFilterChange({
    action: 'manual-updated',
    source: filtersDrawer.value ? 'drawer' : 'sidebar',
  })
}

const onRefineToggle = (state: RefineState) => {
  const isSubset = !arraysEqual(activeSubsetIds.value, state.subsetIds)
  const isEnabled = state.subsetIds.some(
    id => !activeSubsetIds.value.includes(id)
  )

  activeSubsetIds.value = state.subsetIds
  manualFilters.value = state.filters.length ? { filters: state.filters } : {}
  emitFilterChange({
    action: isSubset
      ? isEnabled
        ? 'subset-enabled'
        : 'subset-disabled'
      : 'manual-updated',
    source: 'refine',
  })
}

const onRefineOpen = (page: RefinePage, event: MouseEvent) => {
  const opensElsewhere =
    event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
  if (!opensElsewhere) {
    event.preventDefault()
  }
  if (page.current) {
    return
  }

  emitFilterChange({
    action: page.subCategoryId ? 'subcategory-opened' : 'parent-opened',
    source: 'refine',
    subCategoryId: page.subCategoryId,
  })

  // The link of the page stays bare: only a plain click takes the other choices along.
  if (!opensElsewhere) {
    const { filters, subsetIds } = page.state
    router.push({
      path: page.href,
      hash: buildCategoryHash(
        toCanonicalState({
          ...listState.value,
          filters: filters.length ? { filters } : {},
          activeSubsets: subsetIds,
        })
      ),
    })
  }
}

const applyMobileFilters = () => {
  filtersDrawer.value = false
}

// The drawer ignores route changes (`disable-route-watcher`), as each filter is one. It still closes when the
// visitor leaves the page through one of its links, or goes back.
watch(
  () => router.currentRoute.value.path,
  () => {
    filtersDrawer.value = false
  }
)
useCloseOnBack(filtersDrawer)

const handleNudgeNavigate = () => {
  isNudgeWizardOpen.value = false
  filtersDrawer.value = false
}

const clearAllFilters = () => {
  manualFilters.value = {}
  activeSubsetIds.value = []
  filterSearchTerm.value = ''
  impactExpanded.value = false
  technicalExpanded.value = false
  pageNumber.value = 0
  applyDefaultSort()
  emitFilterChange({
    action: 'cleared',
    source: 'toolbar',
    filtersCount: 0,
    filterFields: [],
    subsetIds: [],
  })
}
</script>

<style scoped lang="sass">
.category-page
  display: flex
  flex-direction: column

  &__container
    --category-page-gutter: var(--space-16)
    max-width: none
    padding-inline: var(--category-page-gutter)

  // The page column (`--layout-content-max-width`, the window here), so the content edge meets the one of the page
  // banner (GOU-4020).
  &__container--column
    max-width: calc(var(--layout-content-max-width) - 2 * var(--space-16) + 2 * var(--category-page-gutter))

  &__fast-filters
    display: flex
    flex-direction: column
    gap: var(--space-12)
    margin-top: var(--space-12)

  &__fast-filters-row
    display: flex
    align-items: center
    gap: var(--space-12)

  &__fast-filters-toggle
    flex: 0 0 auto
    align-self: center
    width: 48px
    height: 48px
    min-width: 48px
    border-radius: var(--radius-pill, 999px)
    background: rgb(var(--v-theme-surface-card))
    box-shadow: var(--shadow-1, 0 14px 28px -24px rgba(var(--v-theme-shadow-primary-600), 0.4))
    color: rgb(var(--v-theme-text-secondary))
    display: inline-flex
    align-items: center
    justify-content: center
    transition: background-color var(--duration-medium) var(--ease-standard), box-shadow var(--duration-medium) var(--ease-standard), transform var(--duration-medium) var(--ease-standard)

    :deep(.v-btn__overlay)
      opacity: 0

    &:hover
      transform: translateY(-1px)

    &:active
      transform: translateY(0)

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-accent-primary-highlight))
      outline-offset: 3px

  &__fast-filters-toggle--collapsed
    background: rgba(var(--v-theme-surface-primary-080), 0.85)
    color: rgb(var(--v-theme-action-secondary))

  &__fast-filters-toggle--expanded
    color: rgb(var(--v-theme-text-secondary))

  &__fast-filters-toggle-icon
    color: inherit
    transform-origin: center
    transition: transform var(--duration-long) var(--ease-standard)
    will-change: transform

  &__fast-filters-toggle-icon--collapsed
    transform: rotate(90deg)

  &__fast-filters-toggle-icon--expanded
    transform: rotate(-90deg)

  @media (prefers-reduced-motion: reduce)
    &__fast-filters-toggle-icon
      transition: none

  &__fast-filters-groups
    flex: 1 1 auto
    min-width: 0

  &__sort
    display: flex
    align-items: center
    gap: var(--space-8)
    flex-wrap: wrap

  &__sort-select
    position: relative
    min-width: 200px

  &__sort-order
    border-radius: var(--radius-pill, 999px)

  &__view-toggle
    border-radius: var(--radius-pill, 999px)

  &__results-count
    margin: 0
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__layout
    display: grid
    position: relative
    row-gap: var(--space-16)
    column-gap: var(--space-16)
    grid-template-columns: minmax(0, 1fr)
    align-items: start
    transition: grid-template-columns var(--duration-long) var(--ease-standard), column-gap var(--duration-long) var(--ease-standard)

  &__filters-drawer
    :deep(.v-navigation-drawer__content)
      padding: 0

  &__filters-surface
    position: sticky
    top: 76px
    align-self: start
    max-height: calc(100vh - 92px)
    display: flex
    flex-direction: column
    border-radius: var(--radius-card, 8px)
    border: 1px solid rgba(var(--v-theme-border-subtle), 0.28)
    background: rgba(var(--v-theme-surface-page), 0.96)
    box-shadow: var(--shadow-2, 0 14px 28px -24px rgba(var(--v-theme-shadow-primary-600), 0.32))
    overflow: hidden
    overscroll-behavior: contain
    transition: width var(--duration-long) var(--ease-standard), opacity var(--duration-medium) var(--ease-standard), box-shadow var(--duration-medium) var(--ease-standard)
    opacity: 1
    visibility: visible

  &__filters-surface--collapsed
    opacity: 0
    visibility: hidden
    pointer-events: none
    box-shadow: none

  &__filters-resizer
    display: none
    position: absolute
    top: 0
    bottom: 0
    left: var(--filters-active-width, 0px)
    transform: translateX(-50%)
    width: var(--filters-resizer-hitbox, 12px)
    cursor: col-resize
    border-radius: var(--radius-pill, 999px)
    background: transparent
    justify-content: center
    align-items: center
    outline: none
    touch-action: none
    z-index: 1
    transition: left var(--duration-long) var(--ease-standard), opacity var(--duration-medium) var(--ease-standard), width var(--duration-long) var(--ease-standard)
    opacity: 1

    &::before
      content: ''
      position: absolute
      left: 50%
      top: 20%
      bottom: 20%
      width: 2px
      border-radius: var(--radius-pill, 999px)
      background: rgba(var(--v-theme-border-subtle), 0.6)
      transform: translateX(-50%)
      transition: background-color var(--duration-medium) var(--ease-standard)

    &:hover::before
      background: rgb(var(--v-theme-border-subtle))

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-accent-primary-highlight))
      outline-offset: 2px

  &__filters-resizer--collapsed
    opacity: 0
    pointer-events: none
    width: 0

  &__filters-content
    display: flex
    flex-direction: column
    gap: var(--space-16)
    flex: 1 1 auto
    padding: var(--space-16)
    overflow-y: auto

  &__filters-actions
    padding: var(--space-8) var(--space-12) 0

  &__filters-extra
    display: flex
    flex-direction: column
    gap: var(--space-16)

  &__filters-cta
    display: flex
    flex-direction: column
    gap: var(--space-12)

  &__assistant-cta
    box-shadow: var(--shadow-1, 0 14px 28px -22px rgba(var(--v-theme-shadow-primary-600), 0.45))

  &__results
    min-height: 420px
    min-width: 0
    display: flex
    flex-direction: column
    gap: var(--space-16)

  &__empty-state
    display: flex
    flex-direction: column
    align-items: center
    justify-content: center
    padding: var(--space-64) var(--space-32)
    text-align: center
    background: rgba(var(--v-theme-surface-card), 0.4)
    backdrop-filter: blur(8px)
    border-radius: var(--radius-card, 8px)
    border: 1px dashed rgba(var(--v-theme-border-subtle), 0.25)
    min-height: 400px
    animation: fade-in var(--duration-long) var(--ease-enter) both

  &__empty-icon-wrapper
    background: rgba(var(--v-theme-surface-band), 0.8)
    padding: var(--space-32)
    border-radius: 50%
    display: flex
    align-items: center
    justify-content: center
    box-shadow: var(--shadow-1, 0 20px 40px -20px rgba(var(--v-theme-shadow-primary-600), 0.3))
    margin-bottom: var(--space-16)

  &__empty-icon
    color: rgb(var(--v-theme-action-secondary))
    opacity: 0.8

  &__pagination
    justify-content: center

  &__read-more
    margin-top: var(--space-32)
    padding: var(--space-24)
    border: 1px solid rgba(var(--v-theme-border-subtle), 0.38)
    border-radius: var(--radius-card, 8px)
    background: rgba(var(--v-theme-surface-page), 0.82)
    box-shadow: var(--shadow-1, 0 14px 30px -26px rgba(var(--v-theme-shadow-primary-600), 0.42))
    color: rgb(var(--v-theme-text-primary))

  &__read-more-header
    display: flex
    align-items: center
    gap: var(--space-12)
    margin-bottom: var(--space-16)

  &__read-more-icon
    color: rgb(var(--v-theme-action-secondary))
    flex: 0 0 auto
    box-shadow: var(--shadow-1, 0 10px 24px -18px rgba(var(--v-theme-shadow-primary-600), 0.55))

  &__read-more-title
    margin: 0
    font-size: 1.25rem
    line-height: 1.35
    font-weight: 700

  &__read-more-copy
    max-width: 920px
    color: rgba(var(--v-theme-text-secondary), 0.98)
    font-size: 1rem
    line-height: 1.7

    :deep(p)
      margin: 0

    :deep(p + p)
      margin-top: var(--space-12)

    :deep(ul),
    :deep(ol)
      margin: var(--space-12) 0 0
      padding-left: var(--space-16)

    :deep(strong)
      color: rgb(var(--v-theme-text-primary))
      font-weight: 700

  &__read-more-copy--long
    margin-top: var(--space-12)

  &__read-more-toggle
    margin-top: var(--space-12)
    padding-inline: 0

  &__documentation-block
    width: 100%
    display: flex
    flex-direction: column
    gap: var(--space-24)

// Desktop and mobile controls follow the viewport, not `isDesktop` alone: the
// server guesses the device from the User-Agent, so a desktop render can reach
// a narrow window (iPad in desktop mode, small browser window) and must look
// like the mobile page until hydration switches the markup (GOU-3204).
// 1145px is Vuetify's `lg` threshold, the one `useDisplay().lgAndUp` uses.
@media (min-width: 1145px)
  .category-page__layout--desktop
    grid-template-columns: var(--filters-active-width) minmax(0, 1fr)
    column-gap: var(--filters-column-gap)

@media (max-width: 1144.98px)
  .category-page__fast-filters--desktop-only,
  .category-page__fast-filters-toggle,
  .category-page__fast-filters-label,
  .category-page__filters-surface
    display: none

@media (min-width: 1280px)
  .category-page__filters-surface
    max-height: calc(100vh - 152px)

  .category-page__filters-resizer
    display: flex

@media (max-width: 959px)
  .category-page__fast-filters
    flex-direction: column
    align-items: stretch

  .category-page__layout
    grid-template-columns: minmax(0, 1fr)

  .category-page__filters-content
    padding: var(--space-16) var(--space-16) var(--space-24)
    overflow-y: visible

  .category-page__filters-actions
    padding: var(--space-8) 0

// DA phase 4, lot 4b (GOU-4714). Full width (choice B of GOU-4593), as the search page: the column read by the
// banner and the content spans the window, with the banner padding as edge (16, then 24 px).
.category-page
  --layout-content-max-width: 100vw

  // The size guide reads as a link of the page (text.link), not in the browser blue, on a 24 px target.
  :deep(.category-size-guide-link__anchor)
    display: inline-flex
    align-items: center
    min-height: 24px
    color: rgb(var(--v-theme-text-link))
    text-underline-offset: 2px

  // GOU-4817. Full width, the running text of the hub keeps a reading measure of about 80 characters (72ch, the "0"
  // of the font, gives 96); its grid stays full width.
  :deep(.category-hub__intro),
  :deep(.category-hub__faq-answer)
    max-width: 60ch

  // 24 px targets (WCAG 2.5.8): the Top 5 links (22 px), the offer links of the price rows (23 px under 600 px, over
  // the card link) and their offers menu (20 px, `size="20"` inline: min-width and min-height win over it).
  :deep(.category-hub__top-name)
    display: inline-flex
    align-items: center
    min-height: 24px

  :deep(.product-price-rows__content)
    min-height: 24px

  :deep(.product-price-rows__more-btn)
    min-width: 24px
    min-height: 24px

@media (min-width: 960px)
  .category-page__container
    --category-page-gutter: var(--space-24)
</style>

<style scoped lang="scss">
.category-page {
  &__assistant-cta {
    box-shadow: var(
      --shadow-1,
      0 4px 6px -1px rgba(0, 0, 0, 0.1),
      0 2px 4px -1px rgba(0, 0, 0, 0.06)
    );
  }

  .shadow-primary {
    box-shadow: var(
      --shadow-1,
      0 12px 24px -8px rgba(var(--v-theme-primary), 0.5)
    ) !important;
  }
}
</style>
