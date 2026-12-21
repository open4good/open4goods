<template>
  <p class="category-results-note text-body-medium" role="note">
    <template v-if="showNotRatedNotice">
      {{ t('components.impactScore.v2.notRatedAfterRated') }}
    </template>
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
 * Note under a product list whose `CategoryResultsToolbar` is `compact`
 * (GOU-4708): the "not rated" notice, when the page asks for it, then the
 * ranking criteria link (art. D111-6 C. conso) the compact bar no longer shows.
 */
withDefaults(defineProps<{ showNotRatedNotice?: boolean }>(), {
  showNotRatedNotice: false,
})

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

  &__ranking-link
    display: inline-flex
    align-items: center
    min-height: 24px
    color: rgb(var(--v-theme-text-link))
    text-underline-offset: 2px
</style>
