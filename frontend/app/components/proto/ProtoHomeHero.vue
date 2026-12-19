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

<style scoped lang="sass">
.proto-home-hero
  background: linear-gradient(135deg, #00DE9F 0%, #00A1C2 100%)
  color: #002B38
  padding: var(--space-24) var(--space-16) var(--space-24)

.v-theme--dark-v1 .proto-home-hero
  background: linear-gradient(135deg, #00624C 0%, #005670 100%)
  color: #fff

.proto-home-hero__inner
  max-width: calc(var(--layout-content-max-width) - 2 * var(--space-16))
  margin: 0 auto

.proto-home-hero__title
  margin: 0
  font-size: clamp(1.75rem, 4.2vw, 2.75rem)
  font-weight: 700
  line-height: 1.15

.proto-home-hero__subtitle
  margin: var(--space-8) 0 var(--space-16)
  font-size: 1rem
  line-height: 1.45
  max-width: 40rem

.proto-home-hero__search
  max-width: 40rem

.proto-home-hero__grid
  margin-top: var(--space-16)
  padding: var(--space-12)
  border-radius: var(--radius-card, 16px)
  background: rgb(var(--v-theme-surface-card))
  color: rgb(var(--v-theme-text-primary))

.proto-home-hero__grid-title
  margin: 0 0 var(--space-8)
  font-size: 1rem
  font-weight: 700

@media (min-width: 960px)
  .proto-home-hero
    padding: var(--space-48) var(--space-24) var(--space-32)

  .proto-home-hero__grid
    padding: var(--space-16)
</style>
