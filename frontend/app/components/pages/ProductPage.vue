<template>
  <div class="product-page">
    <ProductMobileBuyBar
      :price-label="bestOfferLink.priceLabel.value"
      :href="bestOfferLink.href.value"
      :merchant-name="bestOfferLink.merchantName.value"
      :condition-label="bestOfferLink.conditionLabel.value"
      :offers-count="bestOfferLink.offersCount.value"
      :visible="isBuyBoxPassed"
      @buy="bestOfferLink.track('product-mobile-buy-bar')"
    />

    <v-container fluid class="product-page__container">
      <v-alert
        v-if="errorMessage"
        type="error"
        variant="tonal"
        border="start"
        class="mb-6"
      >
        {{ errorMessage }}
      </v-alert>

      <div
        v-else-if="pending"
        class="product-page__layout product-page__skeleton"
      >
        <main class="product-page__content">
          <div class="product-page__skeleton-hero-grid mb-8">
            <v-skeleton-loader
              type="image,article"
              class="rounded-xl"
              style="grid-column: span 2"
            />
            <v-skeleton-loader type="card" class="rounded-xl" />
          </div>
          <v-skeleton-loader
            type="heading, paragraph, paragraph"
            class="rounded-xl mb-8"
          />
          <v-skeleton-loader
            type="table-heading, table-row-divider, table-row, table-row, table-row"
            class="rounded-xl mb-8"
          />
        </main>
      </div>

      <div v-else-if="product" class="product-page__layout">
        <main class="product-page__content">
          <section
            :id="sectionIds.hero"
            ref="heroSectionRef"
            class="product-page__section"
          >
            <div class="product-page__hero">
              <ProductHero
                :product="product"
                :breadcrumbs="productBreadcrumbs"
                :vertical-id="categoryDetail?.id ?? ''"
                :impact-score="impactScoreOutOf20 ?? undefined"
                :popular-attributes="heroPopularAttributes"
                :has-category="!!categoryDetail"
                :hide-pricing-panel="hideHeroPricingPanel"
              />
            </div>
            <ProductFactualSummary
              v-if="product?.names?.factualSummary?.text"
              :summary="product.names.factualSummary"
              class="mt-4"
            />
            <ProductAlternativeGtins
              v-if="alternativeGtins.length"
              :gtins="alternativeGtins"
              class="mt-2"
            />
            <ProductVigilanceTeaser
              v-if="product"
              :product="product"
              class="mt-4"
              @click:alerts="scrollToSection(sectionIds.vigilance)"
            />
            <ProductDescriptionsPanel :product="product" class="mt-4" />
          </section>

          <ProductSectionBar
            class="product-page__section-bar"
            :sections="navigableSections"
            :admin-sections="adminNavigableSections"
            :active-section="activeSection"
            :label="$t('product.navigation.label')"
            :price-label="
              bestOfferLink.conditionLabel.value &&
              bestOfferLink.priceLabel.value
                ? `${bestOfferLink.priceLabel.value} · ${bestOfferLink.conditionLabel.value}`
                : bestOfferLink.priceLabel.value
            "
            :buy-href="bestOfferLink.href.value"
            :show-buy="isHeroPassed"
            @navigate="scrollToSection"
            @buy="bestOfferLink.track('product-section-bar')"
          />

          <section
            v-if="categoryDetail"
            :id="sectionIds.impact"
            ref="impactSectionRef"
            class="product-page__section"
          >
            <ProductImpactSection
              :scores="impactScores"
              :radar-data="radarData"
              :product-name="productTitle"
              :product-brand="productBrand"
              :product-model="productModel"
              :product-image="resolvedProductImageSource ?? undefined"
              :vertical-home-url="verticalHomeUrl"
              :vertical-title="normalizedVerticalTitle"
              :subtitle-params="impactSubtitleParams"
              :expanded-score-id="expandedScoreId"
              :on-market-end-date="product.eprel?.onMarketEndDate"
              :score-min="impactScoreMin"
              :score-max="impactScoreMax"
              :impact-status="impactScoreV2"
              :position-level="impactPanelPositionLevel"
            />
          </section>

          <section :id="sectionIds.price" class="product-page__section">
            <ProductPriceSection
              v-if="product.offers"
              :offers="product.offers"
              :product="product"
              :commercial-events="commercialEvents"
              :title-params="priceTitleParams"
              :show-amazon-search-link="hideHeroPricingPanel"
            />
          </section>

          <section
            v-if="product.timeline"
            :id="sectionIds.timeline"
            class="product-page__section"
          >
            <ProductLifeTimeline :timeline="product.timeline" />
          </section>

          <ProductSizeGuide
            v-if="categoryDetail"
            class="product-page__section"
            :vertical-id="categoryDetail.id"
            :indexed-attributes="product.attributes?.indexedAttributes"
          />

          <section
            v-if="showAlternativesSection"
            :id="sectionIds.alternatives"
            class="product-page__section"
          >
            <ProductAlternatives
              :product="product"
              :vertical-id="categoryDetail?.id ?? ''"
              :popular-attributes="categoryDetail?.popularAttributes ?? []"
              :subtitle-params="alternativesSubtitleParams"
              @alternatives-updated="handleAlternativesUpdated"
            />
          </section>

          <section
            v-if="questionsEnabled && categoryDetail?.id"
            class="product-page__section d-flex justify-center"
            data-test="product-question-ask"
          >
            <QuestionAskButton
              :vertical-id="categoryDetail.id"
              :product-name="productTitle"
              source="product"
            />
          </section>

          <section class="product-page__section">
            <ProductRelatedLinks
              :products="relatedLinks.products"
              :sub-category="relatedLinks.subCategory"
              :vertical-home-url="verticalHomeUrl"
              :vertical-title="normalizedVerticalTitle"
              :guides="categoryDetail?.guides ?? []"
            />
          </section>

          <section
            v-if="showVigilanceSection"
            :id="sectionIds.vigilance"
            class="product-page__section"
          >
            <ProductVigilanceSection
              :product="product"
              :attribute-configs="
                categoryDetail?.attributesConfig?.configs ?? []
              "
              :on-market-end-date="product.eprel?.onMarketEndDate"
              @click:offers="scrollToSection(subSectionIds.priceOffers)"
            />
          </section>

          <section
            v-if="showAttributesSection"
            :id="sectionIds.attributes"
            class="product-page__section"
          >
            <ProductAttributesSection
              :product="product"
              :attribute-configs="
                categoryDetail?.attributesConfig?.configs ?? []
              "
              :title-params="attributesTitleParams"
            />
          </section>

          <section
            v-if="product.resources?.pdfs?.length"
            :id="sectionIds.docs"
            class="product-page__section"
          >
            <ProductDocumentationSection :pdfs="product.resources.pdfs" />
          </section>

          <!-- Last public section, rendered from the SSR payload: it never
               pushes content already displayed (CLS, GOU-2302). Absent when
               no source declares a licence or an attribution. -->
          <section
            v-if="attributedSources.length"
            :id="sectionIds.sources"
            class="product-page__section"
          >
            <ProductSourcesSection :sources="attributedSources" />
          </section>

          <section
            v-if="showAdminSection"
            :id="sectionIds.adminPanel"
            class="product-page__section"
          >
            <ProductAdminSection
              :product="product"
              :panel-id="sectionIds.adminPanel"
              :json-section-id="sectionIds.adminJson"
              :datasources-section-id="sectionIds.adminDatasources"
              :vertical-config="categoryDetail"
            />
          </section>
        </main>
      </div>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { useWindowScroll, useThrottleFn } from '@vueuse/core'
