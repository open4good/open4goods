<template>
  <article class="product-alternatives">
    <ProductSectionHeader :title="heading.title" :subtitle="heading.subtitle" />

    <div v-if="filterDefinitions.length" class="product-alternatives__filters">
      <div class="product-alternatives__chips">
        <v-tooltip
          v-for="filter in filterDefinitions"
          :key="filter.key"
          :text="filter.tooltip"
          location="top"
        >
          <template #activator="{ props: tooltipProps }">
            <button
              type="button"
              class="product-alternatives__chip"
              :class="{
                'product-alternatives__chip--active': isFilterActive(
                  filter.key
                ),
                'product-alternatives__chip--disabled': filter.disabled,
              }"
              v-bind="tooltipProps"
              :aria-pressed="isFilterActive(filter.key)"
              :disabled="filter.disabled"
              @click="toggleFilter(filter.key)"
            >
              <v-icon
                v-if="isFilterActive(filter.key)"
                :icon="mdiCheck"
                size="small"
                class="mr-2"
              />
              <span>{{ filter.label }}</span>
            </button>
          </template>
        </v-tooltip>
      </div>
    </div>

    <div class="product-alternatives__content">
      <v-skeleton-loader
        v-if="loading && !alternatives.length"
        type="image, article"
        class="product-alternatives__skeleton"
      />
      <template v-else>
        <div
          v-if="alternatives.length"
          class="product-alternatives__grid"
          :class="{
            'product-alternatives__grid--four': alternatives.length === 4,
          }"
        >
          <CategoryProductCardGrid
            :products="alternatives"
            :popular-attributes="normalizedPopularAttributes"
            size="medium"
            variant="compact-tile"
            :priority-count="0"
          />
        </div>
        <div
          v-else-if="errorMessage"
          class="product-alternatives__empty product-alternatives__empty--error"
        >
          <p>{{ errorMessage }}</p>
          <v-btn color="action-secondary" variant="text" @click="retryFetch">
            {{ t('product.impact.alternatives.retry') }}
          </v-btn>
        </div>
        <div v-else class="product-alternatives__empty-card">
          <v-icon
            :icon="mdiEmoticonHappyOutline"
            size="56"
            class="product-alternatives__empty-icon"
            aria-hidden="true"
          />
          <p class="product-alternatives__empty-message">
            {{ t('product.impact.alternatives.bestProduct') }}
          </p>
        </div>
      </template>
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import { FetchError } from 'ofetch'
import { mdiCheck, mdiEmoticonHappyOutline } from '@mdi/js'
import type {
  AttributeConfigDto,
  Filter,
  ProductCardDto,
  ProductDto,
  ProductCardSearchResponseDto,
} from '~~/shared/api-client'
import type { ProductCardsPayload } from '~~/shared/types/product-cards'
import CategoryProductCardGrid from '~/components/category/products/CategoryProductCardGrid.vue'
import { resolveAttributeRawValueByKey } from '~/utils/_product-attributes'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import { formatPrice } from '~/utils/_product-pricing'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'

const props = defineProps({
  product: {
    type: Object as PropType<ProductDto | null>,
    default: null,
  },
  verticalId: {
    type: String,
    default: '',
  },
  popularAttributes: {
    type: Array as PropType<AttributeConfigDto[]>,
    default: () => [],
  },
  maxResults: {
    type: Number,
    default: 6,
  },
  subtitleParams: {
    type: Object as PropType<Record<string, string> | undefined>,
    default: undefined,
  },
})

const emit = defineEmits<{
  alternativesUpdated: [{ hasAlternatives: boolean; hydrated: boolean }]
}>()

const { t, n } = useI18n()
// CSRF-aware client of this request (plugins/csrf-fetch.ts).
const { $fetch: csrfFetch } = useNuxtApp()

const hasInteracted = ref(false)
const activeFilterKeys = ref<Set<string>>(new Set())

const normalizedPopularAttributes = computed(
  () => props.popularAttributes ?? []
)

