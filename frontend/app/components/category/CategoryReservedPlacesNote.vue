<template>
  <p
    class="category-reserved-places-note text-body-medium"
    role="note"
    data-testid="results-note-reserved-places"
  >
    {{ t('components.impactScore.v2.reservedPlaces', { places, percent }) }}
  </p>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'

/**
 * Sentence on the first places a category reserves to well documented
 * products (GOU-5744), between the list bar and the first product of the
 * category page (GOU-5766): it explains the order of the list before it. The
 * "not rated" notice and the ranking criteria link stay in
 * `CategoryResultsNote`, under the list.
 */
defineProps<{
  places: number
  percent: number
}>()

const { t } = useI18n()
</script>

<style scoped lang="sass">
.category-reserved-places-note
  margin: 0 0 var(--space-16)
  color: rgb(var(--v-theme-text-secondary))
</style>