import {
  computed,
  defineAsyncComponent,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue'
import { createError } from 'h3'
import {
  mdiAlertCircleOutline,
  mdiCodeJson,
  mdiCompareHorizontal,
  mdiCurrencyEur,
  mdiDatabaseOutline,
  mdiFileDocumentOutline,
  mdiFormatListBulleted,
  mdiInformationOutline,
  mdiLeaf,
  mdiOpenInNew,
} from '@mdi/js'
import type {
  Agg,
  AggregationBucketDto,
  AggregationResponseDto,
  AttributeConfigDto,
  CommercialEvent,
  ProductIndexedAttributeDto,
  ProductDto,
  ProductReferenceDto,
  ProductScoreDto,
  ProductSearchResponseDto,
} from '~~/shared/api-client'
import { AggTypeEnum } from '~~/shared/api-client/models/Agg'
import { normalizeTimestamp } from '~/utils/date-parsing'
import { isDataQualityBelowCategoryAverage } from '~/utils/_product-verdict'
import { hasConflictingAttributes } from '~/utils/_product-conflicts'
import {
  resolveImpactScoreV2,
  resolvePanelPositionLevel,
} from '~/utils/_impact-score-v2'
import {
  resolveBrandCriterion,
  resolveImpactCriterionLabel,
} from '~/utils/_impact-score-brand-part'
import type { ScoreView } from '~/components/product/impact/impact-types'
import { resolveComputedCriterionValue } from '~/components/product/impact/impact-criterion-value'
import type { ProductRouteMatch } from '~~/shared/utils/_product-route'
import {
  isBackendNotFoundError,
  isValidGtin,
} from '~~/shared/utils/_product-route'
import { createBackendUnavailableError } from '~/utils/ssr-backend-error'
import { buildProductJsonLdGraph } from '~/utils/product-jsonld'
import { buildProductMeta } from '~/utils/seo/product-meta'
import { resolveProductRobots } from '~/utils/seo/product-robots'
import {
  resolveAlternativeGtins,
  resolveMasterCanonicalPath,
} from '~/utils/seo/product-canonical'

import ProductSectionBar from '~/components/product/ProductSectionBar.vue'
import ProductMobileBuyBar from '~/components/product/ProductMobileBuyBar.vue'
import ProductDescriptionsPanel from '~/components/product/ProductDescriptionsPanel.vue'
import { useBestOfferLink } from '~/composables/useBestOfferLink'
import ProductHero from '~/components/product/ProductHero.vue'
import ProductFactualSummary from '~/components/product/ProductFactualSummary.vue'
import ProductAlternativeGtins from '~/components/product/ProductAlternativeGtins.vue'
import ProductSizeGuide from '~/components/product/ProductSizeGuide.vue'
import ProductVigilanceTeaser from '~/components/product/ProductVigilanceTeaser.vue'
import type { ProductHeroBreadcrumb } from '~/components/product/ProductHero.vue'
import { useCategories } from '~/composables/categories/useCategories'
import {
  attributedProductSources,
  provideProductSources,
} from '~/composables/useProductSources'
import { useAuth } from '~/composables/useAuth'
import { useI18n } from 'vue-i18n'
import { resolveScoreNumericValue } from '~/utils/score-values'
import { formatBrandModelTitle, humanizeSlug } from '~/utils/_product-title'
import { resolveProductTitle } from '~/utils/_product-title-resolver'
import ProductRelatedLinks from '~/components/product/ProductRelatedLinks.vue'
import { useProductRelatedLinks } from '~/composables/product/useProductRelatedLinks'
import {
  buildImpactAggregateAnchorId,
  buildImpactScoreGroups,
} from '~/components/product/impact/impact-score-groups'
import { transformRadarValue } from '~/utils/radar-utils'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'

const ProductPriceSection = defineLazyHydratedComponent(
  () => import('~/components/product/ProductPriceSection.vue')
)
const ProductAttributesSection = defineAsyncComponent(
  () => import('~/components/product/ProductAttributesSection.vue')
)
const ProductImpactSection = defineLazyHydratedComponent(
  () => import('~/components/product/ProductImpactSection.vue')
)
const ProductAlternatives = defineLazyHydratedComponent(
  () => import('~/components/product/impact/ProductAlternatives.vue')
)
const ProductDocumentationSection = defineLazyHydratedComponent(
  () => import('~/components/product/ProductDocumentationSection.vue')
)
const ProductSourcesSection = defineLazyHydratedComponent(
  () => import('~/components/product/ProductSourcesSection.vue')
)
const ProductAdminSection = defineAsyncComponent(
  () => import('~/components/product/ProductAdminSection.vue')
)
const ProductLifeTimeline = defineAsyncComponent(
  () => import('~/components/product/ProductLifeTimeline.vue')
)
const ProductVigilanceSection = defineAsyncComponent(
  () => import('~/components/product/ProductVigilanceSection.vue')
)

const route = useRoute()
const requestURL = useRequestURL()
const requestFetch = useRequestFetch()
const domainHeaders = useRequestHeaders(['host', 'x-forwarded-host'])
const runtimeConfig = useRuntimeConfig()
// Gates the whole "Poser ma question" section, so a disabled flag leaves no empty flex item.
const questionsEnabled = computed(() =>
  Boolean(runtimeConfig.public.questionsEnabled)
)
const { $fetch: csrfFetch } = useNuxtApp()
const { t, te, locale } = useI18n()
const { isLoggedIn } = useAuth()
const { y: scrollY } = useWindowScroll()

const heroSectionRef = ref<HTMLElement | null>(null)

// Every component the page needs is server-rendered so the whole product page —
// hero attributes, the lifecycle timeline and all sections — has its final height
// at first paint. Fetching any of these client-side and merging them into the
// reactive product re-rendered taller content after hydration, which caused large
// post-load layout shifts (CWV: CLS) and moved the LCP element. See
// fix/cwv-product-cls-lcp.
const PRODUCT_COMPONENTS = [
  'base',
  'identity',
  'names',
  'resources',
  'scores',
  'offers',
  'eprel',
  'attributes',
  'timeline',
  // Sources with their licence and attribution (GOU-2302).
  'datasources',
].join(',')

const impactSectionRef = ref<HTMLElement | null>(null)

// Section bar price and mobile buy bar (fiche produit v3): shown once the hero,
// or on phones its buy box, has scrolled under the 64px site header.
// Throttled to ~60fps to avoid layout reads (getBoundingClientRect) every scroll tick.
const SITE_HEADER_HEIGHT = 64
const isHeroPassed = ref(false)
const isBuyBoxPassed = ref(false)

const updateBuyBarsVisibility = useThrottleFn(() => {
  if (!import.meta.client || !heroSectionRef.value) {
    isHeroPassed.value = false
    isBuyBoxPassed.value = false
    return
  }
  isHeroPassed.value =
    heroSectionRef.value.getBoundingClientRect().bottom <= SITE_HEADER_HEIGHT
  const buyBox = heroSectionRef.value.querySelector('.product-hero__buy')
  isBuyBoxPassed.value = buyBox
    ? buyBox.getBoundingClientRect().bottom <= SITE_HEADER_HEIGHT
    : isHeroPassed.value
}, 16)

watch(scrollY, updateBuyBarsVisibility, { immediate: true })

const props = defineProps<{
  productRoute: ProductRouteMatch
}>()

const productRoute = props.productRoute

if (!productRoute) {
  throw createError({ statusCode: 404, statusMessage: 'Page not found' })
}

const { categorySlug, gtin } = productRoute

// Placeholder or mistyped GTINs (all zeros, wrong check digit) are not products:
// answer a real 404 without asking the backend.
if (!isValidGtin(gtin)) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Product not found',
    fatal: true,
  })
}

const productLoadError = ref<Error | null>(null)

const {
  data: productData,
  pending,
  error,
} = await useAsyncData<ProductDto | null>(
  `product-${gtin}`,
  async () => {
    productLoadError.value = null
    try {
      return await requestFetch<ProductDto>(`/api/products/${gtin}`, {
        query: { include: PRODUCT_COMPONENTS },
        headers: domainHeaders,
      })
    } catch (fetchError) {
      if (isBackendNotFoundError(fetchError)) {
        throw createError({
          statusCode: 404,
          statusMessage: 'Product not found',
          cause: fetchError,
        })
      }

      const fallbackMessage =
        fetchError instanceof Error && fetchError.message?.trim().length
          ? fetchError.message
          : String(t('error.page.generic.statusMessage'))

      productLoadError.value =
        fetchError instanceof Error ? fetchError : new Error(fallbackMessage)

      if (!productLoadError.value.message?.trim().length) {
        productLoadError.value.message = fallbackMessage
      }

      console.error('Failed to load product details', fetchError)

      return null
    }
  },
  { server: true, immediate: true }
)

// useAsyncData only stores the handler's error in `error.value`; it does not
// propagate it to the SSR response. An unknown GTIN must bubble up as a real
// 404 (not a 200 "soft 404" with a fallback title), so rethrow it here.
if (error.value?.statusCode === 404) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Product not found',
    fatal: true,
  })
}

// A backend failure (5xx, timeout) during SSR answers 503 + Retry-After instead of
// a 200 page with an error banner, which crawlers index as a soft 404. On the
// client the banner stays: a successful SSR page is never replaced by error.vue.
const ssrRequestEvent = useRequestEvent()
if (ssrRequestEvent && (productLoadError.value || error.value)) {
  throw createBackendUnavailableError(
    productLoadError.value ?? error.value,
    ssrRequestEvent
  )
}

const product = computed(() => productData.value)

// Licence and portal of each source, read by every sourcing tooltip (GOU-2302).
provideProductSources(() => product.value?.datasources?.sources)
// Sources credited in the "Sources" block: those declaring a licence or an
// attribution only.
const attributedSources = computed(() =>
  attributedProductSources(product.value?.datasources?.sources)
)

if (product.value?.fullSlug) {
  const currentPath = route.path.startsWith('/') ? route.path : `/${route.path}`
  const canonicalSlug = product.value.fullSlug.trim()
  const targetPath = canonicalSlug?.startsWith('/')
    ? canonicalSlug
    : `/${canonicalSlug}`

  // 301 to the product's canonical path whenever the requested URL differs.
  // Genuinely uncategorized products have a gtin-slug fullSlug equal to the
  // requested path, so this is a no-op for them. Categorized products reached
  // via the legacy non-vertical /{gtin}-{slug} URL (or via a stale slug) are
  // redirected to their canonical category URL, which prevents the duplicate
  // indexing Google was producing by ignoring the soft rel=canonical.
  if (targetPath !== currentPath) {
    await navigateTo(targetPath, { replace: true, redirectCode: 301 })
  }
}

const { selectCategoryBySlug } = useCategories()

const categoryDetail = ref<Awaited<
  ReturnType<typeof selectCategoryBySlug>
> | null>(null)

const requestedScoreIds = computed(() => {
  const ids: string[] = []

  const pushId = (candidate: unknown) => {
    if (typeof candidate !== 'string') {
      return
    }

    const normalized = candidate.trim()
    if (!normalized.length || ids.includes(normalized)) {
      return
    }

    ids.push(normalized)
  }

  pushId('ECOSCORE')

  const ponderations =
    categoryDetail.value?.impactScoreConfig?.criteriasPonderation ?? {}
  Object.keys(ponderations).forEach(key => pushId(key))

  return ids
})

const scoreCoefficientMap = computed<Record<string, number>>(() => {
  const raw =
    categoryDetail.value?.impactScoreConfig?.criteriasPonderation ?? {}

  return Object.entries(raw).reduce<Record<string, number>>(
    (acc, [key, value]) => {
      const normalizedKey =
        typeof key === 'string' ? key.trim().toUpperCase() : ''
      if (!normalizedKey.length) {
        return acc
      }

      const numericValue = typeof value === 'number' ? value : Number(value)
      if (!Number.isFinite(numericValue)) {
        return acc
      }

      acc[normalizedKey] = Math.min(Math.max(numericValue, 0), 1)
      return acc
    },
    {}
  )
})

const attributeConfigMap = computed(() => {
  const configs = categoryDetail.value?.attributesConfig?.configs ?? []

  return configs.reduce((map, attribute) => {
    const normalizedKey = attribute.key?.toString().trim().toUpperCase()
    if (normalizedKey?.length) {
      map.set(normalizedKey, attribute as AttributeConfigDto)
    }

    return map
  }, new Map<string, AttributeConfigDto>())
})

