<template>
  <div class="search-page" :class="{ 'search-page--v2': searchPageV2Enabled }">
    <PageHeader
      :eyebrow="t('search.hero.eyebrow')"
      :title="heroTitle"
      :meta="heroMeta"
      :breadcrumbs="heroBreadcrumbs"
      layout="single-column"
      container="lg"
      :class="searchPageV2Enabled ? 'mb-2' : 'mb-8'"
    >
      <form
        class="search-hero__form"
        :class="searchPageV2Enabled ? 'mt-3' : 'mt-6'"
        @submit.prevent="handleSearchSubmit"
      >
        <SearchSuggestField
          v-model="searchInput"
          class="search-hero__field"
          :label="t('search.form.label')"
          :placeholder="t('search.form.placeholder')"
          :aria-label="t('search.form.ariaLabel')"
          :min-chars="MIN_QUERY_LENGTH"
          :enable-suggest="false"
          :enable-voice="true"
          :voice-mobile="true"
          :voice-desktop="true"
          @clear="handleClear"
          @select-category="handleCategorySuggestion"
          @select-product="handleProductSuggestion"
          @submit="handleSearchSubmit"
        >
          <template #append-inner>
            <v-btn
              class="search-hero__submit-icon"
              icon="mdi-arrow-right"
              variant="plain"
              rounded="0"
              size="small"
              type="submit"
              :aria-label="t('search.form.submit')"
            />
          </template>
        </SearchSuggestField>
      </form>

      <p
        v-if="showInitialState"
        class="search-hero__helper mt-4 text-medium-emphasis"
      >
        {{ t('search.states.initial') }}
      </p>
      <p
        v-else-if="showMinimumNotice"
        class="search-hero__helper search-hero__helper--warning mt-4 text-warning"
      >
        {{ t('search.states.minimum', { min: MIN_QUERY_LENGTH }) }}
      </p>
    </PageHeader>

    <!--
      Client-only, like the category filters drawer: rendered on the server, the
      closed temporary drawer sat in the page flow until hydration moved it
      off-screen (CLS 0.62 on desktop).
    -->
    <ClientOnly>
      <v-navigation-drawer
        v-model="filtersOpen"
        location="right"
        width="320"
        temporary
        class="search-page__filters-drawer"
      >
        <div class="pa-4 d-flex align-center justify-space-between">
          <h3 class="text-title-large font-weight-bold mb-0">
            {{ t('category.filters.title') }}
          </h3>
          <v-btn
            icon="mdi-close"
            variant="text"
            density="comfortable"
            @click="filtersOpen = false"
          />
        </div>

        <v-divider />

        <div class="pa-4">
          <CategoryFilterList
            :fields="filterFields"
            :aggregations="productAggregations"
            :baseline-aggregations="baselineAggregations"
            :active-filters="activeFilters"
            @update-range="updateRangeFilter"
            @update-terms="updateTermsFilter"
          />
        </div>
      </v-navigation-drawer>
    </ClientOnly>

    <v-progress-linear
      v-if="
        isMounted &&
        (pending || productsPending || baselinePending || aggsPending)
      "
      class="search-page__loader"
      indeterminate
      color="primary"
      :aria-label="t('search.states.loadingAria')"
      role="progressbar"
    />

    <v-container
      v-if="shouldShowResults"
      class="search-page__results mx-auto w-100"
      :class="searchPageV2Enabled ? 'pt-2 pb-8' : 'py-10 px-4'"
      fluid
    >
      <v-alert
        v-if="hasLoadError"
        type="error"
        variant="tonal"
        border="start"
        prominent
        class="mb-6"
        role="alert"
      >
        <div class="search-page__alert-content">
          <p class="search-page__alert-title">
            {{ t('search.states.error.title') }}
          </p>
          <p class="search-page__alert-description">
            {{ t('search.states.error.description') }}
          </p>
          <!-- Debug info in development -->
          <div v-if="isDev" class="mt-4 text-body-small" style="opacity: 0.7">
            <p v-if="error">Global search error: {{ error }}</p>
            <p v-if="productsError">Products error: {{ productsError }}</p>
            <p v-if="baselineError">Baseline error: {{ baselineError }}</p>
            <p v-if="aggsError">Aggregations error: {{ aggsError }}</p>
          </div>
        </div>
        <template #append>
          <v-btn color="action-secondary" variant="text" @click="handleRetry">
            {{ t('common.actions.retry') }}
          </v-btn>
        </template>
      </v-alert>

      <template v-else>
        <!-- v2 (GOU-4710): the h1 says there is no result, then one tip and the rated categories. -->
        <div
          v-if="showNoResultsHero && searchPageV2Enabled"
          class="search-page__empty-state"
          data-test="search-empty-state"
        >
          <p v-if="normalizedQuery" class="text-body-large mb-4">
            {{ t('search.states.empty.tip') }}
          </p>
          <CategoryIllustratedGrid :verticals="verticals" />
          <v-btn
            v-if="isFiltered"
            variant="outlined"
            color="action-secondary"
            class="mt-6"
            @click="clearFilters"
          >
            {{ t('category.filters.reset') }}
          </v-btn>
        </div>
        <div v-else-if="showNoResultsHero" class="search-page__no-results">
          <v-icon
            icon="mdi-magnify-close"
            size="80"
            class="search-page__no-results-icon mb-6"
          />
          <h2 class="text-headline-small font-weight-bold mb-4">
            {{ t('search.states.empty.title', { query: normalizedQuery }) }}
          </h2>
          <p class="text-body-large mb-6">
            {{ t('search.states.empty.description') }}
          </p>
          <v-btn
            v-if="isFiltered"
            variant="tonal"
            color="action-secondary"
            size="large"
            class="search-page__clear-filters"
            @click="clearFilters"
          >
            {{ t('category.filters.reset') }}
          </v-btn>
        </div>

        <v-row
          v-else
          class="search-page__layout"
          align="start"
          justify="center"
        >
          <!--
            Full-width stacked columns: the list rows need about 740 px to show
            the price, merchant and score next to the title; a 5/12 column
            clipped them on desktop.
          -->
          <v-col v-if="hasVerticalResults" cols="12">
            <section class="search-page__column">
              <!-- v2: the banner meta gives the count, each group its one-line header. -->
              <div
                v-if="!searchPageV2Enabled"
                class="search-page__column-header d-flex justify-center"
              >
                <div class="search-page__column-heading text-center">
                  <v-icon
                    icon="mdi-star-check-outline"
                    size="22"
                    class="search-page__column-heading-icon"
                    aria-hidden="true"
                  />
                  <h2 class="text-title-large font-weight-bold mb-0">
                    {{
                      t('search.columns.verticals.title', {
                        count: evaluatedProductsCount,
                      })
                    }}
                  </h2>
                </div>
              </div>

              <div
                v-if="!limitedGroups.length && !pending"
                class="search-page__empty"
              >
                <h3 class="search-page__empty-title">
                  {{
                    t('search.columns.verticals.emptyTitle', {
                      query: normalizedQuery,
                    })
                  }}
                </h3>
                <p class="search-page__empty-description">
                  {{ t('search.columns.verticals.emptyDescription') }}
                </p>
              </div>

              <template v-else-if="searchPageV2Enabled">
                <SearchResultGroup
                  v-for="group in limitedGroups"
                  :key="group.key"
                  compact
                  :title="group.title"
                  :products="group.products"
                  :count-label="group.countLabel"
                  :popular-attributes="group.popularAttributes"
                  :vertical-home-url="group.verticalHomeUrl"
                  :vertical="group.verticalId"
                  :category-link-label="t('search.groups.seeCategory')"
                  :category-link-aria="
                    t('search.groups.seeCategoryAria', { title: group.title })
                  "
                />
                <CategoryResultsNote v-if="!hasGlobalResults" />
              </template>

              <v-expansion-panels
                v-else
                v-model="openPanels"
                multiple
                class="search-page__panels"
              >
                <v-expansion-panel
                  v-for="group in limitedGroups"
                  :key="group.key"
                >
                  <v-expansion-panel-title>
                    <div class="search-page__panel-title">
                      <span>{{ group.title }}</span>
                      <span
                        v-if="group.countLabel"
                        class="search-page__panel-count"
                      >
                        {{ group.countLabel }}
                      </span>
                    </div>
                  </v-expansion-panel-title>
                  <v-expansion-panel-text>
                    <div class="search-page__panel-meta">
                      <v-btn
                        v-if="group.verticalHomeUrl"
                        :to="group.verticalHomeUrl"
                        variant="text"
                        color="action-secondary"
                        class="px-0"
                        :aria-label="
                          t('search.groups.viewCategoryAria', {
                            title: group.title,
                          })
                        "
                      >
                        {{ t('search.groups.viewCategory') }}
                        <v-icon
                          icon="mdi-arrow-right"
                          size="small"
                          aria-hidden="true"
                        />
                      </v-btn>
                    </div>
                    <ListProductGrid
                      :products="group.products"
                      :popular-attributes="group.popularAttributes"
                      :list-tracking="{
                        pageType: 'search',
                        vertical: group.verticalId,
                      }"
                    />
                  </v-expansion-panel-text>
                </v-expansion-panel>
              </v-expansion-panels>
            </section>
          </v-col>

          <v-col v-if="hasGlobalResults" cols="12">
            <section class="search-page__column">
              <div
                class="search-page__column-header search-page__column-header--with-actions d-flex"
                :class="{ 'justify-center': !searchPageV2Enabled }"
              >
                <div
                  class="search-page__column-title"
                  :class="{ 'text-center': !searchPageV2Enabled }"
                >
                  <div class="search-page__column-heading">
                    <v-icon
                      v-if="!searchPageV2Enabled"
                      icon="mdi-star-off-outline"
                      size="22"
                      class="search-page__column-heading-icon"
                      aria-hidden="true"
                    />
                    <h2 class="text-title-large font-weight-bold mb-0">
                      {{ globalColumnTitle }}
                    </h2>
                  </div>
                  <p class="search-page__column-subtitle">
                    {{ globalColumnSubtitle }}
                  </p>
                </div>
              </div>

              <CategoryResultsToolbar
                desktop-breakpoint="md"
                :compact="searchPageV2Enabled"
                :results-count="rightColumnResultsCount"
                :view-mode="viewMode"
                :sort-items="sortItems"
                :sort-field="sortField"
                :sort-order="sortOrder"
                :search-term="searchTerm"
                :show-filters-button="true"
                :filters-count="activeFilters.length"
                @toggle-filters="filtersOpen = true"
                @update:search-term="searchTerm = $event"
                @update:sort-field="sortField = $event"
                @update:sort-order="sortOrder = $event"
                @update:view-mode="viewMode = $event"
              />

              <div v-if="mdAndUp" class="search-page__filters-bar">
                <CategoryFilterList
                  :fields="filterFields"
                  :aggregations="productAggregations"
                  :baseline-aggregations="baselineAggregations"
                  :active-filters="activeFilters"
                  mode="bar"
                  @update-range="updateRangeFilter"
                  @update-terms="updateTermsFilter"
                />
              </div>

              <div
                v-if="!rightColumnProducts.length && !rightColumnPending"
                class="search-page__empty"
              >
                <h3 class="search-page__empty-title">
                  {{
                    t('search.columns.products.emptyTitle', {
                      query: normalizedQuery,
                    })
                  }}
                </h3>
                <p class="search-page__empty-description">
                  {{ t('search.columns.products.emptyDescription') }}
                </p>
                <v-btn
                  v-if="isFiltered"
                  variant="text"
                  color="action-secondary"
                  class="mt-4"
                  @click="clearFilters"
                >
                  {{ t('category.filters.reset') }}
                </v-btn>
              </div>

              <component
                :is="viewComponent"
                v-else
                v-bind="viewComponentProps"
                @update:sort-field="onTableSortFieldUpdate"
                @update:sort-order="onTableSortOrderUpdate"
              />

              <v-pagination
                v-if="pageCount > 1"
                :length="pageCount"
                :model-value="pageNumber + 1"
                class="mt-6"
                density="comfortable"
                rounded="lg"
                :total-visible="5"
                @update:model-value="onPageChange"
              />

              <!-- The compact bar drops the ranking criteria link (art. D111-6 C. conso): under the list. -->
              <CategoryResultsNote v-if="searchPageV2Enabled" />
            </section>
          </v-col>

          <v-col v-if="hasAccessoryResults" cols="12">
            <SearchResultGroup
              class="search-page__accessories"
              data-test="search-accessories"
              :compact="searchPageV2Enabled"
              :title="t('search.accessories.title')"
              :products="accessoryProducts"
              :count-label="
                translatePlural(
                  'search.accessories.count',
                  accessoryProducts.length,
                  {
                    count: accessoryProducts.length,
                  }
                )
              "
            />
          </v-col>
        </v-row>
      </template>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useDebounceFn } from '@vueuse/core'
