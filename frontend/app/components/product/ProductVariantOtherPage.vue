<template>
  <NuxtLink
    v-if="view.otherPage"
    :to="view.otherPage.variant.fullSlug"
    class="product-variant-other-page"
    data-test="product-variant-other-page"
    @click="emit('follow')"
  >
    {{
      $t('product.variants.otherPage', {
        color: colorLabel(view.currentColor),
        line: lineLabel(view.currentLine, view.lines),
        price: priceText(variantPrice(view.otherPage.variant, bucket)!, bucket),
      })
    }}
  </NuxtLink>
</template>

<script setup lang="ts">
import type { OfferBucket } from '~~/shared/utils/offer-condition'
import type { VariantView } from '~/utils/_product-variants'
import { variantPrice } from '~/utils/_variant-buckets'

/**
 * Link to another page of the colour and capacity read, cheaper or alone in sale (GOU-5764): the swatches and the grid
 * show the page itself in that place.
 */
defineProps<{ view: VariantView; bucket: OfferBucket }>()
const emit = defineEmits<{ follow: [] }>()

const { lineLabel, colorLabel, priceText } = useVariantLabels()
</script>

<style scoped lang="sass">
.product-variant-other-page
  display: inline-flex
  align-items: center
  min-height: 44px
  font-size: 0.875rem
  font-weight: 600
  color: rgb(var(--v-theme-action-secondary))

  &:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px
</style>