const availableImpactCriteriaMap = computed(() => {
  const criterias = categoryDetail.value?.availableImpactScoreCriterias ?? []

  return criterias.reduce((map, key) => {
    const normalizedKey = key?.toString().trim().toUpperCase()
    if (normalizedKey?.length) {
      const attribute = attributeConfigMap.value.get(normalizedKey)
      map.set(normalizedKey, {
        title: attribute?.scoreTitle ?? attribute?.name ?? normalizedKey,
        description: attribute?.scoreDescription ?? null,
        utility: attribute?.scoreUtility ?? null,
      })
    }

    return map
  }, new Map<string, { title: string; description: string | null; utility: string | null }>())
})

if (categorySlug) {
  try {
    // Kept in the local ref only: the shared `categories-current` state would
    // serialize the whole vertical config (about 80 kB) in the page payload.
    categoryDetail.value = await selectCategoryBySlug(categorySlug, {
      setCurrent: false,
    })
  } catch (categoryError) {
    if (
      !(categoryError instanceof Error) ||
      categoryError.name !== 'CategoryNotFoundError'
    ) {
      console.error(
        'Failed to resolve category detail for product page.',
        categoryError
      )

      // Without the vertical detail the page would be rendered (and indexed) as an
      // uncategorized product: fail the SSR instead.
      const categoryRequestEvent = useRequestEvent()
      if (categoryRequestEvent) {
        throw createBackendUnavailableError(categoryError, categoryRequestEvent)
      }
    }
  }
}

const { data: aggregationsData } = await useAsyncData<
  Record<string, AggregationResponseDto>
>(
  `product-aggregations-${categorySlug ?? gtin}`,
  async () => {
    if (!product.value || !categoryDetail.value?.id) return {}
    const scores = requestedScoreIds.value
    if (!scores.length) return {}

    const aggs: Agg[] = scores.map(scoreId => ({
      name: `score_${scoreId}`,
      field: `scores.${scoreId}.value`,
      type: AggTypeEnum.Range,
      step: 0.5,
    }))

    try {
      const response = await csrfFetch<ProductSearchResponseDto>(
        '/api/products/search',
        {
          method: 'POST',
          // Only the aggregations are read. front-api turns a page size of 0
          // into its default of 20 full products (about 1.3 MB to parse on
          // every render): ask for one product with its `base` component.
          body: {
            verticalId: categoryDetail.value.id,
            pageSize: 1,
            include: ['base'],
            aggs: { aggs },
          },
        }
      )

      const resolved: Record<string, AggregationResponseDto> = {}
      ;(response.aggregations ?? []).forEach(aggregation => {
        if (aggregation.name) {
          resolved[aggregation.name] = aggregation
        }
      })
      return resolved
    } catch (aggregationError) {
      console.error('Failed to fetch impact aggregations', aggregationError)
      return {}
    }
  },
  // Server-rendered so the impact section's radar/score distribution has its final
  // height at first paint instead of filling in after hydration (CWV: CLS).
  { server: true, immediate: true }
)

const aggregations = computed(() => aggregationsData.value ?? {})

// Crawlable internal links (sub-category, sibling products, guides), resolved during SSR.
const relatedLinks = await useProductRelatedLinks(product, categoryDetail)

const productTitle = computed(() => {
  const rawSlug = product.value?.slug ?? ''
  const normalizedSlug = rawSlug.trim()
  const slugFallback = normalizedSlug
    ? humanizeSlug(normalizedSlug, locale.value) || normalizedSlug
    : ''
  const gtinValue = product.value?.gtin ?? gtin
  const gtinFallback = gtinValue
    ? t('product.meta.gtinFallback', { gtin: gtinValue })
    : ''

  if (!product.value) {
    return slugFallback || gtinFallback
  }

  const resolvedTitle = resolveProductTitle(product.value, locale.value, {
    preferH1Title: true,
    uppercaseBrand: true,
    gtinFallback,
  })

  return resolvedTitle || slugFallback || gtinFallback
})

// Structured-data name: the brand casing is kept as in the data (no forced
// capitals), unlike the display title.
const productJsonLdName = computed(() => {
  if (!product.value) {
    return productTitle.value
  }

  return (
    resolveProductTitle(product.value, locale.value, {
      preferH1Title: true,
      gtinFallback: product.value.gtin
        ? t('product.meta.gtinFallback', { gtin: product.value.gtin })
        : '',
    }) || productTitle.value
  )
})

const heroPopularAttributes = computed(
  () => categoryDetail.value?.popularAttributes ?? []
)
// The route slug is the vertical home URL (matched in selectCategoryBySlug),
// so it backs up a detail payload that omits verticalHomeUrl.
const verticalHomeUrl = computed(
  () =>
    categoryDetail.value?.verticalHomeUrl?.trim() ||
    (typeof categorySlug === 'string' ? categorySlug.trim() : '') ||
    ''
)
const verticalTitle = computed(() => {
  const candidates = [
    categoryDetail.value?.verticalHomeTitle,
    categoryDetail.value?.verticalMetaTitle,
  ]

  for (const candidate of candidates) {
    if (typeof candidate === 'string' && candidate.trim().length) {
      return candidate.trim()
    }
  }

  return ''
})
const normalizedVerticalTitle = computed(() => {
  const title = verticalTitle.value
  if (!title.length) {
    return ''
  }

  try {
    return title.toLocaleLowerCase(locale.value)
  } catch (error) {
    if (import.meta.dev) {
      console.warn('Failed to localize vertical title casing.', error)
    }

    return title.toLowerCase()
  }
})

const handleAlternativesUpdated = (payload: {
  hasAlternatives: boolean
  hydrated: boolean
}) => {
  alternativesHydrated.value = payload.hydrated
  hasAlternatives.value = payload.hasAlternatives
}

const productBrand = computed(() => {
  const brand = product.value?.identity?.brand
  return typeof brand === 'string' ? brand.trim() : ''
})

const productModel = computed(() => {
  const model = product.value?.identity?.model
  return typeof model === 'string' ? model.trim() : ''
})

const modelVariations = computed(() => {
  const identity = product.value?.identity
  const candidates: string[] = []

  if (identity?.model) {
    candidates.push(identity.model)
  }

  // Typed as a Set by the generated client, but the payload reaches the page
  // as JSON through the Nuxt server route, hence an array.
  const akaModels = identity?.akaModels as Set<string> | string[] | undefined
  if (akaModels instanceof Set) {
    candidates.push(...Array.from(akaModels))
  } else if (Array.isArray(akaModels)) {
    candidates.push(...akaModels)
  }

  const deduped = new Map<string, string>()
  for (const candidate of candidates) {
    if (typeof candidate !== 'string') {
      continue
    }

    const normalized = candidate.trim()
    if (!normalized.length) {
      continue
    }

    const key = normalized.toLocaleLowerCase(locale.value)
    if (!deduped.has(key)) {
      deduped.set(key, normalized)
    }
  }

  return Array.from(deduped.values()).sort(
    (current, next) => current.length - next.length
  )
})

const sectionModelVariationCycle = computed(() => {
  const variations = modelVariations.value

  const sectionOrder = [
    'impactSubtitle',
    'aiTitle',
    'priceTitle',
    'alternativesSubtitle',
    'attributesTitle',
  ] as const

  const resolved: Record<(typeof sectionOrder)[number], string> = {
    impactSubtitle: '',
    aiTitle: '',
    priceTitle: '',
    alternativesSubtitle: '',
    attributesTitle: '',
  }

  if (!variations.length) {
    return resolved
  }

  let index = 0
  for (const key of sectionOrder) {
    resolved[key] = variations[index] ?? ''
    index = (index + 1) % variations.length
  }

  return resolved
})

const formatModelVariationLabel = (variation: string) => {
  const trimmedVariation = variation.trim()
  const brand = productBrand.value

  if (brand && trimmedVariation) {
    return `${brand} - ${trimmedVariation}`
  }

  return trimmedVariation || brand
}

const buildModelVariationParams = (options: {
  key:
    | 'impactSubtitle'
    | 'aiTitle'
    | 'priceTitle'
    | 'alternativesSubtitle'
    | 'attributesTitle'
}) => {
  const variation = sectionModelVariationCycle.value[options.key]
  const fallbackBrand = productBrand.value
  const resolvedVariation = variation
    ? formatModelVariationLabel(variation)
    : ''
  const modelVariation = resolvedVariation || fallbackBrand

  if (!modelVariation) {
    return undefined
  }

  return {
    modelVariation,
  }
}

const impactSubtitleParams = computed(() =>
  buildModelVariationParams({ key: 'impactSubtitle' })
)
const priceTitleParams = computed(() =>
  buildModelVariationParams({ key: 'priceTitle' })
)
const alternativesSubtitleParams = computed(() =>
  buildModelVariationParams({ key: 'alternativesSubtitle' })
)
const attributesTitleParams = computed(() =>
  buildModelVariationParams({ key: 'attributesTitle' })
)

const brandModelTitle = computed(() =>
  formatBrandModelTitle(productBrand.value, productModel.value, locale.value)
)

const productMetaTitle = computed(() => {
  return brandModelTitle.value.length
    ? brandModelTitle.value
    : productTitle.value
})

// Home → vertical → sub-category (→ product, appended by the hero). The taxonomy
// `/categories/**` is deliberately left out: those pages are thin and not indexed.
const productBreadcrumbs = computed<ProductHeroBreadcrumb[]>(() => {
  if (!categoryDetail.value) {
    return []
  }

  const crumbs: ProductHeroBreadcrumb[] = [
    { title: t('navigation.home'), link: '/' },
  ]

  const homeUrl = verticalHomeUrl.value
  if (homeUrl) {
    crumbs.push({
      title: verticalTitle.value || homeUrl,
      link: homeUrl.startsWith('/') ? homeUrl : `/${homeUrl}`,
    })
  }

  const subCategory = relatedLinks.value.subCategory
  if (subCategory) {
    crumbs.push({ title: subCategory.title, link: subCategory.href })
  }

  return crumbs
})

const productMetaDescription = computed(() => {
  const explicit = product.value?.names?.metaDescription?.trim()
  if (explicit) {
    return explicit
  }

  return fallbackSeoMetaDescription.value
})

