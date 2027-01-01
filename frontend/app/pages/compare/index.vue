<template>
  <div ref="pageRef" class="compare-page">
    <PageHeader
      :title="t('compare.title')"
      :eyebrow="t('compare.hero.eyebrow')"
      layout="single-column"
      container="lg"
      background="image"
      :meta="heroMeta"
      :meta-link="heroMetaLink"
    />

    <v-alert
      v-if="loadError"
      type="error"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
      tabindex="-1"
    >
      {{ loadError }}
    </v-alert>

    <v-alert
      v-else-if="invalidReason"
      type="warning"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
      tabindex="-1"
    >
      {{ invalidReason }}
    </v-alert>

    <v-alert
      v-else-if="hasMixedVerticals && !loading"
      type="warning"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
    >
      {{ t('compare.alerts.verticalMismatch') }}
    </v-alert>

    <v-container v-if="loading" fluid>
      <CompareProductsHeader loading />
    </v-container>

    <div v-else-if="!products.length" class="compare-page__empty">
      <v-icon
        icon="mdi-compare-horizontal"
        size="64"
        class="compare-page__empty-icon"
      />
      <h2 class="compare-page__empty-title">{{ t('compare.empty.title') }}</h2>
      <p class="compare-page__empty-text">
        {{ emptyDescription }}
      </p>
    </div>

    <v-container
      v-else-if="canDisplayComparison"
      fluid
      class="compare-page__content"
      :style="{ '--compare-columns': productCount }"
    >
      <CompareProductsHeader
        :entries="products"
        :criteria-sets-differ="criteriaSetsDiffer"
        :mixed-verticals="hasMixedVerticals"
        :criteria-label="criteriaCountLabel"
        :updated-label="provenanceUpdatedLabel"
        @remove="handleRemove"
      />

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.pricing') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in priceRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span class="sr-only"> {{ productName(product) }}, </span>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.ecological') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in ecologicalScoreRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span class="sr-only"> {{ productName(product) }}, </span>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="row in ecologicalAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span class="sr-only"> {{ productName(product) }}, </span>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.technical') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in popularAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span class="sr-only"> {{ productName(product) }}, </span>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="row in indexedAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span class="sr-only"> {{ productName(product) }}, </span>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="group in classifiedAttributeGroups"
            :key="group.name"
            class="compare-grid__group"
          >
            <h3 class="compare-grid__group-title">{{ group.name }}</h3>
            <div
              v-for="row in group.rows"
              :key="row.key"
              class="compare-grid__row"
              role="row"
            >
              <div class="compare-grid__feature" role="rowheader">
                <v-icon
                  :icon="row.icon"
                  size="20"
                  class="compare-grid__feature-icon"
                />
                <span class="compare-grid__feature-label">{{ row.label }}</span>
              </div>
              <div class="compare-grid__values" role="cell">
                <div
                  v-for="(product, index) in products"
                  :key="`${row.key}-${product.gtin}`"
                  :class="[
                    'compare-grid__value',
                    {
                      'compare-grid__value--highlight':
                        row.highlight.has(index),
                    },
                  ]"
                >
                  <span class="sr-only"> {{ productName(product) }}, </span>

                  <div class="compare-grid__value-content">
                    <span v-if="row.highlight.has(index)" class="sr-only">{{
                      t('compare.a11y.bestValue')
                    }}</span>
                    <div class="compare-grid__value-inner">
                      <v-icon
                        v-if="row.highlight.has(index)"
                        :icon="highlightIcon"
                        class="compare-grid__value-badge"
                        size="20"
                        aria-hidden="true"
                      />
                      <!-- eslint-disable vue/no-v-html -->
                      <p
                        v-if="hasMeaningfulCellValue(row.values[index])"
                        class="compare-grid__value-text"
                        v-html="row.values[index]"
                      />
                      <!-- eslint-enable vue/no-v-html -->
                      <p v-else class="compare-grid__value-text">
                        {{ t('compare.textual.empty') }}
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import CompareProductsHeader from '~/components/compare/CompareProductsHeader.vue'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import { formatAttributeText } from '~/utils/_number-formatting'
import { formatCriteriaCount, isImpactScoreV3 } from '~/utils/_impact-score-v3'
import {
  haveDifferentCriteriaSets,
  isImpactScoreNotRated,
  resolveCriteriaCount,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
import {
  createCompareService,
  type CompareProductEntry,
} from '~/services/compare/CompareService'
import { useProductCompareStore } from '~/stores/useProductCompareStore'
import {
  productName,
  resolveBestColumns,
  resolveBetterDirection,
  resolveFilledCriteria,
} from '~/utils/_compare-product'
import { buildCompareHash, parseCompareHash } from '~/utils/_compare-url'
import { formatOfferPrice, formatOffersCount } from '~/utils/_product-pricing'
import {
  formatAttributeValue,
  resolveAttributeRawValueByKey,
  resolveAttributeValueLabelByKey,
  type ResolvedProductAttribute,
} from '~/utils/_product-attributes'
import { resolveScoreNumericValue } from '~/utils/score-values'
import { usePluralizedTranslation } from '~/composables/usePluralizedTranslation'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import { isRefurbished } from '~~/shared/utils/offer-condition'
import type {
  AttributeConfigDto,
  ProductDto,
  ProductScoreDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'

interface AttributeRow {
  key: string
  icon: string
  label: string
  values: Array<string | null>
  highlight: Set<number>
  availability: boolean[]
}

interface ClassifiedGroup {
  name: string
  rows: AttributeRow[]
}

const service = createCompareService()
const compareStore = useProductCompareStore()

const { t, locale, n } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const router = useRouter()
const route = useRoute()
// const heroId = useId()

// Path only: the compared GTINs live in the query and must not mint one
// canonical per comparison.
const canonicalUrl = useCanonicalUrl(() =>
  resolveLocalizedRoutePath('compare', locale.value)
)

useHead(() => ({
  link: canonicalUrl.value
    ? [
        {
          rel: 'canonical',
          href: canonicalUrl.value,
        },
      ]
    : [],
}))

useSeoMeta({
  ogUrl: () => canonicalUrl.value || undefined,
})

definePageMeta({
  name: 'compare',
  ssr: false,
})

// The server and the hydration render the skeleton, the hash is only read once mounted.
const loading = ref(true)
const loadError = ref<string | null>(null)
const products = ref<CompareProductEntry[]>([])
// Configuration of each category compared, the one of the first product first.
const verticalConfigs = ref<VerticalConfigFullDto[]>([])
const verticalConfig = computed(() => verticalConfigs.value[0] ?? null)
const requestedGtins = ref<string[]>([])
const unresolvedProductsCount = ref(0)

const comparePath = computed(() =>
  resolveLocalizedRoutePath('compare', locale.value)
)

const productCount = computed(() => products.value.length)

const canDisplayComparison = computed(() => productCount.value >= 2)

const missingProductsCount = computed(() => {
  const missing = unresolvedProductsCount.value
  return missing > 0 ? missing : 0
})

const invalidReason = computed(() => {
  if (!requestedGtins.value.length || loading.value || loadError.value) {
    return null
  }

  if (missingProductsCount.value > 0) {
    return t(
      'compare.errors.incomplete',
      { count: missingProductsCount.value },
      missingProductsCount.value
    )
  }

  if (!canDisplayComparison.value) {
    return t('compare.errors.invalidNotEnoughProducts')
  }

  return null
})

const emptyDescription = computed(() => {
  if (!requestedGtins.value.length) {
    return t('compare.empty.description')
  }

  if (invalidReason.value) {
    return invalidReason.value
  }

  return t('compare.empty.description')
})

const compareSummary = computed(() => {
  if (!productCount.value) {
    return ''
  }

  return translatePlural(
    'category.products.compare.itemsCount',
    productCount.value,
    {
      count: productCount.value,
    }
  )
})

const rawVerticalTitle = computed(
  () => verticalConfig.value?.verticalHomeTitle?.trim() ?? ''
)

// Category in the meta line, as a link to its page. The line is kept while the products load.
const heroCategory = computed(() =>
  !loading.value && productCount.value && !hasMixedVerticals.value
    ? rawVerticalTitle.value
    : ''
)

const heroMetaLink = computed(() =>
  heroCategory.value && heroBackLink.value
    ? { label: heroCategory.value, to: heroBackLink.value }
    : undefined
)

const heroMeta = computed(() => {
  if (loading.value || !productCount.value) {
    return '\u00A0'
  }

  return [heroMetaLink.value ? '' : heroCategory.value, compareSummary.value]
    .filter(Boolean)
    .join(' · ')
})

const heroBackLink = computed(() => {
  const raw = verticalConfig.value?.verticalHomeUrl?.trim()
  if (!raw) {
    return null
  }

  if (/^https?:\/\//iu.test(raw)) {
    return raw
  }

  return raw.startsWith('/') ? raw : `/${raw}`
})

const highlightIcon = 'mdi-crown'

const hasMixedVerticals = computed(() =>
  service.hasMixedVerticals(products.value)
)

const productEntries = computed(() => products.value)

// V1 products have no V2 status: every helper below then returns nothing.
const impactStatusOf = (entry: { product: ProductDto }) =>
  resolveImpactScoreV2(entry.product.scores)

const isNotRated = (entry: { product: ProductDto }) =>
  isImpactScoreNotRated(impactStatusOf(entry))

const criteriaCountLabel = (
  entry: { product: ProductDto },
  short = false
): string | null => {
  // A not rated product already states its counter in its reason.
  if (isNotRated(entry)) return null
  const counts = resolveCriteriaCount(impactStatusOf(entry))
  if (!counts) return null
  return short
    ? t(
        'compare.header.criteriaShort',
        { count: counts.count, total: counts.total },
        counts.count
      )
    : formatCriteriaCount(impactStatusOf(entry), { t, locale: locale.value })
}

const criteriaSetsDiffer = computed(() => {
  const rated = productEntries.value.filter(entry => !isNotRated(entry))
  // Version 3 counts an unknown criterion: only a criterion that does not apply changes the base of a score.
  if (
    rated.length &&
    rated.every(entry => isImpactScoreV3(impactStatusOf(entry)))
  ) {
    const totals = rated.map(entry => impactStatusOf(entry)?.totalCriteriaCount)
    return new Set(totals).size > 1
  }
  // The matrix is the one of the first product: with several categories, only the counts are compared.
  const weights = hasMixedVerticals.value
    ? null
    : verticalConfig.value?.impactScoreConfig?.criteriasPonderation
  return haveDifferentCriteriaSets(
    rated.map(impactStatusOf),
    rated.map(entry => resolveFilledCriteria(entry.product.scores, weights))
  )
})

const attributeConfigs = computed(
  () => verticalConfig.value?.attributesConfig?.configs ?? []
)

// Label, unit and icon of the attributes of every category compared; the first category wins on a shared key.
const attributeConfigMap = computed(() => {
  const configs = verticalConfigs.value.flatMap(
    config => config.attributesConfig?.configs ?? []
  )
  return configs.reduce<Map<string, AttributeConfigDto>>((map, config) => {
    if (config?.key && !map.has(config.key)) {
      map.set(config.key, config)
    }
    return map
  }, new Map<string, AttributeConfigDto>())
})

const popularAttributeConfigs = computed(
  () => verticalConfig.value?.popularAttributes ?? []
)

const scoringAttributeConfigs = computed(() =>
  attributeConfigs.value.filter(config => config.asScore && config.key)
)

const normalizeNumericValue = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value
  }

  if (typeof value === 'boolean') {
    return value ? 1 : 0
  }

  if (typeof value === 'string') {
    const normalised = value.replace(/[^0-9,.-]/g, '').replace(',', '.')
    const parsed = Number.parseFloat(normalised)
    return Number.isFinite(parsed) ? parsed : null
  }

  return null
}

