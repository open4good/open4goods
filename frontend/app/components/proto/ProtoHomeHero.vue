<template>
  <!--
    PROTOTYPE GOU-4593, NOT FOR MERGE (lot 7). One home banner for every width, rendered on the server:
    slogan, search, then the illustrated grid of the rated categories (Goulven, 19/12: the grid replaces the
    chips and, on mobile, the Assistant button; the assistant moves to its own section further down).
  -->
  <section class="proto-home-hero" aria-labelledby="proto-home-title">
    <div class="proto-home-hero__inner">
      <h1 id="proto-home-title" class="proto-home-hero__title">{{ t('home.hero.title') }}</h1>
      <p class="proto-home-hero__subtitle">
        Le comparateur qui note l'impact environnemental de l'électroménager et de la tech.
      </p>
      <form class="proto-home-hero__search" role="search" @submit.prevent="emit('submit')">
        <SearchSuggestField
          :model-value="searchQuery"
          :label="t('pwa.landing.search.label')"
          :placeholder="t('pwa.landing.search.placeholder')"
          :aria-label="t('pwa.landing.search.ariaLabel')"
          :min-chars="minSuggestionQueryLength"
          density="comfortable"
          variant="solo"
          hide-details
          @update:model-value="emit('update:searchQuery', $event)"
          @submit="emit('submit')"
          @select-category="emit('select-category', $event)"
          @select-product="emit('select-product', $event)"
        />
      </form>
      <div class="proto-home-hero__grid">
        <h2 class="proto-home-hero__grid-title">Les catégories notées</h2>
        <ProtoVerticalGrid :verticals="verticals" />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
const { t } = useI18n()

defineProps<{
  searchQuery: string
  verticals: Array<Record<string, unknown>>
  minSuggestionQueryLength: number
}>()

const emit = defineEmits<{
  (e: 'update:searchQuery', value: string): void
  (e: 'submit'): void
  (e: 'select-category', value: unknown): void
  (e: 'select-product', value: unknown): void
}>()
</script>
<!-- Styles in app/assets/css/proto-planche.css: the global sheet is in the server render, a component style chunk is not (CLS). -->