import { useI18n } from 'vue-i18n'
import { useDisplay } from 'vuetify'
import type {
  AttributeConfigDto,
  GlobalSearchResponseDto,
  ProductDto,
  VerticalConfigDto,
  ProductSearchResponseDto,
  ProductSearchRequestDto,
  FilterRequestDto,
  AggregationResponseDto,
  CategoriesStatsDto,
  FieldMetadataDto,
  AggregationRequestDto,
  SortRequestDto,
} from '~~/shared/api-client'
import { AggTypeEnum } from '~~/shared/api-client/models/Agg'
import SearchResultGroup from '~/components/search/SearchResultGroup.vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import CategoryIllustratedGrid from '~/components/shared/navigation/CategoryIllustratedGrid.vue'
import CategoryResultsToolbar from '~/components/category/CategoryResultsToolbar.vue'
import CategoryResultsNote from '~/components/category/CategoryResultsNote.vue'
import CategoryProductTable from '~/components/category/products/CategoryProductTable.vue'
import ListProductGrid from '~/components/product/ListProductGrid.vue'
import CategoryFilterList from '~/components/category/filters/CategoryFilterList.vue'
import {
  CATEGORY_DEFAULT_VIEW_MODE,
  CATEGORY_PAGE_SIZES,
} from '~/constants/category'
import { GLOBAL_SEARCH_RATED_LIMIT } from '~/constants/search'
import { usePluralizedTranslation } from '~/composables/usePluralizedTranslation'
import { useAnalytics } from '~/composables/useAnalytics'
import type { CategoryViewMode } from '~/utils/_category-filter-state'
import {
  resolveFilterFieldTitle,
  resolveSortFieldTitle,
  SORT_FIELD_PRIORITIES,
} from '~/utils/_field-localization'
import {
  aggregationsOnlySearchResponse,
  pickSearchGridVerticalFields,
  pickSearchVerticalFields,
  slimGlobalSearchResponse,
  slimProductSearchResponse,
} from '~/utils/_search-result-payload'