const resolveScoreNumericValue = (
  score:
    | { relativ?: { value?: number | null } | null; value?: number | null }
    | null
    | undefined
): number | null => {
  const relative = score?.relativ?.value
  if (typeof relative === 'number' && Number.isFinite(relative)) {
    return relative
  }

  const absolute = score?.value
  if (typeof absolute === 'number' && Number.isFinite(absolute)) {
    return absolute
  }

  return null
}

const resolveScoreAbsoluteValue = (
  score:
    | { relativ?: { value?: number | null } | null; value?: number | null }
    | null
    | undefined
): number | null => {
  const absolute = score?.value
  if (typeof absolute === 'number' && Number.isFinite(absolute)) {
    return absolute
  }

  const relative = score?.relativ?.value
  if (typeof relative === 'number' && Number.isFinite(relative)) {
    return relative
  }

  return null
}

const ecoscoreValue = computed<number | null>(() => {
  const ecoscoreScore = resolveScoreNumericValue(
    props.product?.scores?.ecoscore ?? null
  )
  if (ecoscoreScore != null) {
    return ecoscoreScore
  }

  const mapValue = resolveScoreNumericValue(
    props.product?.scores?.scores?.ECOSCORE
  )
  if (mapValue != null) {
    return mapValue
  }

  const base = props.product?.base?.ecoscoreValue
  if (typeof base === 'number' && Number.isFinite(base)) {
    return base
  }

  return null
})

const ecoscoreAbsoluteValue = computed<number | null>(() => {
  const ecoscoreScore = resolveScoreAbsoluteValue(
    props.product?.scores?.ecoscore ?? null
  )
  if (ecoscoreScore != null) {
    return ecoscoreScore
  }

  const mapValue = resolveScoreAbsoluteValue(
    props.product?.scores?.scores?.ECOSCORE
  )
  if (mapValue != null) {
    return mapValue
  }

  const base = props.product?.base?.ecoscoreValue
  if (typeof base === 'number' && Number.isFinite(base)) {
    return base
  }

  return null
})

// Price reference: the best new offer of the product (GOU-3462). The best
// price may be a used offer, far below the new one: filtering on it would
// mostly relax the price filter. Without a new offer there is no price chip.
const priceValue = computed<number | null>(() => {
  const price = props.product?.offers?.bestNewOffer?.price
  return typeof price === 'number' && Number.isFinite(price) && price > 0
    ? price
    : null
})

const priceCurrency = computed(
  () => props.product?.offers?.bestNewOffer?.currency ?? null
)

const toNumeric = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value
  }

  if (typeof value === 'string') {
    const parsed = Number.parseFloat(value)
    return Number.isFinite(parsed) ? parsed : null
  }

  return null
}

const toTerm = (value: unknown): string | null => {
  if (value == null) {
    return null
  }

  if (Array.isArray(value)) {
    const firstMeaningful = value.find(entry => entry != null)
    return toTerm(firstMeaningful)
  }

  if (typeof value === 'boolean') {
    return value ? 'true' : 'false'
  }

  if (typeof value === 'number' && Number.isFinite(value)) {
    return `${value}`
  }

  if (typeof value === 'string') {
    const trimmed = value.trim()
    return trimmed.length ? trimmed : null
  }

  return null
}

const resolveAttributeMapping = (
  key: string,
  config: AttributeConfigDto | undefined
): string | null => {
  if (!props.product) {
    return null
  }

  const indexed = props.product.attributes?.indexedAttributes?.[key]
  if (indexed) {
    if (
      config?.filteringType === 'NUMERIC' ||
      typeof indexed.numericValue === 'number'
    ) {
      return `attributes.indexed.${key}.numericValue`
    }

    if (config?.filteringType === 'BOOLEAN') {
      return `attributes.indexed.${key}.booleanValue`
    }

    return `attributes.indexed.${key}.value`
  }

  if (props.product.attributes?.referentialAttributes?.[key] != null) {
    return `attributes.referentialAttributes.${key}`
  }

  if (config?.filteringType === 'NUMERIC') {
    return `attributes.indexed.${key}.numericValue`
  }

  if (config?.filteringType === 'BOOLEAN') {
    return `attributes.indexed.${key}.booleanValue`
  }

  return `attributes.indexed.${key}.value`
}

