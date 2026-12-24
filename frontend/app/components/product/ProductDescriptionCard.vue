<template>
  <section class="product-descriptions" :aria-labelledby="titleId">
    <h2 :id="titleId" class="product-descriptions__title">
      {{ t('product.hero.description.title') }}
    </h2>
    <slot />
  </section>
</template>

<script setup lang="ts">
import { useId } from 'vue'
import { useI18n } from 'vue-i18n'

/**
 * Titled card of the "Description" block, shared by the Nudger text
 * (`ProductFactualSummary`) and the merchant descriptions
 * (`ProductDescriptionsPanel`): the page shows one or the other.
 */
const { t } = useI18n()
const titleId = useId()
</script>

<style scoped>
.product-descriptions {
  padding: 1.1rem 1.25rem;
  border-radius: 16px;
  background: rgb(var(--v-theme-surface));
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
}

.product-descriptions__title {
  margin: 0 0 0.5rem;
  font-size: 1.1rem;
  font-weight: 700;
  color: rgba(var(--v-theme-on-surface), 0.92);
}
</style>
