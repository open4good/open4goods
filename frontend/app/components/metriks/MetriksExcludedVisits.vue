<script setup lang="ts">
/**
 * Note of the traffic figures (GOU-5230): how many visits of the period are left out (robot and other hosts).
 * The definition lives in api (`PlausibleTrafficFilter`); unavailable is written, never 0.
 */
import { formatCount } from '~/utils/_metriks-format'
import { pluralChoice } from '~/utils/_plural-choice'

const props = defineProps<{ visits: number | null }>()

const { t, locale } = useI18n()

const text = computed(() =>
  props.visits === null
    ? t('metriks.excludedVisitsUnavailable')
    : t(
        'metriks.excludedVisits',
        { visits: formatCount(props.visits, locale.value) },
        pluralChoice(props.visits, locale.value)
      )
)
</script>

<template>
  <p class="metriks-excluded text-body-small" data-testid="metriks-excluded">
    {{ text }}
  </p>
</template>

<style scoped lang="sass">
.metriks-excluded
  color: rgb(var(--v-theme-text-tertiary))
  margin-bottom: var(--space-16, 16px)
</style>