const toAbsoluteUrl = (value?: string | null) => {
  if (!value) {
    return undefined
  }

  try {
    return new URL(value, requestURL.origin).toString()
  } catch (error) {
    if (import.meta.dev) {
      console.warn('Failed to build absolute URL for product asset.', error)
    }

    return undefined
  }
}

const canonicalPath = computed(() => {
  const fallbackPath = route.path.startsWith('/')
    ? route.path
    : `/${route.path}`
  const preferredSlug = product.value?.fullSlug ?? null
  const normalizedSlug = preferredSlug
    ? preferredSlug.startsWith('/')
      ? preferredSlug
      : `/${preferredSlug}`
    : fallbackPath

  const sanitized = normalizedSlug.split('#')[0]?.split('?')[0]

  return sanitized?.length ? sanitized : fallbackPath
})

const canonicalUrl = computed(() =>
  new URL(canonicalPath.value, requestURL.origin).toString()
)
// A duplicate page points its rel=canonical to the master page of its group
// and stays served; the master lists the other GTINs (GOU-2733). front-api
// only sends base.duplicateGroup in a vertical that enables masterCanonical.
const duplicateGroup = computed(() => product.value?.base?.duplicateGroup)
const seoCanonicalUrl = computed(() => {
  const masterPath = resolveMasterCanonicalPath(duplicateGroup.value)

  return masterPath
    ? new URL(masterPath, requestURL.origin).toString()
    : canonicalUrl.value
})
const alternativeGtins = computed(() =>
  resolveAlternativeGtins(duplicateGroup.value)
)
// Hidden verticals stay fully out of the index; uncategorised products and
// products without active offer nor current ImpactScore stay out but their
// links are followed (GOU-2705).
const productRobotsContent = computed(() =>
  resolveProductRobots({
    category: categoryDetail.value,
    indexable: product.value?.base?.indexable,
    duplicateGroup: duplicateGroup.value,
  })
)

const resolvedProductImageSource = computed(() => {
  const galleryImages = product.value?.resources?.images ?? []
  const firstGalleryImage =
    galleryImages.find(image => Boolean(image?.url))?.url ??
    galleryImages.find(image => Boolean(image?.originalUrl))?.originalUrl

  return (
    product.value?.resources?.coverImagePath ??
    product.value?.resources?.externalCover ??
    product.value?.base?.coverImagePath ??
    firstGalleryImage ??
    null
  )
})

const ogImageUrl = computed(() => {
  const source = resolvedProductImageSource.value ?? '/nudger-icon-512x512.png'
  return toAbsoluteUrl(source)
})

const ogImageAlt = computed(() => productTitle.value)

const ogImageDimensions = computed<{ width?: number; height?: number }>(() => {
  const source = resolvedProductImageSource.value
  if (!source) return {}
  const match = product.value?.resources?.images?.find(
    img => img?.url === source || img?.originalUrl === source
  )
  return {
    width: match?.width ?? undefined,
    height: match?.height ?? undefined,
  }
})
const productScoreMap = computed<Record<string, ProductScoreDto | undefined>>(
  () => {
    return (product.value?.scores?.scores ?? {}) as Record<
      string,
      ProductScoreDto | undefined
    >
  }
)

const resolveProductScoreById = (scoreId: string): ProductScoreDto | null => {
  const normalized = typeof scoreId === 'string' ? scoreId.trim() : ''
  if (!normalized.length) {
    return null
  }

  const scores = productScoreMap.value
  if (scores[normalized]) {
    return scores[normalized] ?? null
  }

  const upper = normalized.toUpperCase()
  if (upper !== normalized && scores[upper]) {
    return scores[upper] ?? null
  }

  const lower = normalized.toLowerCase()
  if (lower !== normalized && scores[lower]) {
    return scores[lower] ?? null
  }

  return null
}

const isRenderableScore = (
  score: ProductScoreDto | undefined | null
): score is ProductScoreDto & { id: string; name: string } => {
  return (
    typeof score?.id === 'string' &&
    score.id.length > 0 &&
    typeof score.name === 'string' &&
    score.name.length > 0
  )
}

const selectedProductScores = computed(() => {
  return requestedScoreIds.value
    .map(scoreId => resolveProductScoreById(scoreId))
    .filter(isRenderableScore)
})

const ENERGY_CLASS_SCORE_IDS = new Set([
  'CLASSE_ENERGY',
  'CLASSE_ENERGY_SDR',
  'CLASSE_ENERGY_HDR',
])

const normalizeEprelValue = (value: unknown): string | null => {
  if (typeof value !== 'string') {
    return null
  }

  const trimmed = value.trim()
  return trimmed.length ? trimmed : null
}

const resolveCategorySpecificAttribute = (key: string): string | null => {
  const attributes = product.value?.eprel?.categorySpecificAttributes
  if (!attributes || typeof attributes !== 'object') {
    return null
  }

  return normalizeEprelValue((attributes as Record<string, unknown>)[key])
}

const resolveEnergyClassDisplay = (
  scoreId: string,
  attributeValue: string | null
): string | null => {
  const normalizedAttribute = attributeValue?.trim() ?? ''
  if (normalizedAttribute.length) {
    return normalizedAttribute
  }

  if (scoreId === 'CLASSE_ENERGY_SDR') {
    return resolveCategorySpecificAttribute('energyClassSDR')
  }

  if (scoreId === 'CLASSE_ENERGY_HDR') {
    return resolveCategorySpecificAttribute('energyClassHDR')
  }

  return (
    normalizeEprelValue(product.value?.eprel?.energyClass) ??
    resolveCategorySpecificAttribute('energyClass') ??
    resolveCategorySpecificAttribute('energyClassSDR') ??
    resolveCategorySpecificAttribute('energyClassHDR')
  )
}

const resolveEnergyClassImage = (scoreId: string): string | null => {
  const categorySpecific = resolveCategorySpecificAttribute(
    'energyClassImageWithScale'
  )
  const generic = normalizeEprelValue(product.value?.eprel?.energyClassImage)

  if (scoreId === 'CLASSE_ENERGY') {
    return categorySpecific ?? generic
  }

  if (scoreId === 'CLASSE_ENERGY_SDR' || scoreId === 'CLASSE_ENERGY_HDR') {
    return categorySpecific ?? generic
  }

  return null
}

const impactScoreV2 = computed(() =>
  resolveImpactScoreV2(product.value?.scores)
)

// A brand criterion has no attribute config: without its i18n label, the details
// table, its card and the radar would show its key (BRAND_RELIABILITY, GOU-4469).
const impactCriterionLabel = (
  scoreId: string,
  label: string | null | undefined
): string => resolveImpactCriterionLabel(scoreId, label, t, te)

// The impact panel names the rank, V1 included (GOU-4068).
const impactPanelPositionLevel = computed(() =>
  resolvePanelPositionLevel(product.value?.scores)
)

// V2: a criterion of the active matrix that the product does not have is
// listed as "not filled in" (never drawn in the radar, which skips it).
const notFilledMatrixScores = computed(() => {
  if (!impactScoreV2.value) return []
  const present = new Set(
    selectedProductScores.value.map(score => score.id?.trim().toUpperCase())
  )
  return Object.keys(scoreCoefficientMap.value)
    .filter(key => !present.has(key))
    .map(key => {
      const attributeConfig = attributeConfigMap.value.get(key)
      return {
        id: key,
        name: impactCriterionLabel(
          key,
          availableImpactCriteriaMap.value.get(key)?.title ??
            attributeConfig?.name
        ),
      }
    })
})

const impactScores = computed(() => {
  const desiredScores = selectedProductScores.value
  const coefficients = scoreCoefficientMap.value

  const filledScores = desiredScores.map(score => {
    const normalizedScoreId = score.id?.toString().trim().toUpperCase() ?? ''
    const attributeConfig = normalizedScoreId
      ? attributeConfigMap.value.get(normalizedScoreId)
      : undefined
    const criterion = normalizedScoreId
      ? availableImpactCriteriaMap.value.get(normalizedScoreId)
      : undefined
    const aggregation = aggregations.value[`score_${score.id}`]
    const distribution = (aggregation?.buckets ?? [])
      .map((bucket: AggregationBucketDto) => ({
        label: bucket.key != null ? String(bucket.key) : '',
        value: Number(bucket.count ?? 0),
      }))
      .filter(bucket => bucket.label.length > 0)

    // For ECOSCORE, use the absolute value; for subscores, use relative value
    const isEcoscore = score.id?.toUpperCase() === 'ECOSCORE'
    const absoluteScoreValue =
      typeof score.value === 'number' && Number.isFinite(score.value)
        ? score.value
        : null
    const relativeScoreValue =
      typeof score.relativ?.value === 'number' &&
      Number.isFinite(score.relativ.value)
        ? score.relativ.value
        : null

    const participateInScores = attributeConfig?.participateInScores
      ? Array.from(attributeConfig.participateInScores)
      : []
    const participateInACV = attributeConfig?.participateInACV
      ? Array.from(attributeConfig.participateInACV)
      : []
    const attribute = normalizedScoreId
      ? findIndexedAttribute(normalizedScoreId)
      : null
    // A computed criterion has no indexed attribute of its key: its value is the score's (GOU-4735).
    const attributeValue = attribute
      ? resolveIndexedAttributeValue(attribute)
      : resolveComputedCriterionValue(score, attributeConfig)
    const attributeSourcing = attribute?.sourcing ?? null
    const attributeSuffix = attributeConfig?.suffix ?? null
    const aggregates =
      (
        score as ProductScoreDto & {
          aggregates?: Record<string, number> | null
        }
      ).aggregates ?? null
    const isEnergyClassScore = ENERGY_CLASS_SCORE_IDS.has(normalizedScoreId)
    const energyClassDisplay = isEnergyClassScore
      ? resolveEnergyClassDisplay(normalizedScoreId, attributeValue)
      : null
    const energyClassImage = isEnergyClassScore
      ? resolveEnergyClassImage(normalizedScoreId)
      : null

    return {
      id: score.id,
      label: impactCriterionLabel(normalizedScoreId, score.name),
      description: score.description ?? null,
      icon: attributeConfig?.icon ?? null,
      // For subscores, relativeValue should contain relativ.value for radar/table display
      relativeValue: isEcoscore ? absoluteScoreValue : relativeScoreValue,
      // For ECOSCORE, value should be the absolute value; for subscores, use relative
      value: isEcoscore ? absoluteScoreValue : relativeScoreValue,
      participateInScores,
      participateInACV,
      attributeValue,
      attributeSourcing,
      attributeSuffix,
      absoluteValue: isEnergyClassScore
        ? (energyClassDisplay ?? score.absoluteValue ?? null)
        : (score.absoluteValue ?? null),
      absolute: score.absolute ?? null,
      coefficient: coefficients[normalizedScoreId] ?? null,
      percent: score.percent ?? null,
      ranking: score.ranking ?? null,
      letter: score.letter ?? null,
      on20: score.on20 ?? null,
      distribution,
      energyLetter:
        score.id === 'CLASSE_ENERGY' && score.letter ? score.letter : null,
      energyClassDisplay,
      energyClassImage,
      metadatas: score.metadatas ?? null,
      unit: attributeConfig?.unit ?? attributeConfig?.suffix ?? null,
      aggregates,
      userBetterIs: attributeConfig?.userBetterIs ?? null,
      impactBetterIs: attributeConfig?.impactBetterIs ?? null,
      scoring: attributeConfig?.scoring ?? null,
      importanceDescription: criterion?.utility ?? null,
      virtual: score.virtual ?? false,
      numericMapping: attributeConfig?.numericMapping ?? null,
      brandCriterion: resolveBrandCriterion(
        impactScoreV2.value,
        normalizedScoreId
      ),
    }
  })

  const notFilledScores: ScoreView[] = notFilledMatrixScores.value.map(
    ({ id, name }) => ({
      id,
      label: name,
      relativeValue: null,
      value: null,
      on20: null,
      coefficient: coefficients[id] ?? null,
      notFilled: true,
      brandCriterion: resolveBrandCriterion(impactScoreV2.value, id),
    })
  )

  return [...filledScores, ...notFilledScores]
})