type AlternativeFilterDefinition = {
  key: string
  label: string
  tooltip: string
  defaultSelected: boolean
  disabled: boolean
  resolveClause: () => Filter | null
}

const ecoscoreFilterDefinition = computed<AlternativeFilterDefinition | null>(
  () => {
    if (ecoscoreValue.value == null || ecoscoreAbsoluteValue.value == null) {
      return null
    }

    const value = ecoscoreValue.value
    const absoluteValue = ecoscoreAbsoluteValue.value
    return {
      key: 'ecoscore',
      label: t('product.impact.alternatives.filters.ecoscore'),
      tooltip: t('product.impact.alternatives.tooltips.ecoscore', {
        value: n(value, { maximumFractionDigits: 1, minimumFractionDigits: 0 }),
      }),
      defaultSelected: true,
      disabled: false,
      resolveClause: () => ({
        field: ECOSCORE_RELATIVE_FIELD,
        operator: 'range',
        min: absoluteValue,
      }),
    }
  }
)

const priceFilterDefinition = computed<AlternativeFilterDefinition | null>(
  () => {
    if (priceValue.value == null) {
      return null
    }

    const value = priceValue.value
    return {
      key: 'price',
      label: t('product.impact.alternatives.filters.price'),
      tooltip:
        t('product.impact.alternatives.tooltips.price', {
          value: formatPrice(value, n, priceCurrency.value ?? undefined),
        }) ?? '',
      defaultSelected: true,
      disabled: false,
      resolveClause: () => ({
        field: 'price.minPrice.price',
        operator: 'range',
        max: value,
      }),
    }
  }
)

const attributeFilterDefinitions = computed<AlternativeFilterDefinition[]>(
  () => {
    if (!props.product) {
      return []
    }

    return normalizedPopularAttributes.value.reduce<
      AlternativeFilterDefinition[]
    >((accumulator, config) => {
      const key = config.key?.trim()
      if (!key) {
        return accumulator
      }

      const mapping = resolveAttributeMapping(key, config)
      if (!mapping) {
        return accumulator
      }

      const rawValue = resolveAttributeRawValueByKey(
        props.product as ProductDto,
        key
      )
      if (rawValue == null) {
        return accumulator
      }

      const betterRule = config.impactBetterIs ?? null
      const readableLabel = config.name ?? key

      if (betterRule) {
        const numericValue = toNumeric(rawValue)
        if (numericValue == null) {
          return accumulator
        }

        const prefersGreater = betterRule === 'GREATER'
        // const symbol = prefersGreater ? '↑' : '↓'

        accumulator.push({
          key: `attribute:${key}`,
          label: prefersGreater
            ? t('product.impact.alternatives.filters.attributeGreater', {
                label: readableLabel,
              })
            : t('product.impact.alternatives.filters.attributeLower', {
                label: readableLabel,
              }),
          tooltip: prefersGreater
            ? t('product.impact.alternatives.tooltips.attributeBetter', {
                label: readableLabel,
              })
            : t('product.impact.alternatives.tooltips.attributeLower', {
                label: readableLabel,
              }),
          defaultSelected: true,
          disabled: false,
          resolveClause: () => ({
            field: mapping,
            operator: 'range',
            ...(prefersGreater ? { min: numericValue } : { max: numericValue }),
          }),
        })

        return accumulator
      }

      const term = toTerm(rawValue)
      if (!term) {
        return accumulator
      }

      accumulator.push({
        key: `attribute:${key}`,
        label: t('product.impact.alternatives.filters.attributeEqual', {
          label: readableLabel,
        }),
        tooltip: t('product.impact.alternatives.tooltips.attributeEqual', {
          label: readableLabel,
        }),
        defaultSelected: false,
        disabled: false,
        resolveClause: () => ({
          field: mapping,
          operator: 'term',
          terms: [term],
        }),
      })

      return accumulator
    }, [])
  }
)

const filterDefinitions = computed<AlternativeFilterDefinition[]>(() => {
  const definitions: AlternativeFilterDefinition[] = []

  if (priceFilterDefinition.value) {
    definitions.push(priceFilterDefinition.value)
  }

  if (ecoscoreFilterDefinition.value) {
    definitions.push(ecoscoreFilterDefinition.value)
  }

  definitions.push(...attributeFilterDefinitions.value)

  return definitions
})

