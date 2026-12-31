<template>
  <ul
    v-if="colors.length > 1"
    class="product-line-colors"
    :aria-label="$t('category.lines.colors')"
  >
    <li v-for="color in colors" :key="color.gtin">
      <NuxtLink
        :to="color.fullSlug"
        :rel="nofollowLinks ? 'nofollow' : undefined"
        class="product-line-colors__link"
        :aria-label="
          $t('category.lines.colorLink', { name, color: color.label })
        "
        data-list-product-link
      >
        <ProductColorSwatch
          :color="color.color"
          :shade="color.shade"
          :label="color.label"
        />
      </NuxtLink>
    </li>
  </ul>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import ProductColorSwatch from '~/components/product/ProductColorSwatch.vue'

/**
 * Colours of the line that a card stands for (GOU-5763), one swatch per colour name, each leading to its page. Nothing
 * without at least two, so nothing on a card that is one page.
 */
const props = defineProps<{
  product: ProductDto | ProductCardDto
  /** Name of the line on the card, read before the colour by a screen reader. */
  name: string
  nofollowLinks?: boolean
}>()

const colors = computed(() =>
  (props.product.offers?.line?.colors ?? []).flatMap(
    ({ gtin, color, shade, label, fullSlug }) =>
      gtin && fullSlug
        ? [
            {
              gtin,
              fullSlug,
              color: color ?? null,
              shade,
              label: label ?? color ?? '',
            },
          ]
        : []
  )
)
</script>

<style scoped lang="sass">
.product-line-colors
  display: flex
  flex-wrap: wrap
  gap: var(--space-4)
  // The dots, smaller than their links, line up with the name.
  margin: 0 0 0 -0.25rem
  padding: 0
  list-style: none
  // Above the link that covers the whole card.
  position: relative
  z-index: 2
  width: fit-content
  max-width: 100%

  &__link
    display: flex
    align-items: center
    justify-content: center
    min-width: 1.75rem
    min-height: 1.75rem
    border-radius: 50%

    &:hover
      background: rgb(var(--v-theme-surface-sunken))

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 1px
</style>
