<template>
  <component
    :is="tag"
    v-if="isRendered"
    class="guide-product-grid"
    @click="onWidgetClick"
  >
    <h3 v-if="title" class="guide-product-grid__title" data-test="widget-title">
      {{ title }}
    </h3>
    <v-row v-if="pending" class="guide-product-grid__skeletons">
      <v-col
        v-for="index in topCount"
        :key="index"
        cols="12"
        sm="6"
        :md="topCount >= 4 ? 3 : 4"
      >
        <v-skeleton-loader type="image, article" class="rounded-xl" />
      </v-col>
    </v-row>

    <template v-else-if="products.length">
      <slot name="header" :products="products" :total="total" />
      <ListProductGrid
        :products="products"
        :title-tag="title ? 'h4' : 'h3'"
        :priority-count="0"
        :list-tracking="listTracking"
      />
      <slot name="footer" :products="products" :total="total" />
      <div v-if="seeAllUrl" class="guide-product-grid__see-all">
        <NuxtLink
          :to="seeAllUrl"
          class="guide-product-grid__see-all-link"
          data-widget-target="see-all"
        >
          {{ props.seeAllLabel || t('buyingGuide.widget.seeAll') }}
        </NuxtLink>
      </div>
    </template>

    <p v-else-if="!hideWhenEmpty" class="guide-product-grid__empty">
      {{ t('buyingGuide.widget.empty') }}
    </p>
  </component>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  Filter,
  ProductCardDto,
  ProductCardSearchResponseDto,
  SortRequestDto,
} from '~~/shared/api-client'
import type { ProductCardsPayload } from '~~/shared/types/product-cards'
import ListProductGrid from '~/components/product/ListProductGrid.vue'
import { useGuideContext } from '~/composables/useGuideContext'
import { useAnalytics } from '~/composables/useAnalytics'
import { provideOfferPlacement } from '~/composables/useOfferPlacement'
import type { ListProductClickPageType } from '~/composables/useListProductClick'
import { useCategories } from '~/composables/categories/useCategories'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import { buildCategoryHash } from '~/utils/_category-filter-state'
import { buildFilterRequestFromCriteria } from '~/utils/_subset-to-filters'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'

const props = withDefaults(
  defineProps<{
    vertical?: string
    /**
     * Sub-category id (ex. `tv_55_inches`) or vertical subset id (ex. `capacity_small`):
     * same products as its category page, or the category page with the subset activated.
     */
    subcategory?: string
    top?: string | number
    sort?: string
    /** Extra filters combined (AND) with the vertical. */
    filters?: Filter[]
    /** Only keep products with at least one active offer. */
    requireOffers?: boolean
    /** Render nothing (no empty message) when there is no product. */
    hideWhenEmpty?: boolean
    /** Without `subcategory`, link "Voir tout" to the vertical category page. */
    seeAllCategory?: boolean
    /** Descriptive anchor text of the "see all" link (defaults to the generic label). */
    seeAllLabel?: string
    /** Short heading above the grid (none by default: buying guides provide their own). */
    title?: string
    /**
     * One card per brand and model: storage or colour variants (several GTINs of the same
     * model) are grouped and only the best ranked one is kept. MDC passes `"true"`.
     */
    distinctModels?: boolean | string
    /**
     * GTINs never shown in this grid, e.g. a variant the catalogue lists under another
     * model reference. MDC passes a comma-separated string.
     */
    excludeGtins?: string | Array<string | number>
    /**
     * Page type of the `list-product-click` event, sent alongside
     * `product-widget-click` (its series exist): blog articles pass `article`.
     */
    listPageType?: Extract<ListProductClickPageType, 'guide' | 'article'>
    /**
     * `placement` of `product-widget-click` and `list-product-click`, and of the merchant clicks of
     * its offer lines (GOU-4642), for a grid that is not a widget of the body: `top-rated-inset`
     * (GOU-4641). Its clicks are then counted apart.
     */
    trackingPlacement?: string
    /**
     * Only products showing an Impact Score note (the card rule, `resolveImpactScoreNote`).
     * Stopgap (GOU-4641): the Impact Score sort still ranks products not rated in V2 among the
     * first ones; drop it once front-api sorts them after the rated ones.
     */
    ratedOnly?: boolean
    /** Root element: `aside` for the inset (GOU-4642), named by its parent (`aria-labelledby`). */
    tag?: 'div' | 'aside'
  }>(),
  {
    vertical: undefined,
    subcategory: undefined,
    top: 3,
    sort: 'ecoscore',
    filters: undefined,
    requireOffers: false,
    hideWhenEmpty: false,
    seeAllCategory: false,
    seeAllLabel: undefined,
    title: undefined,
    distinctModels: false,
    excludeGtins: undefined,
    listPageType: 'guide',
    trackingPlacement: undefined,
    ratedOnly: false,
    tag: 'div',
  }
)

const { $fetch: csrfFetch } = useNuxtApp()

const { t } = useI18n()
const guideContext = useGuideContext()
const route = useRoute()
const { trackEvent } = useAnalytics()
if (props.trackingPlacement) {
  provideOfferPlacement(props.trackingPlacement)
}
const { fetchCategoryById } = useCategories()