const filterDefinitionMap = computed(
  () =>
    new Map(
      filterDefinitions.value.map(definition => [definition.key, definition])
    )
)

// Chips show the filter set actually applied: after an automatic relaxation
// this is smaller than the default selection, until the user clicks a chip.
const displayedFilterKeys = computed<Set<string>>(() => {
  if (hasInteracted.value) {
    return activeFilterKeys.value
  }
  const applied = alternativesData.value?.appliedKeys
  return applied ? new Set(applied) : activeFilterKeys.value
})

const isFilterActive = (key: string) => displayedFilterKeys.value.has(key)

// The heading describes the filters actually applied: once the price (or the
// ImpactScore) filter is relaxed, the section no longer claims "cheaper" (or
// "better rated") for products that may not be (GOU-3462).
const heading = computed(() => {
  const keys = displayedFilterKeys.value
  const cheaper = keys.has('price')
  const better = keys.has('ecoscore')
  if (cheaper && better) {
    return {
      title: t('product.impact.alternatives.title'),
      subtitle: t(
        'product.impact.alternatives.subtitle',
        props.subtitleParams ?? {}
      ),
    }
  }
  const variant = better ? 'better' : cheaper ? 'cheaper' : 'category'
  return {
    title: t(`product.impact.alternatives.titles.${variant}`),
    subtitle: t(`product.impact.alternatives.subtitles.${variant}`),
  }
})

const toggleFilter = (key: string) => {
  const definition = filterDefinitionMap.value.get(key)
  if (!definition || definition.disabled) {
    return
  }

  const base = new Set(displayedFilterKeys.value)
  hasInteracted.value = true
  const next = base
  if (next.has(key)) {
    next.delete(key)
  } else {
    next.add(key)
  }
  activeFilterKeys.value = next
}

const activeClauses = computed<Filter[]>(() => {
  return Array.from(activeFilterKeys.value)
    .map(key => filterDefinitionMap.value.get(key))
    .filter(
      (definition): definition is AlternativeFilterDefinition =>
        definition != null && !definition.disabled
    )
    .map(definition => definition.resolveClause())
    .filter((clause): clause is Filter => clause != null)
})

const canSearch = computed(
  () => Boolean(props.product?.gtin) && props.verticalId.trim().length > 0
)

const syncActiveFilters = (preserveSelection: boolean) => {
  const previous = new Set(activeFilterKeys.value)
  const next = new Set<string>()

  filterDefinitions.value.forEach(definition => {
    if (definition.disabled) {
      return
    }

    if (preserveSelection) {
      if (previous.has(definition.key)) {
        next.add(definition.key)
      }
      return
    }

    if (definition.defaultSelected) {
      next.add(definition.key)
    }
  })

  activeFilterKeys.value = next
}

const resolveFetchErrorStatus = (error: unknown): number | null => {
  if (error instanceof FetchError) {
    return error.statusCode ?? error.response?.status ?? null
  }

  return null
}

const resolveFetchErrorMessage = (error: unknown): string | null => {
  const status = resolveFetchErrorStatus(error)
  if (status !== null && status < 500) {
    return null
  }

  return t('product.impact.alternatives.error')
}

watch(
  () => props.product?.gtin ?? null,
  () => {
    hasInteracted.value = false
    syncActiveFilters(false)
  },
  { immediate: true }
)

watch(
  filterDefinitions,
  () => {
    syncActiveFilters(hasInteracted.value)
  },
  { immediate: true }
)

type AlternativesResult = {
  products: ProductCardDto[]
  errorMessage: string | null
  // Filter keys of the request that produced `products` (null: not searched).
  appliedKeys: string[] | null
}

// Below this count, the default filters are relaxed (GOU-1215).
const MIN_ALTERNATIVES = 3
/** The only count with no even row, neither in 2, 3 nor 4 columns: 4 are shown (GOU-5109). */
const UNEVEN_COUNT = 5

