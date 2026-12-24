<template>
  <ProductDescriptionCard v-if="paragraphs.length">
    <div
      class="product-factual-summary"
      :data-template-version="templateVersion"
    >
      <p
        v-for="(paragraph, index) in paragraphs"
        :key="index"
        class="product-factual-summary__paragraph"
      >
        {{ paragraph }}
      </p>
    </div>
  </ProductDescriptionCard>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PropType } from 'vue'
import type { ProductFactualSummaryDto } from '~~/shared/api-client'
import { factualSummaryParagraphs } from '~/utils/_product-factual-summary'
import ProductDescriptionCard from './ProductDescriptionCard.vue'

/**
 * Factual summary of the product, built by front-api from the product data
 * (SEO lot I.8, GOU-2802): the Nudger text of the "Description" block, in place
 * of the merchant descriptions, one <p> per paragraph (GOU-5104). In the server HTML: no ClientOnly, no lazy
 * loading, nothing when front-api returns no summary.
 */
const props = defineProps({
  summary: {
    type: Object as PropType<ProductFactualSummaryDto | null | undefined>,
    default: null,
  },
})

const paragraphs = computed(() => factualSummaryParagraphs(props.summary))
const templateVersion = computed(
  () => props.summary?.templateVersion ?? undefined
)
</script>

<style scoped>
.product-factual-summary {
  max-width: 72ch;
  color: rgb(var(--v-theme-text-secondary));
}

.product-factual-summary__paragraph {
  margin-block: 0 var(--space-12);
}

.product-factual-summary__paragraph:last-child {
  margin-block-end: 0;
}
</style>