/**
 * Columns framed and crowned in a row whose scale or better direction belongs to a category: scores, attributes. None
 * across categories, where the direction would be the one of the first product, or a default, nor without direction
 * (`null`). `labels` are the displayed values.
 */
const computeCategoryHighlightSet = (
  values: Array<number | null>,
  labels: Array<string | null>,
  preference: 'higher' | 'lower' | null
): Set<number> =>
  !preference || hasMixedVerticals.value
    ? new Set()
    : resolveBestColumns(values, labels, preference)

const hasMeaningfulCellValue = (value: unknown): boolean => {
  if (value == null) {
    return false
  }

  if (Array.isArray(value)) {
    return value.some(entry => hasMeaningfulCellValue(entry))
  }

  if (typeof value === 'string') {
    return value.trim().length > 0
  }

  if (typeof value === 'number') {
    return Number.isFinite(value)
  }

  if (typeof value === 'boolean') {
    return true
  }

  return true
}

const hasEnoughAvailability = (availability: boolean[]): boolean => {
  const missing = availability.filter(value => !value).length
  return missing < 2
}

const filterSparseAttributeRows = (rows: AttributeRow[]): AttributeRow[] => {
  return rows.filter(row => hasEnoughAvailability(row.availability))
}

const resolveScoreValue = (
  score: ProductScoreDto | null | undefined
): { display: string | null; numeric: number | null } => {
  const resolved = resolveScoreNumericValue(score)

  if (resolved) {
    const formatOptions =
      resolved.source === 'percent'
        ? { maximumFractionDigits: 0 }
        : resolved.source === 'relative' || resolved.source === 'legacyRelative'
          ? { maximumFractionDigits: 2 }
          : { maximumFractionDigits: 1 }

    return {
      display: n(resolved.value, formatOptions),
      numeric: resolved.value,
    }
  }

  // Both are texts of the API, with a decimal point in every language.
  const text = score?.absoluteValue ?? score?.relativeValue

  return {
    display: text == null ? null : formatAttributeText(text, n),
    numeric: null,
  }
}