const MIN_QUERY_LENGTH = 2
const VERTICAL_RESULTS_LIMIT = 4
// Requête désignant une catégorie (verticalCta ou un seul groupe) : on montre
// plus de produits avant la longue traîne.
const SINGLE_VERTICAL_RESULTS_LIMIT = 8
const isDev = process.env.NODE_ENV === 'development'

const { t, locale } = useI18n()
const { mdAndUp } = useDisplay()
const { translatePlural } = usePluralizedTranslation()
const { trackSearch } = useAnalytics()
const router = useRouter()
const route = useRoute()
const localePath = useLocalePath()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])
const { $fetch: csrfFetch } = useNuxtApp()

const routeQuery = computed(() => {
  const q = route.query.q
  return (Array.isArray(q) ? q[0] : q) ?? ''
})
const searchInput = ref(routeQuery.value)
const searchTerm = ref(routeQuery.value)
const viewMode = ref<CategoryViewMode>(CATEGORY_DEFAULT_VIEW_MODE)
const pageNumber = ref(0)
const sortField = ref<string | null>(null)
const sortOrder = ref<'asc' | 'desc'>('desc')

const { data: stats } = await useAsyncData<CategoriesStatsDto | null>(
  'search-stats',
  () => $fetch<CategoriesStatsDto>('/api/stats/categories').catch(() => null),
  { server: true, lazy: true }
)

const countEvaluated = computed(
  () => stats.value?.impactScoreProductsCount ?? 0
)

const countOthers = computed(
  () => stats.value?.productsWithoutVerticalCount ?? 0
)

// Search results of the DA phase 4, lot 5a (GOU-4709): reduced banner, one-line group headers, compact list bar,
// full width. Off, the page is the DA v1 one.
const searchPageV2Enabled =
  useRuntimeConfig().public.searchPageV2Enabled === true

// DA v1 banner (docs/design/bandeau-en-tete.md): the h1 names the query, the counts are on the meta
// line without count-up. v2 (GOU-4710): the h1 says when nothing is found, a short title without a query.
const heroTitle = computed(() => {
  const query = routeQuery.value.trim()
  if (!searchPageV2Enabled) {
    return query
      ? t('search.hero.resultsTitle', { query })
      : t('search.hero.title')
  }
  if (!query) {
    return t('search.hero.noQueryTitle')
  }
  return t(
    showNoResultsHero.value
      ? 'search.hero.noResultsHeading'
      : 'search.hero.resultsHeading',
    { query }
  )
})
const formatCount = (count: number) =>
  new Intl.NumberFormat(locale.value).format(count)
