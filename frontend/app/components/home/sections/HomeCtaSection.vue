<script setup lang="ts">
import { computed, toRefs } from 'vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import NudgerCard from '~/components/shared/cards/NudgerCard.vue'

type Emits = {
  'update:searchQuery': [value: string]
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}

const props = withDefaults(
  defineProps<{
    searchQuery: string
    categoriesLandingUrl: string
    minSuggestionQueryLength?: number
    reveal?: boolean
  }>(),
  {
    minSuggestionQueryLength: 2,
  }
)

const emit = defineEmits<Emits>()

const { t, te, tm } = useI18n()

const { categoriesLandingUrl, minSuggestionQueryLength } = toRefs(props)

const searchQueryValue = computed(() => props.searchQuery)

const isVisible = computed(() => Boolean(props.reveal))

const resolveSearchString = (key: string) => (te(key) ? String(t(key)) : '')

// A plain `string` key keeps `tm` from instantiating the whole message schema.
const searchPlaceholdersKey: string = 'home.hero.search.placeholders'

const resolveSearchPlaceholder = () => {
  if (te(searchPlaceholdersKey)) {
    const value = tm(searchPlaceholdersKey)
    if (Array.isArray(value)) {
      return value.map(entry => String(entry))
    }
  }

  return resolveSearchString('home.hero.search.placeholder')
}

const handleSubmit = () => {
  emit('submit')
}

const handleUpdate = (value: string) => {
  emit('update:searchQuery', value)
}

const handleCategorySelect = (value: CategorySuggestionItem) => {
  emit('select-category', value)
}

const handleProductSelect = (value: ProductSuggestionItem) => {
  emit('select-product', value)
}
</script>

<template>
  <section class="home-section home-cta" aria-labelledby="home-cta-title">
    <NudgerCard
      class="home-cta__content home-reveal-group"
      :class="{ 'is-ready': true, 'is-visible': isVisible }"
      background="rgba(var(--v-theme-surface-page), 0.96)"
      padding="clamp(2rem, 5vw, 3rem)"
      base-radius="clamp(1.75rem, 4vw, 2.5rem)"
    >
      <p
        id="home-cta-title"
        class="home-hero__subtitle home-reveal-item ma-0"
        :style="{ '--reveal-delay': '0ms' }"
      >
        {{ t('home.cta.title') }}
      </p>
      <form
        class="home-hero__search home-reveal-item d-flex flex-column ga-2 w-100"
        :style="{ '--reveal-delay': '200ms' }"
        role="search"
        @submit.prevent="handleSubmit"
      >
        <SearchSuggestField
          :model-value="searchQueryValue"
          class="home-hero__search-input"
          :label="resolveSearchString('home.hero.search.label')"
          :placeholder="resolveSearchPlaceholder()"
          :aria-label="resolveSearchString('home.hero.search.ariaLabel')"
          :min-chars="minSuggestionQueryLength"
          :enable-scan="true"
          :scan-mobile="true"
          :scan-desktop="false"
          :enable-voice="true"
          :voice-mobile="true"
          :voice-desktop="true"
          @update:model-value="handleUpdate"
          @submit="handleSubmit"
          @select-category="handleCategorySelect"
          @select-product="handleProductSelect"
        >
          <!-- VField cancels a click whose target is not the focused element (GOU-4146): .stop keeps it away. -->
          <template #append-inner>
            <v-btn
              class="home-hero__search-submit"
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
      <div
        class="home-cta__actions home-reveal-item home-reveal-item--scale"
        :style="{ '--reveal-delay': '300ms' }"
      >
        <div class="home-cta__links">
          <v-btn
            class="home-section__cta nudger_degrade-defaut mx-auto"
            :to="categoriesLandingUrl"
            color="primary"
            variant="tonal"
            size="large"
          >
            {{ t('home.cta.browseTaxonomy') }}
          </v-btn>
        </div>
      </div>
    </NudgerCard>
  </section>
</template>

<style scoped lang="sass">
.home-section
  padding-block: 0
  background: transparent

.home-section__container
  padding-inline: 0

.home-cta__content
  // d-flex flex-column ga-3 styles kept in SASS as base, supplemented by component
  display: flex
  flex-direction: column
  gap: clamp(0.875rem, 2vw, 1.25rem)
  box-shadow: var(--shadow-1, 0 24px 36px rgba(var(--v-theme-shadow-primary-600), 0.15))

.home-hero__search
  // d-flex flex-column ga-2 w-100 now handled by utility classes
  // keeping width in sass
  width: 100%

.home-hero__search-input
  border-radius: var(--radius-control, clamp(1.25rem, 3vw, 1.75rem))
  background: rgba(var(--v-theme-surface-page), 0.7) !important
  backdrop-filter: blur(12px)
  box-shadow: var(--shadow-1, 0 14px 22px rgba(var(--v-theme-shadow-primary-600), 0.12))
  border: 1px solid rgba(var(--v-theme-text-on-inverse), 0.1)

.home-hero__search-submit
  box-shadow: none
</style>