/**
 * Configuration of each category compared, loaded once each. The first one frames the page and must load; without
 * another one, its attributes only lose their unit.
 */
const loadVerticalConfigs = async (
  entries: CompareProductEntry[]
): Promise<VerticalConfigFullDto[]> => {
  const verticalIds = Array.from(
    new Set(entries.flatMap(entry => entry.verticalId || []))
  )
  const configs = await Promise.all(
    verticalIds.map(async (verticalId, index) => {
      try {
        return await service.loadVertical(verticalId)
      } catch (error) {
        if (index === 0) throw error
        console.warn(`Failed to load category ${verticalId}`, error)
        return null
      }
    })
  )
  return configs.filter(config => config !== null)
}

const syncHash = async (hash: string) => {
  loading.value = true
  loadError.value = null

  try {
    const parsedGtins = parseCompareHash(hash)
    requestedGtins.value = parsedGtins

    if (!parsedGtins.length) {
      products.value = []
      verticalConfigs.value = []
      compareStore.clear()
      loading.value = false
      return
    }

    const loadedProducts = await service.loadProducts(parsedGtins)
    unresolvedProductsCount.value = Math.max(
      parsedGtins.length - loadedProducts.length,
      0
    )
    const uniqueProducts = loadedProducts.filter((entry, index, entries) => {
      const uniqueId = String(entry.product.gtin ?? entry.gtin)
      return (
        entries.findIndex(candidate => {
          return String(candidate.product.gtin ?? candidate.gtin) === uniqueId
        }) === index
      )
    })
    products.value = uniqueProducts

    compareStore.clear()
    uniqueProducts.forEach(entry => {
      compareStore.addProduct(entry.product)
    })

    verticalConfigs.value = await loadVerticalConfigs(uniqueProducts)
  } catch (error) {
    console.error('Failed to load comparison', error)
    loadError.value = t('compare.errors.loadFailed')
    products.value = []
    verticalConfigs.value = []
    unresolvedProductsCount.value = 0
  } finally {
    loading.value = false
  }
}