// v2: rated, then not rated, in one line; the rated part goes when nothing is rated, the line when nothing is
// counted. front-api returns GLOBAL_SEARCH_RATED_LIMIT rated products at most: at that count the search says
// "plus de 20" (GOU-4710); the catalogue counts are totals.
const countsMeta = (rated: number, notRated: number, ratedCapped: boolean) => {
  const parts: string[] = []
  if (ratedCapped && rated >= GLOBAL_SEARCH_RATED_LIMIT) {
    parts.push(
      translatePlural('search.hero.ratedCountOver', GLOBAL_SEARCH_RATED_LIMIT, {
        count: formatCount(GLOBAL_SEARCH_RATED_LIMIT),
      })
    )
  } else if (rated) {
    parts.push(
      translatePlural('search.hero.ratedCount', rated, {
        count: formatCount(rated),
      })
    )
  }
  if (notRated) {
    parts.push(
      translatePlural(
        parts.length
          ? 'search.hero.notRatedCount'
          : 'search.hero.notRatedOnlyCount',
        notRated,
        { count: formatCount(notRated) }
      )
    )
  }
  return parts.length ? parts.join(' · ') : undefined
}
const heroMeta = computed(() => {
  if (searchPageV2Enabled) {
    return routeQuery.value.trim()
      ? countsMeta(
          evaluatedProductsCount.value,
          rightColumnResultsCount.value,
          true
        )
      : countsMeta(countEvaluated.value, countOthers.value, false)
  }
  if (!countEvaluated.value) {
    return undefined
  }
  return t('search.hero.subtitle', {
    reviewed: formatCount(countEvaluated.value),
    others: formatCount(countOthers.value),
  })
})
const heroBreadcrumbs = [
  { label: t('navigation.home'), href: '/' },
  { label: t('search.hero.breadcrumb') },
]
const filtersOpen = ref(false)
// Client-only fetches (aggregations, filtered search) report pending while the
// page hydrates; showing the loader only once mounted keeps the hydrated DOM
// identical to the server render.
const isMounted = ref(false)
onMounted(() => {
  isMounted.value = true
})
const filterRequest = ref<FilterRequestDto>({ filters: [], filterGroups: [] })
const openPanels = ref<number[]>([])

watch(
  routeQuery,
  value => {
    searchInput.value = value
    searchTerm.value = value
  },
  { immediate: true }
)

const normalizedQuery = computed(() => routeQuery.value.trim())
const hasMinimumLength = computed(
  () => normalizedQuery.value.length >= MIN_QUERY_LENGTH
)

const activeFilters = computed(() => filterRequest.value.filters || [])

const isFiltered = computed(() => activeFilters.value.length > 0)
const pageSize = computed(() => CATEGORY_PAGE_SIZES[viewMode.value])

const filterFields = computed<FieldMetadataDto[]>(() => [
  {
    mapping: 'price.minPrice.price',
    title: resolveFilterFieldTitle(undefined, t, 'price.minPrice.price'),
    valueType: 'numeric',
    aggregationConfiguration: {
      buckets: 10,
    },
  },
  {
    mapping: 'offersCount',
    title: resolveFilterFieldTitle(undefined, t, 'offersCount'),
    valueType: 'numeric',
    aggregationConfiguration: {
      buckets: 10,
    },
  },
  {
    mapping: 'gtinInfos.country',
    title: resolveFilterFieldTitle(undefined, t, 'gtinInfos.country'),
    valueType: 'text',
  },
  {
    mapping: 'price.conditions',
    title: resolveFilterFieldTitle(undefined, t, 'price.conditions'),
    valueType: 'text',
  },
])

const filterFieldMap = computed<Record<string, FieldMetadataDto>>(() => {
  return filterFields.value.reduce<Record<string, FieldMetadataDto>>(
    (accumulator, field) => {
      if (field.mapping) {
        accumulator[field.mapping] = field
      }

      return accumulator
    },
    {}
  )
})

const sortItems = computed(() => {
  const sortFields = ['price.minPrice.price', 'offersCount']

  const options = sortFields
    .map(mapping => {
      const field = filterFieldMap.value[mapping]
      return {
        value: mapping,
        title: resolveSortFieldTitle(field ?? { mapping, title: '' }, t),
      }
    })
    .sort((a, b) => {
      const priorityA = SORT_FIELD_PRIORITIES[a.value] ?? 0
      const priorityB = SORT_FIELD_PRIORITIES[b.value] ?? 0

      if (priorityA !== priorityB) {
        return priorityB - priorityA
      }

      return a.title.localeCompare(b.title)
    })

  return options
})

const defaultSortField = computed(() => sortItems.value[0]?.value ?? null)

watch(defaultSortField, value => {
  if (!sortField.value && value) {
    sortField.value = value
  }
})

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

const showLatestProducts = computed(
  () => !normalizedQuery.value.length && !isFiltered.value
)

const shouldShowResults = computed(
  () => hasMinimumLength.value || showLatestProducts.value || isFiltered.value
)

const showInitialState = computed(
  () => !shouldShowResults.value && !searchInput.value
)

const showMinimumNotice = computed(
  () =>
    searchInput.value.length > 0 && searchInput.value.length < MIN_QUERY_LENGTH
)

const updateSearchQuery = useDebounceFn((value: string) => {
  const trimmed = value.trim()

  if (trimmed.length > 0 && trimmed.length < MIN_QUERY_LENGTH) {
    return
  }

  if (trimmed === routeQuery.value) {
    return
  }

  router.replace({
    path: route.path,
    query: trimmed ? { q: trimmed } : {},
  })
}, 400)

watch(searchTerm, value => {
  if (searchInput.value !== value) {
    searchInput.value = value
  }

  updateSearchQuery(value)
})

watch(searchInput, value => {
  if (searchTerm.value !== value) {
    searchTerm.value = value
  }
})

watch(viewMode, () => {
  pageNumber.value = 0
})

watch(
  () => filterRequest.value,
  () => {
    pageNumber.value = 0
  },
  { deep: true }
)

watch([sortField, sortOrder], () => {
  pageNumber.value = 0
})

const aggregationDefinition = computed<AggregationRequestDto>(() => {
  const aggs = filterFields.value
    .filter(field => field.mapping)
    .map(field => ({
      name: field.mapping!,
      field: field.mapping!,
      type:
        field.valueType === 'numeric' ? AggTypeEnum.Range : AggTypeEnum.Terms,
      ...(field.aggregationConfiguration?.buckets != null && {
        buckets: field.aggregationConfiguration.buckets,
      }),
      ...(field.aggregationConfiguration?.interval != null && {
        step: field.aggregationConfiguration.interval,
      }),
    }))

  return aggs.length > 0 ? { aggs } : {}
})