const formatBrandModelLabel = (
  brand: string,
  model: string,
  fallback: string
): string => {
  const normalizedBrand = brand.trim()
  const normalizedModel = model.trim()
  if (normalizedBrand && normalizedModel) {
    return `${normalizedBrand} - ${normalizedModel}`
  }

  if (normalizedBrand) {
    return normalizedBrand
  }

  if (normalizedModel) {
    return normalizedModel
  }

  return fallback.trim()
}

const resolveReferenceFallbackName = (
  reference: ProductReferenceDto | null | undefined
): string => {
  if (!reference) {
    return ''
  }

  const bestName =
    typeof reference.bestName === 'string' ? reference.bestName.trim() : ''
  if (bestName.length) {
    return bestName
  }

  const slug =
    typeof reference.fullSlug === 'string' ? reference.fullSlug.trim() : ''
  if (slug.length) {
    const segments = slug.split('/').filter(segment => segment.trim().length)
    const lastSegment = segments[segments.length - 1]
    if (lastSegment?.length) {
      return lastSegment
    }
  }

  return ''
}

const findIndexedAttribute = (
  attributeId: string
): ProductIndexedAttributeDto | null => {
  const attributes = product.value?.attributes?.indexedAttributes ?? {}
  const normalizedId = attributeId.trim()
  const candidates = [
    normalizedId,
    normalizedId.toUpperCase(),
    normalizedId.toLowerCase(),
  ]

  for (const candidate of candidates) {
    const attribute = attributes[candidate]
    if (attribute) {
      return attribute
    }
  }

  return null
}

const resolveIndexedAttributeValue = (
  attribute?: ProductIndexedAttributeDto | null
): string | null => {
  if (!attribute) {
    return null
  }

  if (
    typeof attribute.value === 'string' &&
    attribute.value.trim().length > 0
  ) {
    return attribute.value
  }

  if (
    typeof attribute.numericValue === 'number' &&
    Number.isFinite(attribute.numericValue)
  ) {
    return String(attribute.numericValue)
  }

  return null
}

const findIndexedAttributeValue = (attributeId: string): string | null =>
  resolveIndexedAttributeValue(findIndexedAttribute(attributeId))

const extractAbsoluteScoreValue = (
  score: ProductScoreDto | null | undefined
): number | null => {
  if (
    typeof score?.absolute?.value === 'number' &&
    Number.isFinite(score.absolute.value)
  ) {
    return score.absolute.value
  }

  return resolveScoreNumericValue(score)?.value ?? null
}

const extractReferenceScoreValue = (
  reference: ProductReferenceDto | null | undefined,
  scoreId: string
): number | null => {
  if (!reference?.scores) {
    return null
  }

  const rawScores =
    (reference.scores as
      { scores?: Record<string, unknown> } | Record<string, unknown> | null) ??
    null
  if (!rawScores) {
    return null
  }

  const scoreContainer =
    'scores' in rawScores &&
    rawScores.scores &&
    typeof rawScores.scores === 'object'
      ? (rawScores.scores as Record<string, unknown>)
      : (rawScores as Record<string, unknown>)

  const normalizedId = scoreId.trim()
  const candidates = [
    normalizedId,
    normalizedId.toUpperCase(),
    normalizedId.toLowerCase(),
  ]

  for (const candidate of candidates) {
    if (!candidate) {
      continue
    }

    const entry = scoreContainer[candidate]
    if (entry && typeof entry === 'object') {
      const asScore = entry as ProductScoreDto
      const absoluteValue =
        typeof asScore?.absolute?.value === 'number' &&
        Number.isFinite(asScore.absolute.value)
          ? asScore.absolute.value
          : null
      const resolved = resolveScoreNumericValue(asScore)

      if (absoluteValue != null) {
        return absoluteValue
      }

      if (resolved) {
        return resolved.value
      }
    }
  }

  return null
}

type RadarSeriesKey = 'current' | 'best' | 'worst'

interface RadarSeriesEntry {
  key: RadarSeriesKey
  name: string
  values: Array<number | null>
  rawValues?: Array<number | null>
}

interface RadarDataset {
  axes: Array<{
    id: string
    name: string
    attributeValue: string | null
    min?: number
    max?: number
  }>
  series: RadarSeriesEntry[]
}

const ecoscoreScore = computed(() => resolveProductScoreById('ECOSCORE'))
const bestReferenceProduct = computed<ProductReferenceDto | null>(
  () => ecoscoreScore.value?.highestScore ?? null
)
const worstReferenceProduct = computed<ProductReferenceDto | null>(
  () => ecoscoreScore.value?.lowestScore ?? null
)

const radarData = computed<RadarDataset>(() => {
  const scores = selectedProductScores.value
  const filteredScores = scores.filter(
    score => score.id?.trim().toUpperCase() !== 'ECOSCORE'
  )

  const axesDetails = filteredScores
    .map(score => {
      const id = score.id?.trim()
      if (!id) {
        return null
      }

      const name = impactCriterionLabel(id, score.name)
      const productValue = extractAbsoluteScoreValue(score)

      if (!(
        typeof productValue === 'number' && Number.isFinite(productValue)
      )) {
        return null
      }

      const attributeValue = findIndexedAttributeValue(id)
      const abs = score.absolute
      const min = typeof abs?.min === 'number' ? abs.min : null
      const max = typeof abs?.max === 'number' ? abs.max : null

      return {
        id,
        name,
        productValue,
        attributeValue,
        bestValue: extractReferenceScoreValue(bestReferenceProduct.value, id),
        worstValue: extractReferenceScoreValue(worstReferenceProduct.value, id),
        min,
        max,
      }
    })
    .filter(
      (
        entry
      ): entry is {
        id: string
        name: string
        productValue: number
        attributeValue: string | null
        bestValue: number | null
        worstValue: number | null
        min: number | null
        max: number | null
      } => Boolean(entry)
    )

  if (!axesDetails.length) {
    return { axes: [], series: [] }
  }

  const axes = axesDetails.map(({ id, name, attributeValue }) => {
    return {
      id,
      name,
      attributeValue,
      min: 0,
      max: 100,
    }
  })
  const productValues = axesDetails.map(entry => entry.productValue)
  const bestValues = axesDetails.map(entry => entry.bestValue ?? null)
  const worstValues = axesDetails.map(entry => entry.worstValue ?? null)

  const transformValuesIfNeeded = (values: (number | null)[]) => {
    return axesDetails.map((axis, index) =>
      transformRadarValue(
        values[index] ?? null,
        {
          axisId: axis.id,
          productValue: axis.productValue,
          bestValue: axis.bestValue ?? null,
          worstValue: axis.worstValue ?? null,
          scaleMin: axis.min ?? undefined,
          scaleMax: axis.max ?? undefined,
        },
        attributeConfigMap.value
      )
    )
  }

  const productPlottedValues = transformValuesIfNeeded(productValues)
  const bestPlottedValues = transformValuesIfNeeded(bestValues)
  const worstPlottedValues = transformValuesIfNeeded(worstValues)

  const series: RadarSeriesEntry[] = []

  const productSeriesLabel = formatBrandModelLabel(
    productBrand.value,
    productModel.value,
    productTitle.value
  )

  if (
    productValues.some(
      value => typeof value === 'number' && Number.isFinite(value)
    )
  ) {
    series.push({
      key: 'current',
      name: productSeriesLabel,
      values: productPlottedValues,
      rawValues: productValues,
    })
  }

  const bestLabel = formatBrandModelLabel(
    typeof bestReferenceProduct.value?.brand === 'string'
      ? bestReferenceProduct.value.brand
      : '',
    typeof bestReferenceProduct.value?.model === 'string'
      ? bestReferenceProduct.value.model
      : '',
    resolveReferenceFallbackName(bestReferenceProduct.value)
  )

  if (
    bestValues.some(
      value => typeof value === 'number' && Number.isFinite(value)
    )
  ) {
    series.push({
      key: 'best',
      name: bestLabel,
      values: bestPlottedValues,
      rawValues: bestValues,
    })
  }

  const worstLabel = formatBrandModelLabel(
    typeof worstReferenceProduct.value?.brand === 'string'
      ? worstReferenceProduct.value.brand
      : '',
    typeof worstReferenceProduct.value?.model === 'string'
      ? worstReferenceProduct.value.model
      : '',
    resolveReferenceFallbackName(worstReferenceProduct.value)
  )

  if (
    worstValues.some(
      value => typeof value === 'number' && Number.isFinite(value)
    )
  ) {
    series.push({
      key: 'worst',
      name: worstLabel,
      values: worstPlottedValues,
      rawValues: worstValues,
    })
  }

  return {
    axes,
    series,
  }
})

