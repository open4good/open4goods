<script setup lang="ts">
/**
 * One figure of a /metriks sub-page (GOU-4577): label, value already formatted, an optional change against the
 * previous window and one line of detail. A figure in error reads « Indisponible » with the name of its source and
 * the upstream message, never 0.
 */
const props = withDefaults(
  defineProps<{
    label: string
    /** Formatted value; `null` when the measure is unavailable. */
    value: string | null
    /** Name of the source, written when the value is unavailable. */
    sourceName: string
    /** Message of the source in error, if any. */
    errorMessage?: string | null
    /** Signed change already formatted, and whether it is good news. */
    delta?: { text: string; tone: 'up' | 'down' | 'neutral' } | null
    detail?: string | null
    testId?: string
  }>(),
  { errorMessage: null, delta: null, detail: null, testId: undefined }
)

const { t } = useI18n()

const unavailableLine = computed(() =>
  props.errorMessage
    ? t('metriks.sourceError', {
        source: props.sourceName,
        message: props.errorMessage,
      })
    : t('metriks.unavailableSources', { sources: props.sourceName })
)
</script>

<template>
  <v-card class="metriks-value" flat :data-testid="testId">
    <h2 class="metriks-value__label text-label-large">{{ label }}</h2>

    <template v-if="value === null">
      <p
        class="metriks-value__value metriks-value__value--unavailable text-title-large"
        data-testid="metriks-unavailable"
      >
        {{ t('metriks.unavailable') }}
      </p>
      <p class="metriks-value__detail text-body-small">{{ unavailableLine }}</p>
    </template>

    <template v-else>
      <p
        class="metriks-value__value text-headline-small"
        data-testid="metriks-value"
      >
        {{ value }}
      </p>
      <p v-if="delta || detail" class="metriks-value__compare text-body-small">
        <span
          v-if="delta"
          :class="[
            'metriks-value__delta',
            `metriks-value__delta--${delta.tone}`,
          ]"
          data-testid="metriks-delta"
        >
          <span aria-hidden="true">{{
            delta.tone === 'up' ? '▲' : delta.tone === 'down' ? '▼' : '='
          }}</span>
          {{ delta.text }}
        </span>
        <span v-if="detail" class="metriks-value__detail">{{ detail }}</span>
      </p>
    </template>
  </v-card>
</template>

<style scoped lang="sass">
.metriks-value
  height: 100%
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-value__label
  color: rgb(var(--v-theme-text-secondary))
  font-weight: 600

.metriks-value__value
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  font-variant-numeric: tabular-nums
  margin-top: var(--space-8, 8px)

.metriks-value__value--unavailable
  color: rgb(var(--v-theme-text-tertiary))

.metriks-value__compare
  display: flex
  flex-wrap: wrap
  align-items: center
  gap: var(--space-8, 8px)
  margin-top: var(--space-4, 4px)

.metriks-value__delta
  display: inline-flex
  align-items: center
  gap: var(--space-4, 4px)
  padding: var(--space-4, 4px) var(--space-8, 8px)
  border-radius: 999px
  font-weight: 600
  font-variant-numeric: tabular-nums

.metriks-value__delta--up
  background: rgb(var(--v-theme-state-success-bg))
  color: rgb(var(--v-theme-state-success-text))

.metriks-value__delta--down
  background: rgb(var(--v-theme-state-error-bg))
  color: rgb(var(--v-theme-state-error-text))

.metriks-value__delta--neutral
  background: rgb(var(--v-theme-surface-page))
  color: rgb(var(--v-theme-text-secondary))

.metriks-value__detail
  color: rgb(var(--v-theme-text-secondary))
  margin-top: var(--space-4, 4px)
  overflow-wrap: anywhere
</style>