const provenanceUpdatedLabel = (
  entry: CompareProductEntry,
  short = false
): string | null => {
  const updatedAt = entry.product.base?.lastChange
  if (typeof updatedAt !== 'number' || !Number.isFinite(updatedAt)) {
    return null
  }

  if (short) {
    const isThisYear =
      new Date(updatedAt).getFullYear() === new Date().getFullYear()
    return new Intl.DateTimeFormat(locale.value, {
      day: 'numeric',
      month: 'short',
      year: isThisYear ? undefined : 'numeric',
    }).format(updatedAt)
  }

  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(updatedAt)
}

onMounted(async () => {
  await syncHash(route.hash)
})

watch(
  () => route.hash,
  async next => {
    await syncHash(next)
    await restoreFocusAfterRemoval()
  }
)

const priceRows = computed<AttributeRow[]>(() => {
  const newPrices = productEntries.value.map(
    entry => entry.product.offers?.bestNewOffer?.price ?? null
  )
  const occasionPrices = productEntries.value.map(
    entry => entry.product.offers?.bestOccasionOffer?.price ?? null
  )
  const offersCounts = productEntries.value.map(
    entry => entry.product.offers?.offersCount ?? null
  )

  const newPriceLabels = productEntries.value.map(
    entry =>
      formatOfferPrice(
        entry.product.offers?.bestNewOffer,
        n,
        entry.product.offers?.bestPrice?.currency
      ) ??
      // The best price can be the one of a used offer, never shown as a new price.
      t('compare.header.noNewOffer')
  )
  const occasionPriceLabels = productEntries.value.map(entry => {
    const offer = entry.product.offers?.bestOccasionOffer
    const price = formatOfferPrice(
      offer,
      n,
      entry.product.offers?.bestPrice?.currency
    )
    return price && isRefurbished(offer?.condition)
      ? `${price} · ${t('product.price.condition.REFURBISHED')}`
      : price
  })
  const offersCountLabels = productEntries.value.map(entry =>
    formatOffersCount(entry.product, translatePlural)
  )

  const rows: AttributeRow[] = [
    {
      key: 'new-price',
      icon: 'mdi-currency-eur',
      label: t('compare.pricing.newPrice'),
      values: newPriceLabels,
      highlight: resolveBestColumns(newPrices, newPriceLabels, 'lower'),
      availability: newPrices.map(value => value != null),
    },
    {
      key: 'occasion-price',
      icon: 'mdi-rotate-orbit',
      label: t('compare.pricing.occasionPrice'),
      values: occasionPriceLabels,
      highlight: resolveBestColumns(
        occasionPrices,
        occasionPriceLabels,
        'lower'
      ),
      availability: occasionPrices.map(value => value != null),
    },
    {
      key: 'offers-count',
      icon: 'mdi-store-outline',
      label: t('compare.pricing.offersCount'),
      values: offersCountLabels,
      highlight: resolveBestColumns(offersCounts, offersCountLabels, 'higher'),
      availability: offersCounts.map(value => value != null),
    },
  ]

  return filterSparseAttributeRows(rows)
})

