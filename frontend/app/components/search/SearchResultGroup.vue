<template>
  <section class="search-result-group">
    <!-- One line (DA phase 4, GOU-4709): category, count, then the category link on the right. -->
    <header class="search-result-group__bar">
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
  }>(),
  {
    countLabel: null,
    popularAttributes: () => [],
    verticalHomeUrl: null,
    categoryLinkLabel: '',
    categoryLinkAria: null,
    vertical: null,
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
  gap: var(--space-8)

  &__grid
    padding-bottom: 0.5rem

// One-line header (GOU-4709): the title wraps on a narrow screen, the count and the link stay whole.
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