const { data, pending, error, refresh } =
  await useAsyncData<GlobalSearchResponseDto | null>(
    'search-global',
    async () => {
      if (!hasMinimumLength.value) return null
      return await csrfFetch<GlobalSearchResponseDto>('/api/products/search', {
        method: 'POST',
        headers: requestHeaders,
        body: {
          query: normalizedQuery.value,
          filters: filterRequest.value,
          sort: sortRequest.value,
        },
      })
    },
    {
      watch: [
        () => normalizedQuery.value,
        () => pageNumber.value,
        () => sortRequest.value,
        () => filterRequest.value,
      ],
      immediate: true,
      lazy: true,
      // Server-rendered so the HTML of /rechercher?q=... already lists the
      // results: crawlers and Google's CSS review read that HTML, and a
      // client-only fetch rendered "Aucun resultat" there for every query.
      transform: slimGlobalSearchResponse,
    }
  )

const requestBody = computed<ProductSearchRequestDto>(() => ({
  filters: filterRequest.value,
  aggs: aggregationDefinition.value,
  sort: sortRequest.value,
}))

const latestProductsSort = computed<SortRequestDto>(() => ({
  sorts: [{ field: 'offersCount', order: 'desc' }],
}))

const effectiveSortRequest = computed<SortRequestDto | undefined>(() => {
  if (showLatestProducts.value && !sortField.value) {
    return latestProductsSort.value
  }

  return sortRequest.value
})

// With a query, the products shown come from the global search: the baseline
// only feeds the filter counts. Ask for one product with its `base` component
// (front-api turns a page size of 0 into 20) and drop it from the payload.
const baselinePayload = computed(() => ({
  query: hasMinimumLength.value ? normalizedQuery.value : undefined,
  aggs: aggregationDefinition.value,
  sort: effectiveSortRequest.value,
  ...(showLatestProducts.value
    ? { pageNumber: pageNumber.value, pageSize: pageSize.value }
    : { pageNumber: 0, pageSize: 1, include: ['base'] }),
}))

const {
  data: baselineSearchData,
  pending: baselinePending,
  error: baselineError,
  refresh: refreshBaseline,
} = await useAsyncData<ProductSearchResponseDto | null>(
  'search-baseline',
  async () => {
    if (!shouldShowResults.value) {
      return null
    }

    return await csrfFetch<ProductSearchResponseDto>('/api/products/search', {
      method: 'POST',
      headers: requestHeaders,
      body: baselinePayload.value,
    })
  },
  {
    watch: [
      () => normalizedQuery.value,
      () => showLatestProducts.value,
      () => pageNumber.value,
      () => pageSize.value,
      () => sortRequest.value,
    ],
    immediate: true,
    lazy: true,
    transform: response =>
      showLatestProducts.value
        ? slimProductSearchResponse(response)
        : aggregationsOnlySearchResponse(response),
  }
)

const {
  data: baselineAggregationData,
  pending: aggsPending,
  error: aggsError,
  refresh: refreshAggregations,
} = await useAsyncData<ProductSearchResponseDto | null>(
  'search-baseline-aggregations',
  async () => {
    if (!showLatestProducts.value) {
      return null
    }

    return await csrfFetch<ProductSearchResponseDto>('/api/products/search', {
      method: 'POST',
      headers: requestHeaders,
      body: {
        query: hasMinimumLength.value ? normalizedQuery.value : undefined,
        aggs: aggregationDefinition.value,
      },
    })
  },
  {
    watch: [() => normalizedQuery.value, () => showLatestProducts.value],
    immediate: true,
    lazy: true,
    server: false,
  }
)

const {
  data: productSearchData,
  pending: productsPending,
  error: productsError,
  refresh: refreshProducts,
} = await useAsyncData<ProductSearchResponseDto | null>(
  'product-search-filtered',
  async () => {
    // Only fetch if has query AND (filters are open/active OR we want to prefetch? No, lazy load)
    // To support "taillés sur les resultats", we need to fetch aggregations EVEN IF no filter is applied
    // IF the user opens the filter drawer.
    // OR if filters are active.
    if (!hasMinimumLength.value && !showLatestProducts.value) return null

    if (!isFiltered.value) return null

    return await csrfFetch<ProductSearchResponseDto>('/api/products/search', {
      method: 'POST',
      headers: requestHeaders,
      body: {
        query: hasMinimumLength.value ? normalizedQuery.value : undefined,
        pageNumber: pageNumber.value,
        pageSize: pageSize.value,
        ...requestBody.value,
      },
    })
  },
  {
    watch: [
      () => normalizedQuery.value,
      () => filterRequest.value,
      () => pageNumber.value,
      () => pageSize.value,
      () => sortRequest.value,
    ],
    immediate: false, // Wait for interaction
    lazy: true,
    server: false,
  }
)

const productResults = computed(
  () => productSearchData.value?.products?.data ?? []
)
const baselineResults = computed(
  () => baselineSearchData.value?.products?.data ?? []
)
const baselineAggregations = computed<Record<string, AggregationResponseDto>>(
  () => {
    const aggregationSource =
      showLatestProducts.value && baselineAggregationData.value
        ? baselineAggregationData.value
        : baselineSearchData.value
    const aggs = aggregationSource?.aggregations ?? []
    return aggs.reduce(
      (acc, curr) => {
        if (curr.field) acc[curr.field] = curr
        return acc
      },
      {} as Record<string, AggregationResponseDto>
    )
  }
)
const productAggregations = computed<Record<string, AggregationResponseDto>>(
  () => {
    const activeSource = isFiltered.value
      ? productSearchData.value
      : baselineSearchData.value
    const aggs = activeSource?.aggregations ?? []
    return aggs.reduce(
      (acc, curr) => {
        if (curr.field) acc[curr.field] = curr
        return acc
      },
      {} as Record<string, AggregationResponseDto>
    )
  }
)

