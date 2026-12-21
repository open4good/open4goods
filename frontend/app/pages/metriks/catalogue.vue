<script setup lang="ts">
/**
 * /metriks/catalogue (GOU-4577): size of the catalogue read live from api `GET /api/metriks/functional` (cached one
 * hour by the Nuxt server): products, products rated with the current ImpactScore, feeds and affiliation partners.
 */
import {
  useMetriksAccess,
  useMetriksEvents,
} from '~/composables/useMetriksLive'
import {
  eventError,
  eventValue,
  findEvent,
  formatNumber,
} from '~/utils/_metriks-events'
import { formatShare } from '~/utils/_metriks-format'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, locale } = useI18n()

useHead({ title: t('metriks.catalog.title') })

const isAdmin = useMetriksAccess()
const { data, status, refresh } = useMetriksEvents('functional', isAdmin)

const MEASURES = [
  { id: 'business.products.total', key: 'products' },
  { id: 'business.products.rated', key: 'rated' },
  { id: 'business.datasources.feeds', key: 'feeds' },
  { id: 'business.partners.count', key: 'partners' },
] as const

const cards = computed(() => {
  const total = eventValue(findEvent(data.value, 'business.products.total'))
  return MEASURES.map(measure => {
    const event = findEvent(data.value, measure.id)
    const value = eventValue(event)
    const detail =
      measure.key === 'rated' && value !== null && total
        ? t('metriks.catalog.ratedShare', {
            share: formatShare(value / total, locale.value),
          })
        : t(`metriks.catalog.details.${measure.key}`)
    return {
      key: measure.key,
      label: t(`metriks.catalog.measures.${measure.key}`),
      value: value === null ? null : formatNumber(value, locale.value),
      errorMessage: eventError(event),
      detail,
    }
  })
})
</script>

<template>
  <MetriksShell :live="null" :period-selector="false">
    <MetriksSourceFrame
      :status="status"
      :source-name="t('metriks.catalog.source')"
      @retry="refresh()"
    >
      <section
        class="metriks-catalog__cards"
        :aria-label="t('metriks.catalog.title')"
      >
        <MetriksValueCard
          v-for="card in cards"
          :key="card.key"
          :label="card.label"
          :value="card.value"
          :error-message="card.errorMessage"
          :detail="card.detail"
          :source-name="t('metriks.catalog.source')"
          :test-id="`metriks-catalog-${card.key}`"
        />
      </section>
      <p class="metriks-catalog__note text-body-small">
        {{ t('metriks.catalog.note') }}
      </p>
    </MetriksSourceFrame>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-catalog__cards
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)

.metriks-catalog__note
  color: rgb(var(--v-theme-text-tertiary))
  margin-top: var(--space-16, 16px)

@media (min-width: 600px)
  .metriks-catalog__cards
    grid-template-columns: repeat(2, minmax(0, 1fr))

@media (min-width: 960px)
  .metriks-catalog__cards
    grid-template-columns: repeat(4, minmax(0, 1fr))
</style>
