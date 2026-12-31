<template>
  <div
    v-if="buckets.length > 1"
    role="group"
    class="product-variant-condition"
    :aria-label="$t('product.variants.condition')"
  >
    <button
      v-for="option in buckets"
      :key="option"
      type="button"
      class="product-variant-condition__option"
      :class="{
        'product-variant-condition__option--active': option === bucket,
      }"
      :aria-pressed="option === bucket"
      @click="emit('choose', option)"
    >
      {{ $t(`product.hero.offerConditions.${option}`) }}
    </button>
  </div>
  <p v-else-if="buckets.length" class="product-variant-condition__single">
    {{ $t(`product.variants.prices.${bucket}`) }}
  </p>
</template>

<script setup lang="ts">
import type { OfferBucket } from '~~/shared/utils/offer-condition'

/**
 * State of the prices of the swatches and of the grid (GOU-5764): a choice when the model is sold new and second-hand,
 * its name otherwise. `v-btn` gives no `aria-pressed` inside a `v-btn-toggle`, hence plain buttons.
 */
defineProps<{ buckets: OfferBucket[]; bucket: OfferBucket }>()
const emit = defineEmits<{ choose: [bucket: OfferBucket] }>()
</script>

<style scoped lang="sass">
.product-variant-condition
  display: inline-flex
  align-self: flex-start
  padding: var(--space-4)
  background: rgb(var(--v-theme-surface-sunken))
  border-radius: var(--radius-pill)

  &__option
    min-height: 32px
    padding: 0 var(--space-12)
    font-size: 0.875rem
    font-weight: 600
    color: rgb(var(--v-theme-text-secondary))
    background: none
    border: 1px solid transparent
    border-radius: var(--radius-pill)
    cursor: pointer

    &--active
      color: rgb(var(--v-theme-text-primary))
      background: rgb(var(--v-theme-surface-card))
      border-color: rgb(var(--v-theme-border-control))

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px

  &__single
    margin: 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-secondary))
</style>