const { data: commercialEventsData } = await useAsyncData<
  CommercialEvent[] | null
>(
  () => `commercial-events-${locale.value}`,
  async () => {
    try {
      // Keep the async-data cache key aligned with the domain/language-aware
      // server cache strategy (`Vary: Host, X-Forwarded-Host`).
      return await $fetch<CommercialEvent[]>('/api/commercial-events')
    } catch (eventError) {
      console.error('Failed to load commercial events', eventError)
      return []
    }
  },
  { server: true }
)

const commercialEvents = computed(() => commercialEventsData.value ?? [])

const showAdminSection = computed(() => isLoggedIn.value)
const showAttributesSection = computed(() => {
  const currentProduct = product.value
  if (!currentProduct) {
    return false
  }

  const identity = currentProduct.identity
  const hasIdentityStrings = Boolean(
    identity &&
    [identity.brand, identity.model, identity.bestName]
      .filter((value): value is string => typeof value === 'string')
      .some(value => value.trim().length > 0)
  )

  const hasCollectionValues = (input: unknown): boolean => {
    if (input instanceof Set) {
      return input.size > 0
    }

    if (Array.isArray(input)) {
      return input.length > 0
    }

    return false
  }

  const hasIdentityCollections =
    hasCollectionValues(identity?.akaBrands) ||
    hasCollectionValues(identity?.akaModels)

  const attributes = currentProduct.attributes
  const hasIndexed = Object.keys(attributes?.indexedAttributes ?? {}).length > 0
  const hasClassified = (attributes?.classifiedAttributes ?? []).some(group => {
    if (!group) {
      return false
    }

    return (
      (group.attributes?.length ?? 0) > 0 ||
      (group.features?.length ?? 0) > 0 ||
      (group.unFeatures?.length ?? 0) > 0
    )
  })

  return (
    hasIdentityStrings || hasIdentityCollections || hasIndexed || hasClassified
  )
})
const showAlternativesSection = computed(() =>
  Boolean(product.value && (categoryDetail.value?.id?.length ?? 0) > 0)
)
const hideHeroPricingPanel = computed(() => {
  if (categoryDetail.value) return false
  const offersCount = product.value?.offers?.offersCount ?? 0
  return offersCount === 0
})
const alternativesHydrated = ref(false)
const hasAlternatives = ref(true)

const showVigilanceSection = computed(() => {
  if (!product.value) return false

  // Check End of Life
  const onMarketEndDate = product.value.eprel?.onMarketEndDate
  if (onMarketEndDate) {
    const normalized = normalizeTimestamp(onMarketEndDate)
    if (normalized) {
      const date = new Date(normalized)
      if (!isNaN(date.getTime()) && date < new Date()) {
        return true
      }
    }
  }

  // Check Conflicts
  if (hasConflictingAttributes(product.value)) return true

  // Check Data Quality
  if (isDataQualityBelowCategoryAverage(product.value)) return true

  return false
})

const sectionIds = {
  hero: 'hero',
  impact: 'impact',
  price: 'prix',
  timeline: 'cycle-de-vie',
  alternatives: 'alternatives',
  attributes: 'caracteristiques',
  vigilance: 'vigilance',
  docs: 'documentation',
  sources: 'sources',
  adminPanel: 'admin-panel',
  adminJson: 'admin-json',
  adminDatasources: 'admin-datasources',
  adminRawApi: 'admin-raw-api',
} as const

const subSectionIds = {
  priceOffers: 'offers-list',
  priceHistory: 'price-history',
  attributesMain: 'attributes-main',
  attributesTimeline: 'attributes-timeline',
  attributesDetails: 'attributes-details',
} as const

type NavigableSection = {
  id: string
  label: string
  icon: string
  subsections?: Array<{ id: string; label: string; icon?: string }>
}
type ConditionalSection = NavigableSection & { condition: boolean }
type AdminNavigableSection = NavigableSection & {
  href?: string
  target?: string
}

const impactSubsections = computed(() => {
  if (!impactScores.value.length) {
    return []
  }

  const { groups, divers } = buildImpactScoreGroups(impactScores.value, t)
  const entries = groups.map(group => ({
    id: buildImpactAggregateAnchorId(group.id),
    label: group.label,
  }))

  if (divers) {
    entries.push({
      id: buildImpactAggregateAnchorId(divers.id),
      label: divers.label,
    })
  }

  return entries
})

const attributesSubsections = computed(() => {
  const entries: Array<{ id: string; label: string }> = [
    {
      id: subSectionIds.attributesMain,
      label: t('product.navigation.submenus.attributes.summary'),
    },
  ]

  entries.push({
    id: subSectionIds.attributesDetails,
    label: t('product.navigation.submenus.attributes.details'),
  })

  return entries
})

const shouldShowAlternativesNavigation = computed(
  () =>
    showAlternativesSection.value &&
    (!alternativesHydrated.value || hasAlternatives.value)
)

const primarySectionDefinitions = computed<ConditionalSection[]>(() => [
  {
    id: sectionIds.hero,
    label: t('product.navigation.overview'),
    icon: mdiInformationOutline,
    condition: true,
  },
  {
    id: sectionIds.impact,
    label: t('product.navigation.impact'),
    icon: mdiLeaf,
    condition: impactScores.value.length > 0,
    subsections: impactSubsections.value,
  },
  {
    id: sectionIds.price,
    label: t('product.navigation.price'),
    icon: mdiCurrencyEur,
    condition: !!product.value?.offers,
    subsections: [
      {
        id: subSectionIds.priceOffers,
        label: t('product.navigation.submenus.price.bestOffers'),
      },
      {
        id: subSectionIds.priceHistory,
        label: t('product.navigation.submenus.price.history'),
      },
      ...(product.value?.timeline
        ? [
            {
              id: sectionIds.timeline,
              label: t('product.navigation.timeline'),
            },
          ]
        : []),
    ],
  },

  {
    id: sectionIds.alternatives,
    label: t('product.navigation.alternatives'),
    icon: mdiCompareHorizontal,
    condition: shouldShowAlternativesNavigation.value,
  },
  {
    id: sectionIds.vigilance,
    label: t('product.vigilance.title'),
    icon: mdiAlertCircleOutline,
    condition: showVigilanceSection.value,
  },
  {
    id: sectionIds.attributes,
    label: t('product.navigation.attributes'),
    icon: mdiFormatListBulleted,
    condition: showAttributesSection.value,
    subsections: attributesSubsections.value,
  },
  {
    id: sectionIds.docs,
    label: t('product.navigation.docs'),
    icon: mdiFileDocumentOutline,
    condition: (product.value?.resources?.pdfs?.length ?? 0) > 0,
  },
])

const primarySections = computed<NavigableSection[]>(() =>
  primarySectionDefinitions.value
    .filter(section => section.condition)
    .map(({ condition: _condition, ...rest }) => rest)
)

const adminApiPayloadUrl = computed(() => {
  const gtinValue = product.value?.gtin ?? gtin
  return gtinValue
    ? `https://api.nudger.fr/product/?gtin=${gtinValue}`
    : 'https://api.nudger.fr/product/'
})

const adminSections = computed<AdminNavigableSection[]>(() => {
  if (!showAdminSection.value) {
    return []
  }

  return [
    {
      id: sectionIds.attributes,
      label: t('product.navigation.attributes'),
      icon: mdiFormatListBulleted,
    },
    {
      id: sectionIds.adminDatasources,
      label: t('product.navigation.adminPanel.items.datasources'),
      icon: mdiDatabaseOutline,
    },
    {
      id: sectionIds.adminJson,
      label: t('product.navigation.adminPanel.items.productJson'),
      icon: mdiCodeJson,
    },
    {
      id: sectionIds.adminRawApi,
      label: t('product.navigation.adminPanel.items.rawApi'),
      icon: mdiOpenInNew,
      href: adminApiPayloadUrl.value,
      target: '_blank',
    },
  ]
})

const adminScrollSections = computed<NavigableSection[]>(() =>
  adminSections.value.filter(section => !section.href)
)

const sections = computed<NavigableSection[]>(() => [
  ...primarySections.value,
  ...adminScrollSections.value,
])

const navigableSections = computed(() => primarySections.value)
const adminNavigableSections = computed(() => adminSections.value)

const bestOfferLink = useBestOfferLink(product)

const activeSection = ref<string>(sectionIds.hero)

const observer = ref<IntersectionObserver | null>(null)
const revealObserver = ref<IntersectionObserver | null>(null)
const visibleSectionRatios = new Map<string, number>()
const revealedSections = new Set<string>()
const MIN_SECTION_RATIO = 0.6

// All product sections render eagerly (server-side) so the page has its final
// height at first paint. Deferring whole sections behind a scroll observer made
// each grow from a fixed placeholder to its real height on reveal, cascading large
// layout shifts down to the footer (CWV: CLS). Section data — including the impact
// aggregations — is server-rendered, so nothing needs on-demand rendering. The
// observers set up below only drive active-section highlighting and the reveal
// animation.

const refreshActiveSection = () => {
  if (!visibleSectionRatios.size) {
    activeSection.value = sections.value[0]?.id ?? sectionIds.hero
    return
  }

  const sorted = [...visibleSectionRatios.entries()].sort((a, b) => b[1] - a[1])
  const [nextActive] =
    sorted.find(([, ratio]) => ratio >= MIN_SECTION_RATIO) ?? sorted[0] ?? []

  if (nextActive) {
    activeSection.value = nextActive
  }
}

