<template>
  <section
    class="search-result-group"
    :class="{ 'search-result-group--compact': compact }"
  >
    <!-- One line (DA phase 4, GOU-4709): category, count, then the category link on the right. -->
    <header v-if="compact" class="search-result-group__bar">
      <h2 class="search-result-group__bar-title text-title-large">
        {{ title }}
      </h2>
      <span
        v-if="countLabel"
        class="search-result-group__bar-count text-body-medium"
      >
        {{ countLabel }}
      </span>
      <NuxtLink
        v-if="verticalHomeUrl"
        :to="verticalHomeUrl"
        class="search-result-group__bar-link text-label-large"
        :aria-label="categoryLinkAria || undefined"
        data-test="search-result-group-link"
      >
        {{ categoryLinkLabel }}
      </NuxtLink>
    </header>
    <header v-else class="search-result-group__header">
      <div class="search-result-group__headline">
        <h2 class="search-result-group__title">{{ title }}</h2>
        <NuxtLink
          v-if="verticalHomeUrl"
          :to="verticalHomeUrl"
          class="search-result-group__link"
          :aria-label="categoryLinkAria || undefined"
          data-test="search-result-group-link"
        >
          <span>{{ categoryLinkLabel }}</span>
          <v-icon icon="mdi-arrow-right" size="small" aria-hidden="true" />
        </NuxtLink>
      </div>
      <p v-if="countLabel" class="search-result-group__count">
        {{ countLabel }}
      </p>
    </header>

    <ListProductGrid
      class="search-result-group__grid"
      :products="products"
      :popular-attributes="popularAttributes"
      :list-tracking="listTracking"
    />
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AttributeConfigDto, ProductDto } from '~~/shared/api-client'
import type { ListProductClickContext } from '~/composables/useListProductClick'
import ListProductGrid from '~/components/product/ListProductGrid.vue'

const props = withDefaults(
  defineProps<{
    title: string
    products: ProductDto[]
    countLabel?: string | null
    popularAttributes?: AttributeConfigDto[]
    verticalHomeUrl?: string | null
    categoryLinkLabel?: string | null
    categoryLinkAria?: string | null
    /** Category of the group, sent with `list-product-click`. */
    vertical?: string | null
    /** Header on one line, a rule under it (search results of the DA phase 4, GOU-4709). */
    compact?: boolean
  }>(),
  {
    countLabel: null,
    popularAttributes: () => [],
    verticalHomeUrl: null,
    categoryLinkLabel: '',
    categoryLinkAria: null,
    vertical: null,
    compact: false,
  }
)

const listTracking = computed<ListProductClickContext>(() =>
  props.vertical
    ? { pageType: 'search', vertical: props.vertical }
    : { pageType: 'search' }
)
</script>

<style scoped lang="sass">
.search-result-group
  display: flex
  flex-direction: column
  gap: 1.5rem
  padding-block: 1.5rem
  border-bottom: 1px solid rgba(var(--v-theme-border-subtle), 0.5)

  &:last-of-type
    border-bottom: none

  &__header
    display: flex
    flex-direction: column
    gap: 0.75rem

    @media (min-width: 960px)
      flex-direction: row
      align-items: baseline
      justify-content: space-between

  &__headline
    display: flex
    flex-direction: column
    gap: 0.5rem

  &__title
    margin: 0
    font-size: clamp(1.5rem, 1.1rem + 0.9vw, 2rem)
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__mode
    margin: 0
    font-size: 0.9rem
    font-weight: 600
    color: rgba(var(--v-theme-text-secondary), 0.95)

  &__link
    display: inline-flex
    align-items: center
    gap: 0.4rem
    align-self: flex-start
    padding: 0.25rem 0.6rem 0.25rem 0
    border-radius: 999px
    font-size: 0.95rem
    font-weight: 600
    color: rgba(var(--v-theme-accent-primary-highlight), 0.95)
    text-decoration: none
    transition: color 0.2s ease, transform 0.2s ease

    &:hover,
    &:focus-visible
      color: rgb(var(--v-theme-action-secondary))
      transform: translateX(2px)

  &__count
    margin: 0
    font-size: 0.95rem
    color: rgb(var(--v-theme-text-secondary))

  &__grid
    padding-bottom: 0.5rem

// One-line header (GOU-4709): the title wraps on a narrow screen, the count and the link stay whole.
.search-result-group--compact
  gap: var(--space-8)
  padding-block: 0
  border-bottom: 0

.search-result-group__bar
  display: flex
  flex-wrap: wrap
  align-items: baseline
  gap: var(--space-8)
  padding-block: var(--space-8)
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

  &-title
    min-width: 0
    margin: 0
    color: rgb(var(--v-theme-text-primary))

  &-count
    flex: none
    white-space: nowrap
    color: rgb(var(--v-theme-text-secondary))

  &-link
    display: inline-flex
    flex: none
    align-items: center
    min-height: 24px
    margin-inline-start: auto
    color: rgb(var(--v-theme-text-link))
    text-underline-offset: 2px
</style>