const normalizedVertical = computed(() =>
  `${props.vertical ?? guideContext?.verticalId ?? ''}`.trim()
)
const normalizedSubcategory = computed(() =>
  `${props.subcategory ?? ''}`.trim()
)
const listTracking = computed(() => ({
  pageType: props.listPageType,
  vertical: normalizedVertical.value,
  ...(props.trackingPlacement ? { placement: props.trackingPlacement } : {}),
}))
const topCount = computed(() => {
  const parsed = Number.parseInt(`${props.top}`, 10)
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 3
})

const distinctModels = computed(
  () => props.distinctModels === true || props.distinctModels === 'true'
)
// Variants are grouped, or products without a note dropped, after the search: read a few
// pages' worth of products so that `top` of them remain.
const DISTINCT_MODELS_FETCH_FACTOR = 5
const DISTINCT_MODELS_FETCH_MAX = 50
const excludedGtins = computed<string[]>(() => {
  const raw = props.excludeGtins
  const values = Array.isArray(raw) ? raw : (raw ?? '').split(',')
  return values.map(value => String(value).trim()).filter(Boolean)
})
// Excluded products are dropped after the search: read that many more.
const pageSize = computed(
  () =>
    (distinctModels.value || props.ratedOnly
      ? Math.min(
          topCount.value * DISTINCT_MODELS_FETCH_FACTOR,
          DISTINCT_MODELS_FETCH_MAX
        )
      : topCount.value) + excludedGtins.value.length
)

const modelKey = (product: ProductCardDto): string => {
  const brand = product.identity?.brand?.trim().toUpperCase()
  const model = product.identity?.model?.trim().toUpperCase()
  return brand && model ? `${brand}|${model}` : `gtin:${product.gtin}`
}

/** Keeps the first (best ranked) product of each brand and model, up to `top`. */
const keepDistinctModels = (
  products: ProductCardDto[],
  top: number
): ProductCardDto[] => {
  const seen = new Set<string>()
  return products
    .filter(product => {
      const key = modelKey(product)
      if (seen.has(key)) {
        return false
      }
      seen.add(key)
      return true
    })
    .slice(0, top)
}

// `sort` accepts a known keyword (ecoscore) or a raw field mapping. Order can be
// suffixed with ":asc" / ":desc"; impact score defaults to descending.
const sortRequest = computed<SortRequestDto>(() => {
  const raw = (props.sort ?? 'ecoscore').trim()
  const [keyword, order] = raw.split(':')
  const field =
    !keyword || keyword === 'ecoscore' || keyword === 'impact'
      ? ECOSCORE_RELATIVE_FIELD
      : keyword

  return {
    sorts: [
      {
        field,
        order: order === 'asc' ? 'asc' : 'desc',
      },
    ],
  }
})

// Mirrors the competition filter of the category page (`offersCount` range).
const requestFilters = computed<Filter[]>(() => [
  ...(props.filters ?? []),
  ...(props.requireOffers || normalizedSubcategory.value
    ? [{ field: 'offersCount', operator: 'range' as const, min: 1 }]
    : []),
])

type SubcategoryResolution = {
  filters: Filter[]
  url: string
} | null

const categoryHome = (verticalHomeUrl?: string) =>
  verticalHomeUrl?.replace(/^\/+|\/+$/g, '') ?? ''

// Same source as CategoryPage.vue: the category detail served by front-api.
// The id is a sub-category (its own page) or, failing that, a vertical subset
// (`capacity_small`...): the category page with that subset activated (GOU-3343).
const resolveSubcategory = async (): Promise<SubcategoryResolution> => {
  try {
    const category = await fetchCategoryById(normalizedVertical.value)
    const home = categoryHome(category.verticalHomeUrl)
    const subCategory = category.subCategories?.find(
      candidate => candidate.id === normalizedSubcategory.value
    )
    const slug = subCategory?.slug?.trim()
    if (subCategory && slug) {
      return {
        filters:
          buildFilterRequestFromCriteria(subCategory.activatedFilters ?? [])
            .filters ?? [],
        url: `/${home ? `${home}/` : ''}${slug.replace(/^\/+/, '')}`,
      }
    }

    const subset = category.subsets?.find(
      candidate => candidate.id === normalizedSubcategory.value
    )
    const subsetFilters =
      buildFilterRequestFromCriteria(subset?.criterias ?? []).filters ?? []
    if (!subset?.id || !subsetFilters.length || !home) {
      return null
    }

    return {
      filters: subsetFilters,
      url: `/${home}${buildCategoryHash({ activeSubsets: [subset.id] })}`,
    }
  } catch (error) {
    console.error('Failed to load guide product grid subcategory', error)
    return null
  }
}

const resolveCategoryUrl = async (): Promise<string | null> => {
  try {
    const category = await fetchCategoryById(normalizedVertical.value)
    const home = categoryHome(category.verticalHomeUrl)
    return home ? `/${home}` : null
  } catch (error) {
    console.error('Failed to load guide product grid category', error)
    return null
  }
}

