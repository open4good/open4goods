<template>
  <!--
    Grid of ListProductCard (GOU-4357). Columns follow the width of the grid itself: one row per line
    up to 1 120 px, cards at least 560 px wide beyond.
  -->
  <div
    role="list"
    class="list-product-grid"
    :class="{ 'list-product-grid--disabled': disabled }"
    @click="onGridClick"
  >
    <div
      v-for="(product, index) in products"
      :key="product.gtin ?? `product-${index}`"
      role="listitem"
      class="list-product-grid__cell"
      :data-list-position="index + 1"
    >
      <ListProductCard
        :product="product"
        :popular-attributes="popularAttributes"
        :title-tag="titleTag"
        :is-priority="index < priorityCount"
        :nofollow-links="nofollowLinks"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import type { AttributeConfigDto, ProductCardDto } from '~~/shared/api-client'
import ListProductCard from '~/components/product/ListProductCard.vue'
import {
  useListProductClick,
  type ListProductClickContext,
} from '~/composables/useListProductClick'

const props = withDefaults(
  defineProps<{
    products: ProductCardDto[]
    popularAttributes?: AttributeConfigDto[]
    titleTag?: 'h2' | 'h3' | 'h4'
    nofollowLinks?: boolean
    /** Restricted category: cards greyed out, like ProductCard. */
    disabled?: boolean
    /** Leading cards rendered as LCP candidates (eager, high fetch priority). */
    priorityCount?: number
    /** Page context of the `list-product-click` event; none: not tracked. */
    listTracking?: ListProductClickContext | null
  }>(),
  {
    popularAttributes: () => [],
    titleTag: 'h3',
    nofollowLinks: false,
    disabled: false,
    priorityCount: 2,
    listTracking: null,
  }
)

const { trackListProductClick } = useListProductClick()
const onGridClick = (event: MouseEvent) => {
  if (props.listTracking) {
    trackListProductClick(event, props.listTracking)
  }
}
</script>

<style scoped lang="sass">
.list-product-grid
  display: grid
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 560px), 1fr))
  gap: var(--space-8)

  &__cell
    display: flex
    min-width: 0
    container: list-product-cell / inline-size

    > *
      flex: 1 1 auto

  &--disabled
    filter: grayscale(1)
    opacity: 0.6
</style>
