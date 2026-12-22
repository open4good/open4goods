<script setup lang="ts">
/**
 * One card of the /metriks overview (GOU-4575): value, change against the previous period with the value
 * compared, one line of detail. A figure of a source in error reads « Indisponible » with the name of the
 * source, never 0.
 */
import type { MetriksCardModel } from '~/utils/_metriks-overview'
import {
  formatCount,
  formatDelta,
  formatMoney,
  formatRatio,
  formatShare,
  roundDelta,
} from '~/utils/_metriks-format'

const props = defineProps<{
  card: MetriksCardModel
  /** Names of the sources in error behind the card, already joined. */
  failedSourceNames: string
}>()

const { t, locale } = useI18n()

const DASH = '—'

const formatValue = (value: number | null): string => {
  if (value === null) return DASH
  return props.card.valueKind === 'money'
    ? formatMoney(value, locale.value)
    : formatCount(value, locale.value)
}

const value = computed(() => formatValue(props.card.value))
const previous = computed(() => formatValue(props.card.previous))

const deltaTone = computed(() => {
  if (props.card.delta === null) return 'neutral'
  const shown = roundDelta(props.card.delta, props.card.deltaKind)
  if (shown === 0) return 'neutral'
  return shown > 0 ? 'up' : 'down'
})

const deltaText = computed(() =>
  props.card.delta === null
    ? null
    : formatDelta(props.card.delta, props.card.deltaKind, locale.value)
)

const detail = computed(() => {
  const details = props.card.details
  const money = (v: number | null | undefined) =>
    v === null || v === undefined ? DASH : formatMoney(v, locale.value)
  const share = (v: number | null | undefined) =>
    v === null || v === undefined ? DASH : formatShare(v, locale.value)
  const count = (v: number | null | undefined) =>
    v === null || v === undefined ? DASH : formatCount(v, locale.value)
  const decimal = (v: number | null | undefined) =>
    v === null || v === undefined ? DASH : formatRatio(v, locale.value)
  return t(
    props.card.detailKey ?? `metriks.overview.details.${props.card.id}`,
    {
      validated: money(details.validated),
      pending: money(details.pending),
      conversion: share(details.conversion),
      revenuePerClick: money(details.revenuePerClick),
      pageviews: count(details.pageviews),
      clicksPerVisitor: share(details.clicksPerVisitor),
      share: share(details.share),
      averageCommission: money(details.averageCommission),
      visitsPerVisitor: decimal(details.visitsPerVisitor),
      pagesPerVisit: decimal(details.pagesPerVisit),
    }
  )
})

const unavailableLine = computed(() =>
  props.failedSourceNames
    ? t('metriks.unavailableSources', { sources: props.failedSourceNames })
    : null
)
</script>

<template>
  <v-card class="metriks-card" flat :data-testid="`metriks-card-${card.id}`">
    <div class="metriks-card__head">
      <h2 class="metriks-card__title text-label-large">
        {{ t(`metriks.overview.cards.${card.id}`) }}
      </h2>
      <v-chip
        v-if="card.provisional"
        size="x-small"
        color="state-warning-bg"
        variant="flat"
        class="metriks-card__provisional"
        data-testid="metriks-provisional"
      >
        {{ t('metriks.overview.provisional') }}
      </v-chip>
    </div>

    <template v-if="card.value === null">
      <p
        class="metriks-card__value metriks-card__value--unavailable text-title-large"
        data-testid="metriks-unavailable"
      >
        {{ t('metriks.unavailable') }}
      </p>
      <p v-if="unavailableLine" class="metriks-card__detail text-body-small">
        {{ unavailableLine }}
      </p>
    </template>

    <template v-else>
      <p
        class="metriks-card__value text-headline-small"
        data-testid="metriks-value"
      >
        {{ value }}
      </p>
      <div
        v-if="card.comparable !== false"
        class="metriks-card__compare text-body-small"
      >
        <span
          v-if="deltaText"
          :class="['metriks-card__delta', `metriks-card__delta--${deltaTone}`]"
          data-testid="metriks-delta"
        >
          <span aria-hidden="true">{{
            deltaTone === 'up' ? '▲' : deltaTone === 'down' ? '▼' : '='
          }}</span>
          {{ deltaText }}
        </span>
        <span class="metriks-card__previous" data-testid="metriks-previous">
          {{
            card.previous === null
              ? t('metriks.overview.noComparison', {
                  sources: failedSourceNames || DASH,
                })
              : t('metriks.overview.comparedTo', { value: previous })
          }}
        </span>
      </div>
      <p class="metriks-card__detail text-body-small">{{ detail }}</p>
    </template>
  </v-card>
</template>

<style scoped lang="sass">
.metriks-card
  height: 100%
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-card__head
  display: flex
  align-items: center
  gap: var(--space-8, 8px)

.metriks-card__title
  color: rgb(var(--v-theme-text-secondary))
  font-weight: 600

.metriks-card__value
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  font-variant-numeric: tabular-nums
  margin-top: var(--space-8, 8px)

.metriks-card__value--unavailable
  color: rgb(var(--v-theme-text-tertiary))

.metriks-card__compare
  display: flex
  flex-wrap: wrap
  align-items: center
  gap: var(--space-8, 8px)
  margin-top: var(--space-4, 4px)

.metriks-card__delta
  display: inline-flex
  align-items: center
  gap: var(--space-4, 4px)
  padding: var(--space-4, 4px) var(--space-8, 8px)
  border-radius: 999px
  font-weight: 600
  font-variant-numeric: tabular-nums

.metriks-card__delta--up
  background: rgb(var(--v-theme-state-success-bg))
  color: rgb(var(--v-theme-state-success-text))

.metriks-card__delta--down
  background: rgb(var(--v-theme-state-error-bg))
  color: rgb(var(--v-theme-state-error-text))

.metriks-card__delta--neutral
  background: rgb(var(--v-theme-surface-page))
  color: rgb(var(--v-theme-text-secondary))

.metriks-card__previous
  color: rgb(var(--v-theme-text-tertiary))

.metriks-card__detail
  color: rgb(var(--v-theme-text-secondary))
  margin-top: var(--space-8, 8px)
</style>