const resolveClausesFor = (keys: string[]): Filter[] =>
  keys
    .map(key => filterDefinitionMap.value.get(key))
    .filter(
      (definition): definition is AlternativeFilterDefinition =>
        definition != null && !definition.disabled
    )
    .map(definition => definition.resolveClause())
    .filter((clause): clause is Filter => clause != null)

// Fixed relaxation order of the default filters: popular attributes first
// (all together), then the price, and the ecoscore last. Each step drops one
// more group; steps that change nothing are skipped.
const buildRelaxationSteps = (keys: string[]): string[][] => {
  const steps: string[][] = [keys]
  const dropGroups: Array<(key: string) => boolean> = [
    key => key.startsWith('attribute:'),
    key => key === 'price',
    key => key === 'ecoscore',
  ]
  let current = keys
  for (const isDropped of dropGroups) {
    const next = current.filter(key => !isDropped(key))
    if (next.length !== current.length) {
      steps.push(next)
      current = next
    }
  }
  return steps
}

const searchAlternatives = async (
  keys: string[],
  signal?: AbortSignal
): Promise<ProductCardDto[]> => {
  const clauses = resolveClausesFor(keys)
  const response = await csrfFetch<ProductCardSearchResponseDto>(
    '/api/products/cards',
    {
      method: 'POST',
      signal,
      body: {
        verticalId: props.verticalId,
        // One more: the product of the page may be in the results.
        pageSize: props.maxResults + 1,
        pageNumber: 0,
        sort: {
          sorts: [{ field: ECOSCORE_RELATIVE_FIELD, order: 'desc' }],
        },
        filters: clauses.length ? { filters: clauses } : undefined,
      } satisfies ProductCardsPayload,
    }
  )

  const pageData = Array.isArray(response.products?.data)
    ? response.products.data
    : []
  const products = pageData.filter(
    candidate => candidate.gtin !== props.product?.gtin
  )
  const shown = products.slice(0, props.maxResults)
  return shown.length === UNEVEN_COUNT ? shown.slice(0, -1) : shown
}

const logFetchError = (error: unknown) => {
  const status = resolveFetchErrorStatus(error)
  const data =
    error instanceof FetchError
      ? {
          statusMessage: error.data?.statusMessage,
          message: error.data?.message,
        }
      : null

  console.error('Failed to fetch product alternatives', {
    error,
    status,
    data,
    verticalId: props.verticalId,
    productGtin: props.product?.gtin ?? null,
  })
}

const fetchAlternatives = async (
  signal?: AbortSignal
): Promise<AlternativesResult> => {
  if (!canSearch.value) {
    return { products: [], errorMessage: null, appliedKeys: null }
  }

  const requestedKeys = Array.from(activeFilterKeys.value)
  // Once the user has clicked a chip, the selection is theirs: no relaxation.
  const steps = hasInteracted.value
    ? [requestedKeys]
    : buildRelaxationSteps(requestedKeys)

  let best: AlternativesResult = {
    products: [],
    errorMessage: null,
    appliedKeys: requestedKeys,
  }
  for (const keys of steps) {
    try {
      const products = await searchAlternatives(keys, signal)
      best = { products, errorMessage: null, appliedKeys: keys }
    } catch (error) {
      logFetchError(error)
      // A failed relaxation step keeps what an earlier step already found;
      // with nothing found yet, the error is shown rather than "no better
      // product", which would be an unverified claim.
      if (best.products.length > 0) {
        return best
      }
      return {
        products: [],
        errorMessage: resolveFetchErrorMessage(error),
        appliedKeys: null,
      }
    }
    if (best.products.length >= MIN_ALTERNATIVES) {
      break
    }
  }
  return best
}

// Fetched through useAsyncData so the default selection is rendered during
// SSR: the alternative product links must be crawlable (GOU-1181). The key
// follows the product and the active filters, so toggling a chip refetches.
const alternativesKey = computed(
  () =>
    `product-alternatives:${props.verticalId}:${props.product?.gtin ?? ''}:${JSON.stringify(activeClauses.value)}`
)

