<template>
  <component
    :is="href ? NuxtLink : 'span'"
    v-bind="href ? { to: href } : {}"
    class="product-variant-link"
    :class="{
      'product-variant-link--current': choice.current,
      'product-variant-link--no-offer': choice.price === null,
      'product-variant-link--lowest': lowest,
    }"
    :aria-current="choice.current ? 'page' : undefined"
    @click="emit('follow')"
  >
    <slot />
    <span class="d-sr-only">{{ context }}</span>
    <span class="product-variant-link__price" :aria-hidden="true">{{
      choice.price === null ? hint : fromPrice(priceLabel(choice.price))
    }}</span>
    <span class="d-sr-only">{{ description }}</span>
  </component>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { NuxtLink } from '#components'
import type { ProductVariantLineDto } from '~~/shared/api-client'
import type { OfferBucket } from '~~/shared/utils/offer-condition'
import type { VariantChoice } from '~/utils/_product-variants'
import { variantPrice } from '~/utils/_variant-buckets'

/**
 * A swatch, a capacity button or a cell of the grid of a phone (GOU-5764): a link named by its colour, its capacity and
 * its price with its state. Without offer it is dotted, and its name says which variant it opens.
 */
const props = defineProps<{
  choice: VariantChoice
  lines: ProductVariantLineDto[]
  bucket: OfferBucket
  /** What the visible name leaves out: the capacity of a swatch, the colour of a button. */
  context: string
  /** Text in place of the price of a variant without offer. */
  hint: string
  /** Lowest price of its capacity. */
  lowest?: boolean
  /** Whether the price stands for several variants: "from". */
  from?: boolean
}>()
const emit = defineEmits<{ follow: [] }>()

const { t } = useI18n()
const { lineLabel, colorLabel, priceLabel, priceText } = useVariantLabels()

const href = computed(() => props.choice.target.variant.fullSlug)

const fromPrice = (price: string) =>
  props.from ? t('product.variants.from', { price }) : price

const description = computed(() => {
  const { choice, bucket } = props
  if (choice.price !== null) {
    const price = fromPrice(priceText(choice.price, bucket))
    return props.lowest ? `${price}, ${t('product.variants.lowest')}` : price
  }
  const noOffer = t(`product.variants.noOfferOf.${bucket}`)
  if (!choice.redirected) {
    return noOffer
  }
  const { variant, line } = choice.target
  const target = [
    colorLabel(variant.colorLabel ?? ''),
    lineLabel(line, props.lines),
    priceText(variantPrice(variant, bucket)!, bucket),
  ].join(', ')
  return `${noOffer}. ${t('product.variants.nearest', { target })}`
})
</script>

<style scoped lang="sass">
.product-variant-link
  display: flex
  color: rgb(var(--v-theme-text-primary))
  text-decoration: none
  background: rgb(var(--v-theme-surface-card))
  border: 1px solid rgb(var(--v-theme-border-control))
  border-radius: var(--radius-control)

  &--lowest
    font-weight: 700
    color: rgb(var(--v-theme-state-success-text))
    background: rgb(var(--v-theme-state-success-bg))

  &--no-offer
    color: rgb(var(--v-theme-text-secondary))
    border-style: dashed

  // The ring adds to the border: no size changes with the selection.
  &--current
    border-color: rgb(var(--v-theme-action-secondary))
    box-shadow: inset 0 0 0 1px rgb(var(--v-theme-action-secondary))

  &:hover
    border-color: rgb(var(--v-theme-action-secondary))

  &:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px

  &__price
    font-size: 0.875rem
    font-variant-numeric: tabular-nums
</style>