const observeSections = () => {
  if (!import.meta.client) {
    return
  }

  observer.value?.disconnect()
  revealObserver.value?.disconnect()
  visibleSectionRatios.clear()
  refreshActiveSection()

  observer.value = new IntersectionObserver(
    entries => {
      entries.forEach(entry => {
        const ratio = entry.intersectionRatio
        if (ratio > 0) {
          visibleSectionRatios.set(entry.target.id, ratio)
        } else {
          visibleSectionRatios.delete(entry.target.id)
        }
      })

      refreshActiveSection()
    },
    {
      rootMargin: '-15% 0px -35% 0px',
      threshold: Array.from({ length: 11 }, (_, index) => index / 10),
    }
  )

  revealObserver.value = new IntersectionObserver(
    entries => {
      entries.forEach(entry => {
        if (entry.isIntersecting && !revealedSections.has(entry.target.id)) {
          revealedSections.add(entry.target.id)
          entry.target.classList.add('product-page__section--revealed')
          revealObserver.value?.unobserve(entry.target)
        }
      })
    },
    { threshold: 0.05 }
  )

  nextTick(() => {
    sections.value.forEach(section => {
      const element = document.getElementById(section.id)
      if (element) {
        observer.value?.observe(element)
        if (!revealedSections.has(section.id)) {
          revealObserver.value?.observe(element)
        }
      }
    })
  })
}

onMounted(() => {
  observeSections()
})

watch(
  sections,
  () => {
    observeSections()
  },
  { flush: 'post' }
)

onBeforeUnmount(() => {
  observer.value?.disconnect()
  revealObserver.value?.disconnect()
  visibleSectionRatios.clear()
  revealedSections.clear()
})

const expandedScoreId = ref<string | null>(null)

const impactAnchorToScoreIdMap = computed(() => {
  const map = new Map<string, string>()
  const { groups, divers } = buildImpactScoreGroups(impactScores.value, t)

  groups.forEach(group => {
    map.set(buildImpactAggregateAnchorId(group.id), group.id)
  })

  if (divers) {
    map.set(buildImpactAggregateAnchorId(divers.id), divers.id)
  }

  return map
})

const scrollToSection = async (sectionId: string) => {
  if (!import.meta.client) {
    return
  }

  let targetId = sectionId
  const scoreId = impactAnchorToScoreIdMap.value.get(sectionId)

  if (scoreId) {
    expandedScoreId.value = scoreId
    await nextTick()
    if (document.getElementById(sectionId)) {
      targetId = sectionId
    } else {
      targetId = sectionIds.impact
    }
  }

  const element = document.getElementById(targetId)
  if (!element) {
    return
  }

  activeSection.value = targetId

  // Site header + sticky section bar + breathing room.
  const offset = SITE_HEADER_HEIGHT + 68
  const top = element.getBoundingClientRect().top + window.scrollY - offset
  window.scrollTo({ top, behavior: 'smooth' })
}

const errorMessage = computed(() => {
  if (error.value) {
    if (error.value instanceof Error) {
      return error.value.message
    }

    return String(error.value)
  }

  if (productLoadError.value) {
    return productLoadError.value.message
  }

  return null
})

const impactScoreValue = computed(() => {
  if (!product.value) {
    return null
  }
  return resolvePrimaryImpactScore(product.value)
})

const impactScoreOutOf20 = computed(() => {
  const score = impactScoreValue.value

  if (typeof score !== 'number') {
    return null
  }

  return Number(score.toFixed(1))
})

const impactScoreMin = computed(() => {
  const absolute = product.value?.scores?.scores?.ECOSCORE?.absolute
  return typeof absolute?.min === 'number' ? absolute.min : 0
})

const impactScoreMax = computed(() => {
  const absolute = product.value?.scores?.scores?.ECOSCORE?.absolute
  return typeof absolute?.max === 'number' ? absolute.max : 20
})

const siteName = computed(() => String(t('siteIdentity.siteName')))

const jsonLdBreadcrumbs = computed<ProductHeroBreadcrumb[]>(() => {
  const crumbs = [...productBreadcrumbs.value]
  const productName = productTitle.value.trim()

  if (!crumbs.length) {
    crumbs.push({
      title: t('navigation.home'),
      link: '/',
    })
  }

  const hasProduct = crumbs.some(
    crumb => crumb.title.trim().toLowerCase() === productName.toLowerCase()
  )

  if (productName.length && !hasProduct) {
    crumbs.push({
      title: productName,
      link: canonicalPath.value,
    })
  }

  // Sanitize links (remove hashes/queries)
  const sanitized = crumbs.map(crumb => ({
    ...crumb,
    link: crumb.link?.split('#')[0]?.split('?')[0],
  }))

  // Once hash-based filters (e.g. the brand crumb's brand-filtered category
  // URL) are stripped, some entries can end up pointing at the same URL as an
  // earlier crumb (e.g. category). Schema.org BreadcrumbList items must not
  // share an `item` URL, so drop later duplicates.
  const seenLinks = new Set<string>()
  return sanitized.filter(crumb => {
    if (!crumb.link) {
      return true
    }
    if (seenLinks.has(crumb.link)) {
      return false
    }
    seenLinks.add(crumb.link)
    return true
  })
})

const jsonLdImageUrls = computed(() => {
  const resources = product.value?.resources
  const images = resources?.images ?? []
  const urls = [
    resources?.coverImagePath ?? undefined,
    resources?.externalCover ?? undefined,
    product.value?.base?.coverImagePath ?? undefined,
    ...images
      .map(image => image?.url ?? image?.originalUrl ?? undefined)
      .filter(Boolean),
  ]

  return urls.filter(Boolean) as string[]
})

const productJsonLdGraph = computed(() => {
  if (!product.value) {
    return null
  }

  return buildProductJsonLdGraph({
    product: product.value,
    productTitle: productJsonLdName.value,
    canonicalUrl: canonicalUrl.value,
    locale: locale.value,
    breadcrumbs: jsonLdBreadcrumbs.value,
    site: {
      url: (runtimeConfig.public.siteUrl as string) ?? requestURL.origin,
      name: siteName.value,
    },
    category: verticalTitle.value,
    imageUrls: jsonLdImageUrls.value,
    impactScore: impactScoreOutOf20.value,
    // Nudger's own generated summary: the Product description falls back to
    // it only when the product has no meta description, as
    // productMetaDescription does (one text, never both joined, GOU-4776).
    punchline: fallbackSeoMetaDescription.value,
    labels: {
      impactScore: String(t('product.schema.properties.impactScore')),
      repairabilityIndex: String(
        t('product.schema.properties.repairabilityIndex')
      ),
      sparePartsAvailability: String(
        t('product.schema.properties.sparePartsAvailability')
      ),
      softwareUpdates: String(t('product.schema.properties.softwareUpdates')),
      warranty: String(t('product.schema.properties.warranty')),
      screenSize: String(t('product.schema.properties.screenSize')),
      displayTechnology: String(
        t('product.schema.properties.displayTechnology')
      ),
      resolution: String(t('product.schema.properties.resolution')),
      frequency: String(t('product.schema.properties.frequency')),
      hdmiPorts: String(t('product.schema.properties.hdmiPorts')),
      usbPorts: String(t('product.schema.properties.usbPorts')),
      wifi: String(t('product.schema.properties.wifi')),
      wifiStandards: String(t('product.schema.properties.wifiStandards')),
      bluetooth: String(t('product.schema.properties.bluetooth')),
      bluetoothVersion: String(t('product.schema.properties.bluetoothVersion')),
      operatingSystem: String(t('product.schema.properties.operatingSystem')),
      releaseYear: String(t('product.schema.properties.releaseYear')),
      color: String(t('product.schema.properties.color')),
      energySdr: String(t('product.schema.properties.energySdr')),
      energyHdr: String(t('product.schema.properties.energyHdr')),
    },
  })
})

const metaVariables = computed(() => ({
  productName: productMetaTitle.value,
  brandModel: brandModelTitle.value,
  score: impactScoreOutOf20.value ?? '',
  verticalTitle: normalizedVerticalTitle.value,
}))

// Titles use the properly-cased vertical name (e.g. "Climatiseurs MIDEA…"),
// while descriptions read better with the lowercase mid-sentence form
// ("… dans la catégorie climatiseurs").
const titleMetaVariables = computed(() => ({
  ...metaVariables.value,
  verticalTitle: verticalTitle.value,
}))

const seoMetaBase = computed(() =>
  buildProductMeta({
    productName: productMetaTitle.value,
    brandModel: brandModelTitle.value,
    score: impactScoreOutOf20.value,
    verticalTitle: normalizedVerticalTitle.value,
    maxTitleLength: 60,
    maxDescriptionLength: 160,
    titleTemplates: {
      withImpactFull: String(
        t(
          categoryDetail.value
            ? 'product.meta.serp.title.withImpact.fullVertical'
            : 'product.meta.serp.title.withImpact.full',
          titleMetaVariables.value
        )
      ),
      withImpactCompact: String(
        t(
          'product.meta.serp.title.withImpact.compact',
          titleMetaVariables.value
        )
      ),
      withImpactMinimal: String(
        t(
          'product.meta.serp.title.withImpact.minimal',
          titleMetaVariables.value
        )
      ),
      withoutImpactFull: String(
        t(
          !categoryDetail.value
            ? 'product.meta.serp.title.noCategory.full'
            : 'product.meta.serp.title.withoutImpact.fullVertical',
          titleMetaVariables.value
        )
      ),
      withoutImpactCompact: String(
        t(
          !categoryDetail.value
            ? 'product.meta.serp.title.noCategory.compact'
            : 'product.meta.serp.title.withoutImpact.compact',
          titleMetaVariables.value
        )
      ),
      withoutImpactMinimal: String(
        t(
          !categoryDetail.value
            ? 'product.meta.serp.title.noCategory.minimal'
            : 'product.meta.serp.title.withoutImpact.minimal',
          titleMetaVariables.value
        )
      ),
    },
    descriptionTemplates: {
      withImpact: String(
        t('product.meta.serp.description.withImpact', metaVariables.value)
      ),
      withImpactNoBrand: String(
        t(
          'product.meta.serp.description.withImpactNoBrand',
          metaVariables.value
        )
      ),
      withImpactVertical: String(
        t(
          'product.meta.serp.description.withImpactVertical',
          metaVariables.value
        )
      ),
      withImpactVerticalNoBrand: String(
        t(
          'product.meta.serp.description.withImpactVerticalNoBrand',
          metaVariables.value
        )
      ),
      withoutImpact: String(
        t('product.meta.serp.description.withoutImpact', metaVariables.value)
      ),
      withoutImpactNoBrand: String(
        t(
          'product.meta.serp.description.withoutImpactNoBrand',
          metaVariables.value
        )
      ),
      withoutImpactVertical: String(
        t(
          'product.meta.serp.description.withoutImpactVertical',
          metaVariables.value
        )
      ),
      withoutImpactVerticalNoBrand: String(
        t(
          'product.meta.serp.description.withoutImpactVerticalNoBrand',
          metaVariables.value
        )
      ),
    },
  })
)

