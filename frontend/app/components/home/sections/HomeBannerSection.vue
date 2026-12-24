<script setup lang="ts">
// Home banner of the DA phase 4, lot 7a (GOU-4978), behind `homeV2Enabled`: slogan, one sentence, search with
// scan, then the grid of the rated categories. One server render for every width: nothing here depends on the
// viewport, waits for JavaScript to show, or animates in.
import CategoryIllustratedGrid from '~/components/shared/navigation/CategoryIllustratedGrid.vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { computed, type DeepReadonly } from 'vue'
import { isRatedVertical } from '~/utils/rated-verticals'

const props = defineProps<{
  searchQuery: string
  minSuggestionQueryLength: number
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
}>()

const emit = defineEmits<{
  'update:searchQuery': [value: string]
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const { t } = useI18n()

// No card nor heading without a category to show, e.g. when the categories API failed.
const hasRatedCategories = computed(() => props.verticals.some(isRatedVertical))
</script>

<template>
  <section
    class="home-banner"
    aria-labelledby="home-banner-title"
    data-testid="home-banner"
  >
    <div class="home-banner__inner">
      <h1 id="home-banner-title" class="home-banner__title text-display-medium">
        {{ t('home.hero.title') }}
      </h1>
      <p class="home-banner__subtitle text-body-large">
        {{ t('home.banner.subtitle') }}
      </p>

      <form
        class="home-banner__search"
        role="search"
        @submit.prevent="emit('submit')"
      >
        <SearchSuggestField
          :model-value="searchQuery"
          :label="t('pwa.landing.search.label')"
          :placeholder="t('pwa.landing.search.placeholder')"
          :aria-label="t('pwa.landing.search.ariaLabel')"
          :min-chars="minSuggestionQueryLength"
          :voice-desktop="true"
          :scan-search-mobile="true"
          @update:model-value="emit('update:searchQuery', $event)"
          @submit="emit('submit')"
          @select-category="emit('select-category', $event)"
          @select-product="emit('select-product', $event)"
        >
          <!-- VField cancels a click whose target is not the focused element (GOU-4146): .stop keeps it away. -->
          <template #append-inner>
            <v-btn
              class="home-banner__submit"
              icon="mdi-arrow-right"
              variant="plain"
              rounded="0"
              size="small"
              type="submit"
              :aria-label="t('home.cta.searchSubmit')"
              @click.stop
            />
          </template>
        </SearchSuggestField>
      </form>

      <div v-if="hasRatedCategories" class="home-banner__categories">
        <h2 class="home-banner__categories-title text-title-large">
          {{ t('home.banner.categoriesTitle') }}
        </h2>
        <CategoryIllustratedGrid :verticals="verticals" />
      </div>
    </div>
  </section>
</template>

<style scoped lang="sass">
// Gradient of the category banner (`.page-banner--gradient`, docs/design/couleurs.md § 4), run under the rounded
// corners of the app bar by a transparent top border whose height the margin takes back.
.home-banner
  margin-top: calc(-1 * var(--app-bar-radius))
  border-top: var(--app-bar-radius) solid transparent
  background: linear-gradient(120deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end))) border-box
  padding: var(--space-24) var(--space-16)
  color: rgb(var(--v-theme-text-on-gradient))

  // Same column as the content of PageBanner: 136 px from the edge at 1440 px.
  &__inner
    max-width: calc(var(--layout-content-max-width) - 2 * var(--space-16))
    margin-inline: auto

  &__title
    margin: 0

  &__subtitle
    margin: var(--space-8) 0 0
    max-width: 72ch

  &__search
    max-width: 720px
    margin-top: var(--space-16)

    :deep(.v-field)
      border: 1px solid rgb(var(--v-theme-text-on-gradient))
      background: rgb(var(--v-theme-surface-card))

    // Vuetify fades the label and the placeholder under AA: full opacity in text.secondary, as in PageBanner.
    :deep(.v-field-label),
    :deep(.v-field--active input::placeholder)
      color: rgb(var(--v-theme-text-secondary))
      opacity: 1

  &__categories
    margin-top: var(--space-24)
    padding: var(--space-8)
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-primary))

  &__categories-title
    margin: 0 0 var(--space-12)

@media (min-width: 960px)
  .home-banner
    padding: var(--space-48) var(--space-24) var(--space-32)

    &__categories
      padding: var(--space-16)

// Three columns are narrower than "Réfrigérateurs" there (GOU-4982).
@media (max-width: 359px)
  .home-banner__categories :deep(.category-illustrated-grid__list)
    grid-template-columns: repeat(2, minmax(0, 1fr))

// Wide layout of the accessibility settings: the edge PageBanner takes in `main.sass`.
:root.accessibility-layout--wide .home-banner
  padding-inline: calc(2 * var(--accessibility-wide-gap))

  .home-banner__inner
    max-width: none
</style>