// The cards do not read the offers by condition: about 3 KB a product in the
// page payload of an article (GOU-4321).
const withoutOffersByCondition = (product: ProductCardDto): ProductCardDto => {
  if (!product.offers?.offersByCondition) {
    return product
  }
  const { offersByCondition: _offersByCondition, ...offers } = product.offers
  return { ...product, offers }
}

type GridData = {
  products: ProductCardDto[]
  /** Products matching the search, before `top` and the dropped ones (page metadata). */
  total: number | null
  seeAllUrl: string | null
  unknownSubcategory: boolean
}

const { data, pending } = await useAsyncData<GridData>(
  () =>
    `guide-product-grid:${normalizedVertical.value}:${normalizedSubcategory.value}:${topCount.value}:${distinctModels.value}:${props.ratedOnly}:${excludedGtins.value.join(',')}:${props.sort}:${props.seeAllCategory}:${JSON.stringify(requestFilters.value)}`,
  async () => {
    const empty: GridData = {
      products: [],
      total: null,
      seeAllUrl: null,
      unknownSubcategory: false,
    }
    if (!normalizedVertical.value) {
      return empty
    }

    let subFilters: Filter[] = []
    let seeAllUrl: string | null = null
    if (normalizedSubcategory.value) {
      const resolved = await resolveSubcategory()
      if (!resolved) {
        console.warn(
          `guide-product-grid: unknown subcategory "${normalizedSubcategory.value}" for vertical "${normalizedVertical.value}"`
        )
        return { ...empty, unknownSubcategory: true }
      }
      subFilters = resolved.filters
      seeAllUrl = resolved.url
    } else if (props.seeAllCategory) {
      seeAllUrl = await resolveCategoryUrl()
    }
    const searchFilters = [...subFilters, ...requestFilters.value]

    try {
      const response = await csrfFetch<ProductCardSearchResponseDto>(
        '/api/products/cards',
        {
          method: 'POST',
          body: {
            verticalId: normalizedVertical.value,
            pageNumber: 0,
            pageSize: pageSize.value,
            sort: sortRequest.value,
            ...(searchFilters.length
              ? { filters: { filters: searchFilters } }
              : {}),
          } satisfies ProductCardsPayload,
        }
      )

      const excluded = new Set(excludedGtins.value)
      const found = (response.products?.data ?? []).filter(
        product =>
          !excluded.has(String(product.gtin)) &&
          (!props.ratedOnly || resolveImpactScoreNote(product).score !== null)
      )
      const shown = distinctModels.value
        ? keepDistinctModels(found, topCount.value)
        : found.slice(0, topCount.value)
      return {
        ...empty,
        products: shown.map(withoutOffersByCondition),
        total: response.products?.page?.totalElements ?? null,
        seeAllUrl,
      }
    } catch (error) {
      console.error('Failed to load guide product grid', error)
      return { ...empty, seeAllUrl }
    }
  },
  {
    // Hydrated on scroll in a blog article: reuse the server result (GOU-3778).
    getCachedData: getLazyHydrationCachedData,
    watch: [
      normalizedVertical,
      normalizedSubcategory,
      topCount,
      distinctModels,
      excludedGtins,
      () => props.sort,
      () => props.seeAllCategory,
      () => props.ratedOnly,
      requestFilters,
    ],
  }
)

const products = computed(() => data.value?.products ?? [])
const total = computed(() => data.value?.total ?? null)
const seeAllUrl = computed(() => data.value?.seeAllUrl ?? null)
const isUnknownSubcategory = computed(
  () => data.value?.unknownSubcategory === true
)
// `hideWhenEmpty` without product: no element at all, title and slots included.
const isRendered = computed(
  () =>
    !isUnknownSubcategory.value &&
    (pending.value || products.value.length > 0 || !props.hideWhenEmpty)
)

const onWidgetClick = (event: MouseEvent) => {
  const target = (event.target as HTMLElement | null)?.closest?.('a[href]')
  if (!target) {
    return
  }

  trackEvent('product-widget-click', {
    props: {
      page: route.path,
      vertical: normalizedVertical.value,
      subcategory: normalizedSubcategory.value,
      target: target.closest('[data-widget-target="see-all"]')
        ? 'see-all'
        : 'product',
      ...(props.trackingPlacement
        ? { placement: props.trackingPlacement }
        : {}),
    },
  })
}
</script>

<style scoped lang="sass">
.guide-product-grid
  margin: 1.5rem 0

  &__title
    margin: 0 0 1rem
    font-size: 1.25rem
    font-weight: 700
    line-height: 1.3
    color: rgb(var(--v-theme-text-primary))

  // Reserves the height of one card row so the grid does not shift the page when it loads.
  &__skeletons
    min-height: 26rem

  &__see-all
    margin-top: 1rem
    text-align: center

  &__see-all-link
    color: rgb(var(--v-theme-action-secondary))
    font-weight: 600
    text-decoration: underline
    text-underline-offset: 3px

  &__empty
    font-size: 0.85rem
    font-style: italic
    color: rgb(var(--v-theme-text-secondary))
</style>