const socialMetaBase = computed(() =>
  buildProductMeta({
    productName: productMetaTitle.value,
    brandModel: brandModelTitle.value,
    score: impactScoreOutOf20.value,
    verticalTitle: normalizedVerticalTitle.value,
    maxTitleLength: 70,
    maxDescriptionLength: 180,
    titleTemplates: {
      withImpactFull: String(
        t('product.meta.social.title.withImpact.full', metaVariables.value)
      ),
      withImpactCompact: String(
        t('product.meta.social.title.withImpact.compact', metaVariables.value)
      ),
      withImpactMinimal: String(
        t('product.meta.social.title.withImpact.minimal', metaVariables.value)
      ),
      withoutImpactFull: String(
        t(
          !categoryDetail.value
            ? 'product.meta.social.title.noCategory.full'
            : 'product.meta.social.title.withoutImpact.full',
          metaVariables.value
        )
      ),
      withoutImpactCompact: String(
        t(
          !categoryDetail.value
            ? 'product.meta.social.title.noCategory.compact'
            : 'product.meta.social.title.withoutImpact.compact',
          metaVariables.value
        )
      ),
      withoutImpactMinimal: String(
        t(
          !categoryDetail.value
            ? 'product.meta.social.title.noCategory.minimal'
            : 'product.meta.social.title.withoutImpact.minimal',
          metaVariables.value
        )
      ),
    },
    descriptionTemplates: {
      withImpact: String(
        t('product.meta.social.description.withImpact', metaVariables.value)
      ),
      // Social copy never mentions {brandModel}, so the "NoBrand" variants
      // are identical to their base counterparts.
      withImpactNoBrand: String(
        t('product.meta.social.description.withImpact', metaVariables.value)
      ),
      withImpactVertical: String(
        t(
          'product.meta.social.description.withImpactVertical',
          metaVariables.value
        )
      ),
      withImpactVerticalNoBrand: String(
        t(
          'product.meta.social.description.withImpactVertical',
          metaVariables.value
        )
      ),
      withoutImpact: String(
        t('product.meta.social.description.withoutImpact', metaVariables.value)
      ),
      withoutImpactNoBrand: String(
        t('product.meta.social.description.withoutImpact', metaVariables.value)
      ),
      withoutImpactVertical: String(
        t(
          'product.meta.social.description.withoutImpactVertical',
          metaVariables.value
        )
      ),
      withoutImpactVerticalNoBrand: String(
        t(
          'product.meta.social.description.withoutImpactVertical',
          metaVariables.value
        )
      ),
    },
  })
)

const fallbackSeoMetaTitle = computed(() => seoMetaBase.value.title)
const fallbackSeoMetaDescription = computed(() => seoMetaBase.value.description)

const fallbackSocialMetaTitle = computed(() => socialMetaBase.value.title)
const fallbackSocialMetaDescription = computed(
  () => socialMetaBase.value.description
)

const productSeoMeta = computed(() => ({
  title: product.value?.names?.metaTitle?.trim() || fallbackSeoMetaTitle.value,
  description: productMetaDescription.value,
  ogTitle:
    product.value?.names?.ogTitle?.trim() || fallbackSocialMetaTitle.value,
  ogDescription:
    product.value?.names?.ogDescription?.trim() ||
    fallbackSocialMetaDescription.value,
}))

useSeoMeta({
  title: () => productSeoMeta.value.title,
  description: () => productSeoMeta.value.description,
  ogTitle: () => productSeoMeta.value.ogTitle,
  ogDescription: () => productSeoMeta.value.ogDescription,
  ogUrl: () => seoCanonicalUrl.value,
  // @ts-expect-error `product` is a valid Open Graph type (product pages) that
  // the unhead `ogType` union does not list.
  ogType: 'product',
  ogImage: () => ogImageUrl.value,
  ogImageAlt: () => ogImageAlt.value,
  ogImageWidth: () => ogImageDimensions.value.width,
  ogImageHeight: () => ogImageDimensions.value.height,
})

useHead(() => ({
  meta: productRobotsContent.value
    ? [{ name: 'robots', content: productRobotsContent.value }]
    : [],
}))

useHead(() => ({
  link: [{ rel: 'canonical', href: seoCanonicalUrl.value }],
}))

useHead(() => {
  const scripts = [] as { type: string; key: string; innerHTML: string }[]

  if (productJsonLdGraph.value) {
    scripts.push({
      key: 'product-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(productJsonLdGraph.value),
    })
  }

  return {
    script: scripts,
  }
})
</script>

<style scoped>
.product-page {
  position: relative;
  padding-block: 2rem;
}

.product-page__container {
  max-width: none;
  margin-inline: auto;
  padding-inline: clamp(1rem, 5vw, 6rem);
}

.product-page__layout {
  display: block;
}

.product-page__content {
  display: flex;
  flex-direction: column;
  gap: 3rem;
  max-width: 1280px;
  margin-inline: auto;
  min-width: 0;
}

/* Sticky under the site header; rounded since it stays within the content. */
.product-page__section-bar {
  border-radius: 12px;
  border-inline: 1px solid rgba(var(--v-theme-on-surface), 0.1);
}

.product-page__skeleton-hero-grid {
  display: grid;
  grid-template-columns: 2fr 1fr;
  gap: 2.75rem;
}

@media (max-width: 960px) {
  .product-page__skeleton-hero-grid {
    grid-template-columns: 1fr;
    gap: 1.5rem;
  }
}

.product-page__section {
  scroll-margin-top: 132px; /* Site header + sticky section bar */
}

@media (prefers-reduced-motion: no-preference) {
  .product-page__section--revealed {
    animation: sectionReveal 0.45s cubic-bezier(0.22, 1, 0.36, 1) both;
  }
}

@keyframes sectionReveal {
  from {
    opacity: 0;
    transform: translateY(18px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.product-page__skeleton-nav {
  height: 300px;
}

.product-page__skeleton-hero {
  height: 420px;
}

.product-page__skeleton-section {
  height: 200px;
}

.product-page__hero {
  position: relative;
}

.product-page__hero :deep(.product-hero__background) {
  display: none;
}

.product-page__hero-corner {
  position: absolute;
  top: -1.75rem; /* Adjust based on panel padding */
  left: -1.75rem; /* Adjust based on panel padding */
  width: 100px;
  height: 100px;
}

.product-page__hero-corner-content {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
  padding: 0.5rem 0.6rem;
  text-align: center;
  transform: rotate(-12deg);
}

.product-page__hero-corner-value {
  font-size: 1.8rem;
  font-weight: 700;
  line-height: 0.9;
  color: rgb(var(--v-theme-text-neutral-strong));
}

.product-page__hero-corner-label {
  font-size: 0.7rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: rgba(var(--v-theme-text-neutral-secondary), 0.9);
  opacity: 0.8;
  margin-top: 0.1rem;
}

.product-page__hero-corner-fallback {
  font-size: 0.7rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: rgba(var(--v-theme-text-neutral-secondary), 0.9);
  text-align: center;
  line-height: 1.1;
}

/* Room for the mobile buy bar, fixed at the bottom below 960px. */
@media (max-width: 959px) {
  .product-page {
    padding-bottom: 5.5rem;
  }
}

.product-page__fab {
  position: fixed;
  right: 1.5rem;
  bottom: 1.5rem;
  z-index: 24;
}

.product-page__fab-label {
  font-weight: 600;
  margin-inline-start: 0.5rem;
}

@media (max-width: 960px) {
  .product-page__fab {
    right: 1rem;
    bottom: 1rem;
  }
}

@media (max-width: 768px) {
  .product-page {
    padding-top: 1rem;
  }

  .product-page__content {
    gap: 2rem;
  }

  .product-page__section {
    scroll-margin-top: 124px;
  }
}

.product-page__unrated {
  display: flex;
  flex-direction: column;
  gap: 1.5rem;
  padding: 2rem;
  border-radius: 26px;
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-surface-primary-100), 0.95),
    rgba(var(--v-theme-surface-glass-strong), 0.9)
  );
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.12);
  align-items: center;
  justify-content: center;
  text-align: center;
  margin-bottom: 2rem;
}

.product-page__unrated-content {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.5rem;
  padding: 1rem;
}

.product-page__unrated-title {
  font-size: 1.5rem;
  font-weight: 700;
  margin: 0;
}

.product-page__unrated-desc {
  font-size: 1rem;
  color: rgba(var(--v-theme-text-neutral-secondary), 0.9);
  margin: 0;
}

.product-page__unrated-cta {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.6rem 1.1rem;
  border-radius: 999px;
  text-decoration: none;
  font-weight: 600;
  font-size: 0.95rem;
  color: rgb(var(--v-theme-primary));
  background: rgba(var(--v-theme-surface-default), 0.9);
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.12);
  transition: all 0.2s ease;
  margin-top: 1rem;
}

.product-page__unrated-cta:hover,
.product-page__unrated-cta:focus-visible {
  transform: translateY(-2px);
  background: rgba(var(--v-theme-surface-default), 1);
  box-shadow: 0 16px 32px rgba(15, 23, 42, 0.18);
}

@media (prefers-reduced-motion: reduce) {
  .product-page__section--revealed {
    animation: none;
  }
}
</style>