// Log errors to console for debugging - ensures developers see API failures
watch(
  [error, productsError, baselineError, aggsError],
  ([err, prodErr, baseErr, aggsErr]) => {
    const errorLabels = ['global', 'products', 'baseline', 'aggregations']
    const allErrors = [err, prodErr, baseErr, aggsErr]
    allErrors.forEach((e, i) => {
      if (e) console.error(`[Search Page Error - ${errorLabels[i]}]`, e)
    })
  },
  { immediate: true }
)

const updateRangeFilter = (
  field: string,
  payload: { min?: number; max?: number }
) => {
  const current = activeFilters.value.filter(f => f.field !== field)
  if (payload.min == null && payload.max == null) {
    filterRequest.value = { ...filterRequest.value, filters: current }
    return
  }
  filterRequest.value = {
    ...filterRequest.value,
    filters: [
      ...current,
      { field, operator: 'range', min: payload.min, max: payload.max },
    ],
  }
}

const updateTermsFilter = (field: string, terms: string[]) => {
  const current = activeFilters.value.filter(f => f.field !== field)
  if (!terms.length) {
    filterRequest.value = { ...filterRequest.value, filters: current }
    return
  }
  filterRequest.value = {
    ...filterRequest.value,
    filters: [...current, { field, operator: 'term', terms }],
  }
}

const handleRetry = () => {
  if (showLatestProducts.value) {
    refreshBaseline()
    refreshAggregations()
    return
  }

  if (isFiltered.value) {
    refreshProducts()
    return
  }

  refresh()
}

const clearFilters = () => {
  filterRequest.value = { filters: [], filterGroups: [] }
  pageNumber.value = 0
  if (!mdAndUp.value) {
    filtersOpen.value = false
  }
}

const { data: verticalsData } = await useAsyncData<VerticalConfigDto[]>(
  // Its own key in v2: the fields differ (GOU-4710).
  searchPageV2Enabled ? 'search-verticals-v2' : 'search-verticals',
  () =>
    $fetch<VerticalConfigDto[]>('/api/categories', {
      headers: requestHeaders,
      params: { onlyEnabled: true },
    }),
  // Fields read by the result groups and the category suggestions: the full
  // configs (sub-categories, nudge tool) weigh about 100 kB in the payload. v2
  // adds those of the illustrated grid of the empty state (GOU-4710).
  {
    transform: verticals =>
      (verticals ?? []).map(
        searchPageV2Enabled
          ? pickSearchGridVerticalFields
          : pickSearchVerticalFields
      ),
  }
)

const verticals = computed(() => verticalsData.value ?? [])
const verticalById = computed(() => {
  const entries = new Map<string, VerticalConfigDto>()

  verticals.value.forEach(vertical => {
    if (vertical.id) {
      entries.set(vertical.id, vertical)
    }
  })

  return entries
})

interface SearchGroup {
  key: string
  title: string
  countLabel: string | null
  products: ProductDto[]
  popularAttributes: AttributeConfigDto[]
  verticalHomeUrl: string | null
  verticalId: string | null
}

const normalizeVerticalHomeUrl = (
  raw: string | null | undefined
): string | null => {
  if (!raw) {
    return null
  }

  const trimmed = raw.trim()

  if (!trimmed) {
    return null
  }

  return trimmed.startsWith('/') ? trimmed : `/${trimmed}`
}

const buildGroupCountLabel = (count: number) =>
  translatePlural('search.groups.count', count, { count })

const extractProducts = (
  results: { product?: ProductDto | null }[] | undefined
): ProductDto[] =>
  (results ?? [])
    .map(entry => entry.product)
    .filter((product): product is ProductDto => Boolean(product))

const primaryGroups = computed(() => {
  const groups = data.value?.verticalGroups ?? []

  return groups
    .map((group, index): SearchGroup | null => {
      const products = extractProducts(group.results)
      const verticalId = group.verticalId ?? null
      const vertical = verticalId
        ? (verticalById.value.get(verticalId) ?? null)
        : null

      if (!products.length) {
        return null
      }

      const title =
        vertical?.verticalHomeTitle ??
        (verticalId
          ? formatFallbackVerticalTitle(verticalId)
          : t('search.columns.verticals.unknownTitle'))

      const countLabel = buildGroupCountLabel(products.length)
      const verticalHomeUrl = normalizeVerticalHomeUrl(
        vertical?.verticalHomeUrl
      )

      return {
        key: `primary-${verticalId ?? index}`,
        title,
        countLabel,
        products,
        popularAttributes: vertical?.popularAttributes ?? [],
        verticalHomeUrl,
        verticalId,
      }
    })
    .filter((group): group is SearchGroup => group !== null)
})

const limitedGroups = computed(() => {
  const isCategoryQuery =
    Boolean(data.value?.verticalCta) || primaryGroups.value.length === 1
  const limit = isCategoryQuery
    ? SINGLE_VERTICAL_RESULTS_LIMIT
    : VERTICAL_RESULTS_LIMIT

  return primaryGroups.value
    .map((group): SearchGroup | null => {
      const limitedProducts = group.products.slice(0, limit)
      if (!limitedProducts.length) {
        return null
      }

      return {
        ...group,
        products: limitedProducts,
        countLabel: buildGroupCountLabel(limitedProducts.length),
      }
    })
    .filter((group): group is SearchGroup => group !== null)
})

// Every category group starts open: a closed v-expansion-panel renders no
// content, so brand queries spanning several categories ("samsung", "bosch")
// showed collapsed headers and left the evaluated products out of the HTML.
watch(
  limitedGroups,
  groups => {
    openPanels.value = groups.map((_, index) => index)
  },
  { immediate: true }
)

const missingVerticalProducts = computed(() =>
  extractProducts(data.value?.missingVerticalResults ?? [])
)

const pagedMissingVerticalProducts = computed(() => {
  const start = pageNumber.value * pageSize.value
  return missingVerticalProducts.value.slice(start, start + pageSize.value)
})

