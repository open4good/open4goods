<template>
  <div
    v-if="hasVerdict"
    class="product-verdict-panel w-100 pa-4 rounded-lg my-4"
  >
    <div
      class="d-flex flex-column flex-sm-row justify-space-between align-center mb-3"
    >
      <div
        class="product-verdict-panel__header d-flex align-center mb-3 mb-sm-0"
      >
        <v-icon :icon="mdiScaleBalance" class="mr-2 text-primary" size="22" />
        <h2 class="product-verdict-panel__title">
          {{ t('product.verdict.title') }}
        </h2>
      </div>
    </div>

    <div
      class="product-verdict-panel__chips d-flex flex-wrap gap-4 justify-center justify-sm-start"
    >
      <!-- Environmental Impact Chip -->
      <ProductVerdictDimensionChip
        v-if="impactVerdict"
        :icon="impactVerdict.icon"
        :color="impactVerdict.color"
        :title="t('product.verdict.dimensions.impact')"
        :value="impactValueLabel"
        :tooltip="impactTooltip"
        @click="$emit('navigate', 'impact')"
      />

      <!-- Price Position Chip -->
      <ProductVerdictDimensionChip
        v-if="priceVerdict"
        :icon="priceVerdict.icon"
        :color="priceVerdict.color"
        :title="t('product.verdict.dimensions.price')"
        :value="priceValueLabel"
        :tooltip="priceTooltip"
        @click="$emit('navigate', 'price')"
      />

      <!-- Data Reliability Chip -->
      <ProductVerdictDimensionChip
        v-if="reliabilityVerdict"
        :icon="reliabilityVerdict.icon"
        :color="reliabilityVerdict.color"
        :title="t('product.verdict.dimensions.reliability')"
        :value="reliabilityValueLabel"
        :tooltip="reliabilityTooltip"
        @click="$emit('navigate', 'reliability')"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from '#imports'
import { mdiScaleBalance } from '@mdi/js'
import type { ProductDto } from '~~/shared/api-client'
import { useProductVerdict } from '../../composables/useProductVerdict'
import {
  resolveCriteriaCount,
  resolveImpactScoreV2,
} from '../../utils/_impact-score-v2'
import { formatPrice } from '../../utils/_product-pricing'
import ProductVerdictDimensionChip from './ProductVerdictDimensionChip.vue'

const props = defineProps<{
  product: ProductDto
}>()

defineEmits<{
  (e: 'navigate', section: 'impact' | 'price' | 'reliability'): void
}>()

const { t, n } = useI18n()
const { impactVerdict, priceVerdict, reliabilityVerdict, hasVerdict } =
  useProductVerdict(computed(() => props.product))

// Impact label & tooltip helper
const impactValueLabel = computed(() => {
  if (!impactVerdict.value || impactVerdict.value.score === null) {
    return t(impactVerdict.value?.labelKey ?? 'product.verdict.levels.unrated')
  }
  return t(impactVerdict.value.labelKey)
})

const impactTooltip = computed(() => {
  if (!impactVerdict.value || impactVerdict.value.score === null) {
    return t(impactVerdict.value?.labelKey ?? 'product.verdict.levels.unrated')
  }
  const score = n(impactVerdict.value.score, { maximumFractionDigits: 1 })
  return `${score}/${impactVerdict.value.scoreOutOf} - ${t(impactVerdict.value.labelKey)}`
})

// Price label & tooltip helper
const priceValueLabel = computed(() => {
  if (!priceVerdict.value || priceVerdict.value.deviationPercent === null) {
    return t('product.verdict.priceLevels.insufficient')
  }

  const dev = priceVerdict.value.deviationPercent
  const devStr = dev > 0 ? `+${dev}%` : `${dev}%`
  return `${devStr} ${t('product.verdict.vsMedian')}`
})

const priceTooltip = computed(() => {
  if (!priceVerdict.value || priceVerdict.value.currentPrice === null) {
    return t('product.verdict.priceLevels.insufficient')
  }

  // Same formatter as the prices of the page ("1 280,53 €").
  const currency = props.product.offers?.bestPrice?.currency || 'EUR'
  const current = formatPrice(priceVerdict.value.currentPrice, n, currency)
  if (
    priceVerdict.value.deviationPercent === null ||
    priceVerdict.value.medianPrice === null
  ) {
    return current
  }

  const median = formatPrice(priceVerdict.value.medianPrice, n, currency)
  const key = `product.verdict.priceLevels.${priceVerdict.value.level}`
  return `${t(key)} (${current} vs ${median} ${t('product.verdict.vsMedian')})`
})

// Reliability label & tooltip helper
const reliabilityValueLabel = computed(() => {
  if (!reliabilityVerdict.value || reliabilityVerdict.value.score === null) {
    return t('product.verdict.reliabilityLevels.insufficient')
  }
  return t(reliabilityVerdict.value.labelKey)
})

const reliabilityTooltip = computed(() => {
  if (!reliabilityVerdict.value || reliabilityVerdict.value.score === null) {
    return t('product.verdict.reliabilityLevels.insufficient')
  }
  const base = `${reliabilityVerdict.value.score}/${reliabilityVerdict.value.scoreOutOf} - ${t(reliabilityVerdict.value.labelKey)}`
  // V2: the same "x criteria out of y" counter as the Impact Score, so the two
  // never contradict each other. The level itself stays on DATA_QUALITY.
  const counts = resolveCriteriaCount(
    resolveImpactScoreV2(props.product.scores)
  )
  if (!counts) return base
  return t('components.impactScore.v2.reliabilityCriteria', {
    score: reliabilityVerdict.value.score,
    max: reliabilityVerdict.value.scoreOutOf,
    label: t(reliabilityVerdict.value.labelKey),
    criteria: t(
      'components.impactScore.v2.criteria',
      { count: counts.count, total: counts.total },
      counts.count
    ),
  })
})
</script>

<style scoped>
.product-verdict-panel {
  background: rgba(var(--v-theme-surface-glass-strong), 0.5);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.15);
  backdrop-filter: blur(8px);
}

.product-verdict-panel__chips {
  gap: 1rem;
}

.product-verdict-panel__title {
  margin: 0;
  font-size: 1rem;
  font-weight: 700;
  line-height: 1.75rem;
  color: rgb(var(--v-theme-text-neutral-strong));
}
</style>
