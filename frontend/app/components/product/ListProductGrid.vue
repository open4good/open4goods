<template>
  <!--
    PROTOTYPE GOU-4308, NOT FOR MERGE. Columns follow the width of the grid itself (auto-fill),
    so a listing and a widget in a narrow column share the same rule: tiles (a) from 280 px,
    rows (b) from 560 px.
  -->
  <div
    role="list"
    class="list-product-grid"
    :class="`list-product-grid--${variant}`"
  >
    <div
      v-for="(product, index) in products"
      :key="product.gtin ?? `product-${index}`"
      role="listitem"
      class="list-product-grid__cell"
    >
      <ListProductCard
        :product="product"
        :variant="variant"
        :popular-attributes="popularAttributes"
        :title-tag="titleTag"
        :is-priority="index < 2"
        :nofollow-links="nofollowLinks"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import type { AttributeConfigDto, ProductCardDto } from '~~/shared/api-client'
import ListProductCard from '~/components/product/ListProductCard.vue'
import type { ListCardVariant } from '~/composables/useListCardPrototype'

withDefaults(
  defineProps<{
    products: ProductCardDto[]
    variant: ListCardVariant
    popularAttributes?: AttributeConfigDto[]
    titleTag?: 'h2' | 'h3' | 'h4'
    nofollowLinks?: boolean
  }>(),
  { popularAttributes: () => [], titleTag: 'h3', nofollowLinks: false }
)
</script>

<style scoped lang="sass">
.list-product-grid
  display: grid
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 280px), 1fr))
  gap: var(--space-12)
  margin: 0
  padding: 0
  list-style: none

  &--b
    grid-template-columns: repeat(auto-fill, minmax(min(100%, 560px), 1fr))
    gap: var(--space-8)

  &__cell
    display: flex
    min-width: 0
    container: list-card-cell / inline-size

    > *
      flex: 1 1 auto
</style>