const rightColumnProducts = computed(() => {
  if (isFiltered.value) {
    return productResults.value
  }

  if (showLatestProducts.value) {
    return baselineResults.value
  }

  return pagedMissingVerticalProducts.value
})

const rightColumnPending = computed(() => {
  if (isFiltered.value) {
    return productsPending.value
  }

  if (showLatestProducts.value) {
    return baselinePending.value
  }

  return pending.value
})

// List cards in the result groups and the global results (GOU-4358); the table stays.
const viewComponent = computed(() =>
  viewMode.value === 'table' ? CategoryProductTable : ListProductGrid
)

const viewComponentProps = computed(() => {
  if (viewMode.value === 'table') {
    return {
      products: rightColumnProducts.value,
      popularAttributes: [] as AttributeConfigDto[],
      sortField: sortField.value,
      fieldMetadata: filterFieldMap.value,
      itemsPerPage: pageSize.value,
      sortOrder: sortOrder.value,
      attributeKeys: [],
      attributeConfigs: {},
    }
  }

  // Only the props ListProductGrid declares: the others would fall through as HTML attributes on its root.
  return {
    products: rightColumnProducts.value,
    popularAttributes: [] as AttributeConfigDto[],
    listTracking: {
      pageType: 'search' as const,
      offset: pageNumber.value * pageSize.value,
    },
  }
})

const onTableSortFieldUpdate = (field: string | null) => {
  if (sortField.value !== field) {
    sortField.value = field
  }
}

const onTableSortOrderUpdate = (order: 'asc' | 'desc') => {
  if (sortOrder.value !== order) {
    sortOrder.value = order
  }
}

const evaluatedProductsCount = computed(() => {
  const groups = data.value?.verticalGroups ?? []
  return groups.reduce(
    (sum: number, group) => sum + (group.results?.length ?? 0),
    0
  )
})

const rightColumnResultsCount = computed(() => {
  if (isFiltered.value) {
    return (
      productSearchData.value?.products?.page?.totalElements ??
      productResults.value.length
    )
  }

  if (showLatestProducts.value) {
    return (
      baselineSearchData.value?.products?.page?.totalElements ??
      baselineResults.value.length
    )
  }

  return (
    data.value?.missingVerticalPage?.totalElements ??
    missingVerticalProducts.value.length
  )
})

// v2 without a query (GOU-4710): the list is the most offered products of the catalogue, rated or not.
const globalColumnTitle = computed(() =>
  searchPageV2Enabled && showLatestProducts.value
    ? t('search.columns.products.mostOfferedTitle')
    : t('search.columns.products.title', {
        count: rightColumnResultsCount.value,
      })
)
const globalColumnSubtitle = computed(() =>
  t(
    searchPageV2Enabled && showLatestProducts.value
      ? 'search.columns.products.mostOfferedSubtitle'
      : 'search.columns.products.subtitle'
  )
)

const pageCount = computed(() => {
  if (isFiltered.value) {
    return productSearchData.value?.products?.page?.totalPages ?? 1
  }

  if (showLatestProducts.value) {
    return baselineSearchData.value?.products?.page?.totalPages ?? 1
  }

  return (
    data.value?.missingVerticalPage?.totalPages ??
    Math.max(
      1,
      Math.ceil(missingVerticalProducts.value.length / pageSize.value)
    )
  )
})

const accessoryProducts = computed(() =>
  extractProducts(data.value?.accessoryResults ?? [])
)
const hasAccessoryResults = computed(() => accessoryProducts.value.length > 0)

const hasVerticalResults = computed(() => limitedGroups.value.length > 0)
const hasGlobalResults = computed(() => rightColumnProducts.value.length > 0)
// A failed search shows the error alert: the page then does not say that nothing was found, and the v2 h1 keeps the
// title with the query (GOU-4820).
const hasLoadError = computed(() =>
  Boolean(
    error.value || productsError.value || baselineError.value || aggsError.value
  )
)
const showNoResultsHero = computed(
  () =>
    !hasVerticalResults.value &&
    !hasGlobalResults.value &&
    !hasAccessoryResults.value &&
    !pending.value &&
    !rightColumnPending.value &&
    !hasLoadError.value
)

/**
 * Handle pagination change for right column results.
 * UI uses 1-based page numbers, internal state uses 0-based.
 */
const onPageChange = (newPage: number) => {
  pageNumber.value = newPage - 1
  // Scroll to top of results section
  if (import.meta.client) {
    window.scrollTo({ top: 200, behavior: 'smooth' })
  }
}

/**
 * Reset page number when query changes to start fresh.
 */
watch(
  () => normalizedQuery.value,
  () => {
    pageNumber.value = 0
  }
)

const handleSearchSubmit = () => {
  const value = searchInput.value.trim()

  if (value.length > 0 && value.length < MIN_QUERY_LENGTH) {
    return
  }

  trackSearch({ query: value, source: 'form' })

  // Clear filters on new search?
  clearFilters()
  pageNumber.value = 0

  router.push({
    path: route.path,
    query: value ? { q: value } : {},
  })
}

const handleClear = () => {
  searchInput.value = ''
  pageNumber.value = 0
  router.replace({
    path: route.path,
    query: {},
  })
}

const resolveCategorySuggestionUrl = (
  suggestion: CategorySuggestionItem
): string | null => {
  const normalizedFromSuggestion = normalizeVerticalHomeUrl(suggestion.url)

  if (normalizedFromSuggestion) {
    return normalizedFromSuggestion
  }

  const verticalId = suggestion.verticalId?.trim()

  if (!verticalId) {
    return null
  }

  return normalizeVerticalHomeUrl(
    verticalById.value.get(verticalId)?.verticalHomeUrl
  )
}

const handleCategorySuggestion = (suggestion: CategorySuggestionItem) => {
  const verticalUrl = resolveCategorySuggestionUrl(suggestion)

  if (!verticalUrl) {
    trackSearch({ query: suggestion.title, source: 'suggestion' })
    handleSearchSubmit()
    return
  }

  trackSearch({ query: suggestion.title, source: 'suggestion' })

  router.push(verticalUrl)
}

