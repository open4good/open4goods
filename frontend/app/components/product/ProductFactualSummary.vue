<template>
  <ProductDescriptionCard v-if="text">
    <p
      class="product-factual-summary mb-0"
      :data-template-version="templateVersion"
    >
      {{ text }}
    </p>
  </ProductDescriptionCard>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PropType } from 'vue'
import type { ProductFactualSummaryDto } from '~~/shared/api-client'
import ProductDescriptionCard from './ProductDescriptionCard.vue'

/**
 * Factual summary of the product, built by front-api from the product data
 * (SEO lot I.8, GOU-2802): the Nudger text of the "Description" block, in place
 * of the merchant descriptions. In the server HTML: no ClientOnly, no lazy
 * loading, nothing when front-api returns no summary.
 */
const props = defineProps({
  summary: {
    type: Object as PropType<ProductFactualSummaryDto | null | undefined>,
    default: null,
  },
})

const text = computed(() => props.summary?.text?.trim() ?? '')
const templateVersion = computed(
  () => props.summary?.templateVersion ?? undefined
)
</script>

<style scoped>
.product-factual-summary {
  max-width: 72ch;
  color: rgb(var(--v-theme-text-secondary));
}
</style>
