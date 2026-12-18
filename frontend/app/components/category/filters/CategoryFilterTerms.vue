<template>
  <div class="category-filter-terms">
    <div
      class="category-filter-terms__header"
      :class="{ 'category-filter-terms__header--v1': designV1Enabled }"
    >
      <p v-if="!hideTitle" class="category-filter-terms__title">
        {{ displayTitle }}
      </p>
      <p
        v-if="!hideTitle && field.mapping === COUNTRY_MAPPING"
        class="category-filter-terms__help text-body-small"
        data-test="filter-country-help"
      >
        {{ $t('category.filters.countryHelp') }}
      </p>
      <v-text-field
        v-if="showSearch"
        v-model="search"
        :label="$t('category.filters.searchOptions')"
        density="compact"
        variant="outlined"
        prepend-inner-icon="mdi-magnify"
        clearable
        hide-details
        class="category-filter-terms__search"
      />
    </div>

    <div
      ref="optionsContainer"
      class="category-filter-terms__options"
      role="listbox"
    >
      <v-checkbox
        v-for="option in filteredOptions"
        :key="option.key ?? '__missing__'"
        :label="formatOptionLabel(option.key)"
        :model-value="isSelected(option.key)"
        density="compact"
        hide-details
        color="action-secondary"
        :class="[
          'category-filter-terms__checkbox',
          {
            'category-filter-terms__checkbox--zero':
              option.count === 0 && !isSelected(option.key),
          },
        ]"
        @update:model-value="onCheckboxChange(option.key, $event)"
      >
        <template #append>
          <span class="category-filter-terms__count">{{ option.count }}</span>
        </template>
      </v-checkbox>

      <p v-if="!filteredOptions.length" class="category-filter-terms__empty">
        {{ $t('category.filters.noMatch') }}
      </p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useResizeObserver } from '@vueuse/core'
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  Filter,
} from '~~/shared/api-client'
import { resolveFilterFieldTitle } from '~/utils/_field-localization'
import { formatCountryLabel } from '~/utils/_country-format'
import {
  hasRenderableFacetLabel,
  normalizeFacetLabel,
} from '~~/shared/utils/facet-normalization'

const COUNTRY_MAPPING = 'gtinInfos.country'
const CONDITION_MAPPING = 'price.conditions'
const CONDITION_LABEL_KEYS: Record<string, string> = {
  NEW: 'category.filters.condition.new',
  OCCASION: 'category.filters.condition.used',
  USED: 'category.filters.condition.used',
}

const props = defineProps<{
  field: FieldMetadataDto
  aggregation?: AggregationResponseDto
  baselineAggregation?: AggregationResponseDto
  modelValue?: Filter | null
  hideTitle?: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [Filter | null] }>()

const { t, locale } = useI18n()
// DA v1 only (designV1Enabled): a modifier class instead of a `.v-theme--nudger-v1, .v-theme--dark-v1` rule,
// which every scoped block repeats with its attribute (CSS budget, GOU-3957).
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const displayTitle = computed(() => resolveFilterFieldTitle(props.field, t))

const search = ref('')
const localTerms = ref<string[]>(props.modelValue?.terms ?? [])
const optionsContainer = ref<HTMLElement | null>(null)
const hasScrollableOptions = ref(false)

watch(
  () => props.modelValue,
  next => {
    localTerms.value = next?.operator === 'term' ? [...(next.terms ?? [])] : []
  },
  { immediate: true }
)

const MISSING_TERM_KEY = '__missing__'

const toTermValue = (value: unknown): string | undefined => {
  if (value == null) {
    return undefined
  }

  return String(value)
}

const normalizeTermKey = (key?: string | null) => {
  if (!hasRenderableFacetLabel(key)) {
    return MISSING_TERM_KEY
  }

  return normalizeFacetLabel(key)
}

// Options merge the keys sharing a normalized label: one is checked when any of its terms is selected.
const isSelected = (key?: string) => {
  if (!hasRenderableFacetLabel(key)) {
    return false
  }
  const normalized = normalizeTermKey(key)
  return localTerms.value.some(term => normalizeTermKey(term) === normalized)
}

type TermOption = {
  key?: string
  count: number
}

const currentBuckets = computed(() => props.aggregation?.buckets ?? [])
const baselineBuckets = computed(() => props.baselineAggregation?.buckets ?? [])

// Labels of the value codes in the page language, by normalized key (ADR 0025, section 10)
const bucketLabels = computed(() => {
  const labels = new Map<string, string>()
  ;[...baselineBuckets.value, ...currentBuckets.value].forEach(bucket => {
    const key = toTermValue(bucket.key)
    const label = bucket.label?.trim()
    if (!label || bucket.missing || !hasRenderableFacetLabel(key)) {
      return
    }

    const normalized = normalizeTermKey(key)
    if (!labels.has(normalized)) {
      labels.set(normalized, label)
    }
  })
  return labels
})

const currentCounts = computed(() => {
  const map = new Map<string, number>()

  currentBuckets.value.forEach(bucket => {
    if (!hasRenderableFacetLabel(bucket.key)) {
      return
    }

    const key = normalizeTermKey(toTermValue(bucket.key))
    map.set(key, bucket.count ?? 0)
  })

  return map
})