const ecologicalScoreRows = computed<AttributeRow[]>(() => {
  const ecoscoreData = productEntries.value.map(entry =>
    resolveScoreValue(entry.product.scores?.ecoscore ?? null)
  )
  const brandScoreData = productEntries.value.map(entry =>
    resolveScoreValue(
      entry.product.scores?.scores?.BRAND_SUSTAINABILITY ?? null
    )
  )
  const dataQualityData = productEntries.value.map(entry =>
    resolveScoreValue(entry.product.scores?.scores?.DATA_QUALITY ?? null)
  )

  const highlightOf = (data: ReturnType<typeof resolveScoreValue>[]) =>
    computeCategoryHighlightSet(
      data.map(entry => entry.numeric),
      data.map(entry => entry.display),
      'higher'
    )

  const rows: AttributeRow[] = [
    {
      key: 'ecoscore',
      icon: 'mdi-leaf',
      label: t('compare.ecological.ecoscore'),
      values: ecoscoreData.map(entry => entry.display),
      // Scores on different criteria do not compare.
      highlight: criteriaSetsDiffer.value
        ? new Set()
        : highlightOf(ecoscoreData),
      availability: ecoscoreData.map(entry => entry.display != null),
    },
    {
      key: 'brand-sustainability',
      icon: 'mdi-earth',
      label: t('compare.ecological.brandSustainability'),
      values: brandScoreData.map(entry => entry.display),
      highlight: highlightOf(brandScoreData),
      availability: brandScoreData.map(entry => entry.display != null),
    },
    {
      key: 'data-quality',
      icon: 'mdi-shield-check-outline',
      label: t('compare.ecological.dataQuality'),
      values: dataQualityData.map(entry => entry.display),
      highlight: highlightOf(dataQualityData),
      availability: dataQualityData.map(entry => entry.display != null),
    },
  ]

  return filterSparseAttributeRows(rows)
})