const {
  data: alternativesData,
  status: alternativesStatus,
  refresh: refreshAlternatives,
} = useAsyncData<AlternativesResult>(
  alternativesKey,
  (_nuxtApp, { signal }) => fetchAlternatives(signal),
  {
    server: true,
    default: () => ({ products: [], errorMessage: null, appliedKeys: null }),
    // Hydrated on scroll (ProductPage): reuse the server result (GOU-3778).
    getCachedData: getLazyHydrationCachedData,
  }
)

const alternatives = computed(() => alternativesData.value?.products ?? [])
const errorMessage = computed(
  () => alternativesData.value?.errorMessage ?? null
)
const loading = computed(() => alternativesStatus.value === 'pending')

const emitAlternativesState = () => {
  emit('alternativesUpdated', {
    hasAlternatives: alternatives.value.length > 0,
    hydrated: alternativesStatus.value === 'success',
  })
}

// Emitted once mounted only: the parent navigation must render the same
// markup on the server and during hydration.
onMounted(() => {
  emitAlternativesState()
  watch([alternatives, alternativesStatus], emitAlternativesState)
})

const retryFetch = () => {
  refreshAlternatives()
}
</script>

<style scoped>
.product-alternatives {
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  padding: 1.5rem;
  border-radius: 24px;
  min-height: 100%;
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-surface-glass), 0.95),
    rgba(var(--v-theme-surface-primary-080), 0.9)
  );
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.08);
}

.product-alternatives__filters {
  display: flex;
  flex-wrap: wrap;
}

.product-alternatives__chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.5rem;
}

.product-alternatives__chip {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0.6rem 1.1rem;
  border-radius: 999px;
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.18);
  background-color: transparent;
  color: rgb(var(--v-theme-text-primary));
  font-size: 0.95rem;
  font-weight: 600;
  transition:
    background-color 0.2s ease,
    color 0.2s ease,
    border-color 0.2s ease,
    box-shadow 0.2s ease;
}

.product-alternatives__chip:hover:not(:disabled),
.product-alternatives__chip:focus-visible:not(:disabled) {
  border-color: rgba(var(--v-theme-primary), 0.6);
  box-shadow: 0 4px 14px rgba(21, 46, 73, 0.12);
}

.product-alternatives__chip--active {
  background-color: rgba(var(--v-theme-surface-default), 0.5);
  border-color: rgba(var(--v-theme-primary), 0.8);
  color: rgb(var(--v-theme-action-secondary));
}

.product-alternatives__chip--disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.product-alternatives__content {
  min-height: 180px;
  display: flex;
  flex-direction: column;
}

.product-alternatives__grid {
  max-width: 100%;
  overflow: hidden;
}

/* Even rows on a wide screen: 3 columns, or 4 cards on a single row. Same column variable as
   Vuetify, whose layer it wins over (unlayered). */
@media (min-width: 1145px) {
  .product-alternatives__grid :deep(.category-product-card-col) {
    --v-col-size: 4;
  }

  .product-alternatives__grid--four :deep(.category-product-card-col) {
    --v-col-size: 3;
  }
}

.product-alternatives__skeleton {
  border-radius: 18px;
  overflow: hidden;
}

.product-alternatives__empty {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  align-items: flex-start;
  justify-content: center;
  color: rgba(var(--v-theme-text-secondary), 0.85);
  font-size: 0.95rem;
}

.product-alternatives__empty--error {
  color: rgb(var(--v-theme-state-error-text));
}

.product-alternatives__empty-card {
  display: flex;
  align-items: center;
  gap: 1rem;
  padding: 1.5rem;
  border-radius: 20px;
  background: rgba(var(--v-theme-surface-primary-080), 0.7);
  color: rgb(var(--v-theme-action-secondary));
  font-weight: 600;
  font-size: 1.05rem;
  justify-content: center;
  align-self: center;
  max-width: 520px;
}

.product-alternatives__empty-icon {
  color: rgba(var(--v-theme-action-secondary), 0.85);
}

.product-alternatives__empty-message {
  margin: 0;
  color: rgb(var(--v-theme-action-secondary));
}

@media (max-width: 960px) {
  .product-alternatives {
    padding: 1.25rem;
  }
}
</style>