const mergedOptions = computed<TermOption[]>(() => {
  const seen = new Set<string>()
  const options: TermOption[] = []

  const upsertOption = (key: string | undefined, count: number) => {
    const normalized = normalizeTermKey(key)

    if (seen.has(normalized)) {
      const index = options.findIndex(
        option => normalizeTermKey(option.key) === normalized
      )
      if (index !== -1) {
        options[index] = { key, count }
      }
      return
    }

    seen.add(normalized)
    options.push({ key, count })
  }

  baselineBuckets.value.forEach(bucket => {
    const key = toTermValue(bucket.key)
    if (!hasRenderableFacetLabel(key)) {
      return
    }

    const normalized = normalizeTermKey(key)
    const currentCount = currentCounts.value.get(normalized) ?? 0
    upsertOption(key, currentCount)
  })

  currentBuckets.value.forEach(bucket => {
    const key = toTermValue(bucket.key)
    if (!hasRenderableFacetLabel(key)) {
      return
    }

    const normalized = normalizeTermKey(key)
    const count = currentCounts.value.get(normalized) ?? bucket.count ?? 0
    upsertOption(key, count)
  })

  const selectedTerms = new Set(
    localTerms.value.filter(hasRenderableFacetLabel)
  )
  selectedTerms.forEach(term => {
    const normalized = normalizeTermKey(term)
    if (!seen.has(normalized)) {
      seen.add(normalized)
      const count = currentCounts.value.get(normalized) ?? 0
      options.push({ key: term, count })
    }
  })

  return options
})

const filteredOptions = computed(() => {
  const query = search.value.trim().toLowerCase()
  const normalizedQuery = normalizeFacetLabel(query)
  if (!normalizedQuery) {
    return mergedOptions.value
  }

  return mergedOptions.value.filter(
    option =>
      normalizeFacetLabel(option.key).includes(normalizedQuery) ||
      normalizeFacetLabel(
        bucketLabels.value.get(normalizeTermKey(option.key))
      ).includes(normalizedQuery)
  )
})

const updateScrollState = () => {
  const element = optionsContainer.value
  if (!element) {
    hasScrollableOptions.value = false
    return
  }

  hasScrollableOptions.value = element.scrollHeight - element.clientHeight > 1
}

const { stop: stopResizeObserver } = useResizeObserver(optionsContainer, () => {
  updateScrollState()
})

watch(
  () => [
    mergedOptions.value.length,
    filteredOptions.value.length,
    search.value,
  ],
  () => {
    nextTick(() => updateScrollState())
  },
  { immediate: true }
)

onMounted(() => {
  nextTick(() => updateScrollState())
})

onBeforeUnmount(() => {
  stopResizeObserver()
})

const showSearch = computed(
  () => hasScrollableOptions.value || search.value.trim().length > 0
)

const onCheckboxChange = (
  term: string | undefined,
  selected: boolean | null
) => {
  if (term === undefined || !hasRenderableFacetLabel(term)) {
    return
  }

  const next = new Set(localTerms.value)

  if (!selected) {
    // The option stands for every selected term with the same label (e.g. "Miele" and
    // "MIELE" from the brand page link): unchecking it clears them all.
    const normalized = normalizeTermKey(term)
    next.forEach(value => {
      if (normalizeTermKey(value) === normalized) {
        next.delete(value)
      }
    })
  } else {
    next.add(term.trim())
  }

  localTerms.value = Array.from(next)

  emit(
    'update:modelValue',
    localTerms.value.length
      ? {
          field: props.field.mapping,
          operator: 'term',
          terms: [...localTerms.value],
        }
      : null
  )
}

const formatOptionLabel = (key?: string) => {
  if (!key) {
    return t('category.filters.missingLabel')
  }

  const mapping = props.field.mapping

  const valueLabel = bucketLabels.value.get(normalizeTermKey(key))
  if (valueLabel) {
    return valueLabel
  }

  // Boolean attributes are indexed as a terms facet whose only value is TRUE.
  if (key === 'TRUE') {
    return t('category.filters.booleanTrue')
  }

  // Country codes (ISO alpha-2) are rendered as "🇫🇷 France" using built-in Intl APIs.
  if (mapping === COUNTRY_MAPPING) {
    return formatCountryLabel(key, locale.value)
  }

  // The mapping contains a dot, so a flat i18n key cannot be resolved: reuse the toggle labels.
  if (mapping === CONDITION_MAPPING && CONDITION_LABEL_KEYS[key]) {
    return t(CONDITION_LABEL_KEYS[key])
  }

  if (mapping) {
    const translationKey = `category.filters.options.${mapping}.${key}`
    const translated = t(translationKey)

    if (translated && translated !== translationKey) {
      return translated
    }
  }

  return key
}
</script>

<style scoped lang="sass">
.category-filter-terms
  display: flex
  flex-direction: column
  gap: var(--space-12)
  height: 100%

  &__header
    display: flex
    flex-direction: column
    gap: var(--space-8)

  &__search
    width: 100%
    min-width: 0

  &__title
    margin: 0
    font-size: 1rem
    font-weight: 600

  &__options
    max-height: 320px
    overflow-y: auto
    padding-right: var(--space-8)
    display: flex
    flex-direction: column
    gap: var(--space-4)

  &__checkbox--zero
    opacity: 0.6

  &__checkbox--zero.v-selection-control--dirty
    opacity: 1

  &__count
    font-size: 0.75rem
    color: rgb(var(--v-theme-text-secondary))
    margin-inline-start: var(--space-8)

  &__empty
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-secondary))
    margin: var(--space-8) 0

// DA v1 : libellé de v-field à l'opacité 0,6 de Vuetify (2,72:1) → text.tertiary opaque.
.category-filter-terms__header--v1 :deep(.v-field .v-label)
  opacity: 1
  color: rgb(var(--v-theme-text-tertiary))
</style>