const resolveAttributeRow = (
  config: AttributeConfigDto | null,
  key: string,
  label?: string
): AttributeRow => {
  const icon = config?.icon ?? 'mdi-tune'
  const betterIs = resolveBetterDirection(key, config)

  const rawValues = productEntries.value.map(entry =>
    resolveAttributeRawValueByKey(entry.product, key)
  )
  const resolvedAttributes = productEntries.value.map<ResolvedProductAttribute>(
    (entry, index) => ({
      key,
      label: label ?? config?.name ?? key,
      rawValue: rawValues[index],
      unit: config?.unit,
      icon: config?.icon,
      suffix: config?.suffix ?? null,
      valueLabel: resolveAttributeValueLabelByKey(
        entry.product,
        key,
        rawValues[index]
      ),
    })
  )

  const formattedValues = resolvedAttributes.map(attribute =>
    formatAttributeValue(attribute, t, n, locale.value)
  )
  const numericValues = rawValues.map(raw => normalizeNumericValue(raw))
  const availability = rawValues.map(raw => hasMeaningfulCellValue(raw))

  return {
    key,
    icon,
    label: label ?? config?.name ?? key,
    values: formattedValues,
    highlight: computeCategoryHighlightSet(
      numericValues,
      formattedValues,
      betterIs
    ),
    availability,
  }
}

const ecologicalAttributeRows = computed<AttributeRow[]>(() => {
  const rows = scoringAttributeConfigs.value.map(config =>
    resolveAttributeRow(config, config.key ?? '', config.name)
  )

  return filterSparseAttributeRows(rows)
})

const popularAttributeRows = computed<AttributeRow[]>(() => {
  const rows = popularAttributeConfigs.value.map(config =>
    resolveAttributeRow(config, config.key ?? '', config.name)
  )

  return filterSparseAttributeRows(rows)
})

const indexedAttributeRows = computed<AttributeRow[]>(() => {
  const seenKeys = new Set<string>()
  const popularKeys = new Set(
    popularAttributeConfigs.value
      .map(config => config.key)
      .filter(Boolean) as string[]
  )

  // Name given by the product, for a key no loaded category describes.
  const indexedNames = new Map<string, string>()

  productEntries.value.forEach(entry => {
    const indexed = entry.product.attributes?.indexedAttributes ?? {}
    Object.entries(indexed).forEach(([key, attribute]) => {
      if (!popularKeys.has(key)) {
        seenKeys.add(key)
      }
      if (attribute.name) {
        indexedNames.set(key, attribute.name)
      }
    })
  })

  const configKeys = Array.from(attributeConfigMap.value.keys())
  const orderedKeys = Array.from(seenKeys).sort((a, b) => {
    const indexA = configKeys.indexOf(a)
    const indexB = configKeys.indexOf(b)

    if (indexA === -1 && indexB === -1) {
      return a.localeCompare(b)
    }

    if (indexA === -1) {
      return 1
    }

    if (indexB === -1) {
      return -1
    }

    return indexA - indexB
  })

  const rows = orderedKeys.map(key =>
    resolveAttributeRow(
      attributeConfigMap.value.get(key) ?? null,
      key,
      attributeConfigMap.value.get(key)?.name ?? indexedNames.get(key) ?? key
    )
  )

  return filterSparseAttributeRows(rows)
})

