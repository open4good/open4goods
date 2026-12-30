<template>
  <p class="category-results-note text-body-medium" role="note">
    <span
      v-if="reservedPlaces"
      class="category-results-note__notice"
      data-testid="results-note-reserved-places"
    >
      {{ t('components.impactScore.v2.reservedPlaces', reservedPlaces) }}
    </span>
    <span v-if="showNotRatedNotice" class="category-results-note__notice">
      {{ t('components.impactScore.v2.notRatedAfterRated') }}
    </span>
    <NuxtLink
      class="category-results-note__ranking-link"
      :to="rankingPolicyPath"
      data-testid="results-note-ranking-link"
    >
      {{ t('category.products.rankingPolicyLink') }}
    </NuxtLink>
  </p>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

/**
 * Note of the product list of a page with `CategoryResultsToolbar`, above the
 * list on the category page (GOU-5766), under it on the search page
 * (GOU-4708): the first places reserved to well documented products (GOU-5744)
 * and the "not rated" notice, when the page asks for them, then the ranking
 * criteria link (art. D111-6 C. conso) the bar does not show.
 */
withDefaults(
  defineProps<{
    showNotRatedNotice?: boolean
    reservedPlaces?: { places: number; percent: number } | null
  }>(),
  {
    showNotRatedNotice: false,
    reservedPlaces: null,
  }
)

const { t, locale } = useI18n()

const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath(
    'ranking-and-listing',
    normalizeLocale(locale.value)
  )
)
</script>

<style scoped lang="sass">
.category-results-note
  margin: 0 0 var(--space-24)
  color: rgb(var(--v-theme-text-secondary))

  // The text nodes around the link are trimmed: the gap after the notice is a margin.
  &__notice
    margin-inline-end: var(--space-4)

  &__ranking-link
    display: inline-flex
    align-items: center
    min-height: 24px
    color: rgb(var(--v-theme-text-link))
    text-underline-offset: 2px
</style>