const handleProductSuggestion = (suggestion: ProductSuggestionItem) => {
  const gtin = suggestion.gtin?.trim()

  if (!gtin) {
    return
  }

  trackSearch({ query: suggestion.title ?? gtin, source: 'suggestion' })

  router.push(localePath(`/${gtin}`))
}

const canonicalUrl = computed(() =>
  new URL(localePath({ name: 'search' }), requestURL.origin).toString()
)
const siteName = computed(() => String(t('siteIdentity.siteName')))
const ogLocale = computed(() => locale.value.replace('-', '_'))
const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)
const ogImageAlt = computed(() => String(t('search.seo.imageAlt')))

useSeoMeta({
  title: () => String(t('search.seo.title')),
  description: () => String(t('search.seo.description')),
  ogTitle: () => String(t('search.seo.title')),
  ogDescription: () => String(t('search.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
  ogSiteName: () => siteName.value,
  ogLocale: () => ogLocale.value,
  ogImageAlt: () => ogImageAlt.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
}))

function formatFallbackVerticalTitle(verticalId: string): string {
  return verticalId
    .split(/[-_]/u)
    .filter(Boolean)
    .map(segment => segment.charAt(0).toUpperCase() + segment.slice(1))
    .join(' ')
}
</script>

<style scoped lang="sass">
.search-page
  display: flex
  flex-direction: column
  gap: 0

  &__loader
    margin-top: -1px

  &__results
    max-width: var(--layout-content-max-width)
    margin: 0 auto

  &__filters-drawer
     border-left: 1px solid rgba(var(--v-theme-border-primary), 0.12)
     background-color: rgb(var(--v-theme-surface-page))

     :deep(.v-navigation-drawer__content)
        background-color: rgb(var(--v-theme-surface-page))

  &__alert-content
    display: flex
    flex-direction: column
    gap: 0.5rem

  &__alert-title
    margin: 0
    font-weight: 600
    font-size: 1.1rem

  &__alert-description
    margin: 0

  &__no-results
    display: flex
    flex-direction: column
    align-items: center
    justify-content: center
    text-align: center
    padding: 4rem 2rem
    min-height: 400px

  &__no-results-icon
    color: rgb(var(--v-theme-text-secondary))
    opacity: 0.5

  // v2 (GOU-4710): tip and grid in the page column. The height keeps the footer out of the first screen: its text
  // was the LCP element of the empty state at 1440 px, larger than the h1 of the banner.
  &__empty-state
    min-height: 60vh
    padding-top: var(--space-16)

  &__empty
    text-align: center
    padding: 3rem 1rem
    background: rgba(var(--v-theme-surface-sunken), 0.6)
    border-radius: 1.5rem

  &__empty-title
    margin: 0
    font-size: clamp(1.5rem, 1.2rem + 0.8vw, 2rem)
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__empty-description
    margin: 1rem auto 0
    max-width: 28rem
    color: rgb(var(--v-theme-text-secondary))

  &__layout
    row-gap: 2.5rem

  &__column
    display: flex
    flex-direction: column
    gap: 1.5rem

  &__column-header
    display: flex
    flex-direction: column
    gap: 0.75rem

    &--with-actions
      gap: 1rem

      @media (min-width: 960px)
        flex-direction: row
        align-items: flex-start
        justify-content: space-between

  &__column-title
    display: flex
    flex-direction: column
    gap: 0.35rem

  &__column-heading
    display: inline-flex
    align-items: center
    justify-content: center
    gap: 0.5rem
    text-align: center
    width: 100%

  &__column-heading-icon
    color: rgba(var(--v-theme-action-secondary), 0.85)

  &__column-subtitle
    margin: 0
    color: rgb(var(--v-theme-text-secondary))
    font-size: 0.95rem

  &__panels
    border-radius: 1rem
    overflow: hidden
    border: 1px solid rgba(var(--v-theme-border-subtle), 0.4)

    :deep(.v-expansion-panel)
      background: rgb(var(--v-theme-surface-page))

  &__panel-title
    display: flex
    align-items: center
    justify-content: space-between
    width: 100%
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__panel-count
    font-size: 0.9rem
    color: rgb(var(--v-theme-text-secondary))

  &__panel-meta
    display: flex
    justify-content: flex-end
    margin-bottom: 0.5rem

.search-hero
  &__form
    display: flex
    flex-direction: column
    gap: 0.75rem
    margin-top: 1rem
    width: 100%
    max-width: 56rem
    margin-inline: auto

    @media (min-width: 640px)
      flex-direction: row
      align-items: center
      gap: 1rem

  &__field
    flex: 1 1 auto

  &__submit-icon
    border-radius: 50% !important

  // DA v1: the helper sits on the white banner (surface.card), no longer on the hero image. The warning keeps this
  // colour too: the two themes are the only ones since GOU-4552, so the old hero colours were dead (GOU-4710).
  &__helper
    margin: 0
    margin-top: 0.75rem
    font-size: 0.95rem
    color: rgb(var(--v-theme-text-secondary))

// DA phase 4, lot 5a (GOU-4709). Full width (choice B of GOU-4593): the page sets the column width read by its
// banner and its results (`--layout-content-max-width`, 1 200 px otherwise) to the window; their content keeps the
// banner padding as edge.
.search-page--v2
  --layout-content-max-width: 100vw

  .search-page__results
    padding-inline: var(--space-16)

  .search-page__layout > .v-col
    padding-top: 0

  .search-page__column-heading
    justify-content: flex-start
    text-align: start

@media (min-width: 960px)
  .search-page--v2 .search-page__results
    padding-inline: var(--space-24)

// DA v1: action.secondary on its 12 % tonal underlay is 4.21:1 on surface.page (docs/design/couleurs.md § 1), so the
// light v1 theme writes the label in text.primary.
.v-theme--nudger-v1 .search-page__clear-filters
  color: rgb(var(--v-theme-text-primary)) !important
</style>