const classifiedAttributeGroups = computed<ClassifiedGroup[]>(() => {
  const groups = new Map<
    string,
    { name: string; rows: Map<string, AttributeRow> }
  >()

  productEntries.value.forEach((entry, index) => {
    const groupEntries = entry.product.attributes?.classifiedAttributes ?? []
    groupEntries.forEach(group => {
      const groupName =
        group.name ?? t('compare.sections.technicalGroupFallback')
      if (!groups.has(groupName)) {
        groups.set(groupName, { name: groupName, rows: new Map() })
      }

      const currentGroup = groups.get(groupName)!
      const attributes = group.attributes ?? []

      attributes.forEach(attribute => {
        const attributeName = attribute?.name ?? attribute?.value ?? '—'
        const key = `${groupName}:${attributeName}`
        if (!currentGroup.rows.has(key)) {
          const config =
            attributeConfigMap.value.get(attributeName ?? '') ?? null
          currentGroup.rows.set(key, {
            key,
            icon: config?.icon ?? 'mdi-tune',
            label: attributeName,
            values: Array<string | null>(productCount.value).fill(null),
            highlight: new Set(),
            availability: Array(productCount.value).fill(false),
          })
        }

        const row = currentGroup.rows.get(key)!
        const rawValue = attribute?.value ?? null
        const normalizedValue =
          typeof rawValue === 'string'
            ? rawValue.trim().length > 0
              ? rawValue.trim()
              : null
            : rawValue

        row.values[index] =
          normalizedValue == null ? null : String(normalizedValue)
        row.availability[index] = hasMeaningfulCellValue(normalizedValue)

        const numericValues = row.values.map(value =>
          normalizeNumericValue(value)
        )
        const preference = resolveBetterDirection(
          attributeName,
          attributeConfigMap.value.get(attributeName)
        )
        row.highlight = computeCategoryHighlightSet(
          numericValues,
          row.values,
          preference
        )
      })
    })
  })

  return Array.from(groups.values())
    .map(group => ({
      name: group.name,
      rows: filterSparseAttributeRows(Array.from(group.rows.values())),
    }))
    .filter(group => group.rows.length > 0)
})

const pageRef = ref<HTMLElement | null>(null)
// Column of the product just removed: "Retirer" leaves the page with it, and the focus with "Retirer".
const removedColumn = ref<number | null>(null)

/** Focus on the "Retirer" of the product that took the place, else on the alert that ends the comparison. */
const restoreFocusAfterRemoval = async () => {
  const column = removedColumn.value
  if (column === null || loading.value) return
  removedColumn.value = null
  await nextTick()
  const buttons = pageRef.value?.querySelectorAll<HTMLElement>(
    '[data-compare-remove]'
  )
  const target = buttons?.length
    ? buttons[Math.min(column, buttons.length - 1)]
    : pageRef.value?.querySelector<HTMLElement>('[role="alert"]')
  target?.focus({ preventScroll: true })
}

const handleRemove = (gtin: string) => {
  removedColumn.value = products.value.findIndex(entry => entry.gtin === gtin)
  compareStore.removeById(gtin)
  const remaining = requestedGtins.value.filter(value => value !== gtin)
  const hash = buildCompareHash(remaining)

  router.replace(hash ? `${comparePath.value}${hash}` : comparePath.value)
}
</script>

<style scoped lang="sass">
// Every state (skeleton, comparison, empty, error) fills the window: the footer never enters it nor leaves it.
.compare-page
  display: flex
  flex-direction: column
  min-height: 100vh
  padding-bottom: 3rem

  // Vuetify lets an alert grow (`flex: 1 1`): in this column, alone on the page, it would fill the window.
  > .v-alert
    flex: none
    margin: var(--space-16) var(--space-16) 0

.compare-page__content
  display: flex
  flex-direction: column
  gap: 2rem

.compare-page__empty
  display: flex
  flex-direction: column
  align-items: center
  text-align: center
  gap: 1rem
  padding-block: 4rem
  color: rgba(var(--v-theme-text-secondary), 0.85)

.compare-page__empty-icon
  color: rgb(var(--v-theme-text-accent))

.compare-page__empty-title
  font-size: 1.5rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-page__empty-text
  max-width: 480px

.compare-section
  display: flex
  flex-direction: column
  gap: 1.5rem

