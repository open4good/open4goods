<template>
  <p
    v-if="text"
    class="product-factual-summary text-body-1 mb-0"
    :data-template-version="templateVersion"
  >
    {{ text }}
  </p>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PropType } from 'vue'
import type { ProductFactualSummaryDto } from '~~/shared/api-client'

/**
 * Factual summary of the product, built by front-api from the product data
 * (SEO lot I.8, GOU-2802). Rendered as a plain paragraph in the server HTML:
 * no ClientOnly, no lazy loading, nothing when front-api returns no summary.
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
  color: rgb(var(--v-theme-text-neutral-secondary));
}
</style>