.compare-section__title
  font-size: clamp(1.5rem, 2.2vw, 2rem)
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-grid
  position: relative
  overflow-x: auto
  background: rgb(var(--v-theme-surface-glass))
  border-radius: 20px
  padding: 0 1.5rem 1.5rem
  display: flex
  flex-direction: column
  gap: 1rem

.compare-grid--compact
  padding-inline: 1rem

.compare-grid__row
  display: grid
  grid-template-columns: minmax(180px, 220px) repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem
  align-items: stretch

.compare-grid__group
  display: flex
  flex-direction: column
  gap: 0.75rem
  padding-top: 1rem
  border-top: 1px solid rgba(var(--v-theme-border-subtle), 0.4)

.compare-grid__group-title
  font-size: 1.1rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))
  margin: 0

.compare-grid__feature
  display: flex
  align-items: flex-start
  gap: 0.75rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-grid__feature-icon
  color: rgb(var(--v-theme-text-accent))

.compare-grid__values
  display: grid
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem

.compare-grid__value
  background: rgb(var(--v-theme-surface-page))
  border-radius: 16px
  padding: 1rem 1.25rem
  min-height: 100%
  display: flex
  flex-direction: column
  align-items: stretch
  justify-content: flex-start
  gap: 1rem

.compare-grid__value-content
  display: flex
  flex-direction: column
  align-items: center
  justify-content: center
  text-align: center
  gap: 0.75rem
  width: 100%

.compare-grid__value-inner
  display: inline-flex
  align-items: center
  justify-content: center
  gap: 0.5rem
  width: 100%

.compare-grid__value-badge
  color: rgb(var(--v-theme-text-accent))

.compare-grid__value--highlight
  border: 2px solid rgba(var(--v-theme-text-accent), 0.6)
  box-shadow: 0 0 0 2px rgba(var(--v-theme-text-accent), 0.2)

.compare-grid__value-text
  margin: 0
  color: rgb(var(--v-theme-text-secondary))

.compare-grid__values > .compare-grid__value
  min-height: 120px

.sr-only
  position: absolute
  width: 1px
  height: 1px
  padding: 0
  margin: -1px
  overflow: hidden
  clip: rect(0, 0, 0, 0)
  white-space: nowrap
  border: 0

// On a phone, the values of a row stand side by side, one column per product, under the header that names them.
@media (max-width: 960px)
  .compare-section
    gap: var(--space-12)

  .compare-section__title
    font-size: 1.25rem

  .compare-grid
    padding: var(--space-12) var(--space-8)
    gap: var(--space-12)

  .compare-grid__row
    grid-template-columns: 1fr
    gap: var(--space-4)

  .compare-grid__feature
    gap: var(--space-8)
    font-size: 0.875rem

  .compare-grid__values
    grid-template-columns: repeat(var(--compare-columns), minmax(0, 1fr))
    gap: var(--space-8)

  .compare-grid__values > .compare-grid__value
    justify-content: center
    min-height: 0
    padding: var(--space-8)
    border-radius: var(--radius-control, 8px)

  .compare-grid__value-content
    align-items: flex-start
    text-align: left

  .compare-grid__value-inner
    justify-content: flex-start

  .compare-grid__value-text
    font-size: 0.875rem
    line-height: 1.35

  // The rows share the columns of their section, never narrower than their longest word: no value is cut, and a section
  // that no longer fits scrolls sideways under its labels, not the page.
  @supports (grid-template-columns: subgrid)
    .compare-grid
      display: grid
      grid-template-columns: repeat(var(--compare-columns), minmax(min-content, 1fr))
      column-gap: var(--space-8)

    .compare-grid__group,
    .compare-grid__row,
    .compare-grid__values
      display: grid
      grid-column: 1 / -1
      grid-template-columns: subgrid

    .compare-grid__feature,
    .compare-grid__group-title
      position: sticky
      left: 0
      grid-column: 1 / -1
      justify-self: start

// The crown above the value leaves it the width of the column.
@media (max-width: 599px)
  .compare-grid__value-inner
    flex-direction: column
    align-items: flex-start
    gap: 2px
</style>
