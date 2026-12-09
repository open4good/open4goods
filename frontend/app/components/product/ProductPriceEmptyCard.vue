<template>
  <div
    class="product-price-empty-card d-flex flex-column align-center justify-center text-center pa-6 bg-grey-lighten-5 rounded-lg mb-4"
    style="border: 1px dashed rgba(0, 0, 0, 0.08)"
  >
    <v-icon
      :icon="icon"
      color="grey-lighten-1"
      class="product-price-empty-card__icon mb-2"
    />
    <span
      class="product-price-empty-card__label font-weight-bold text-uppercase text-grey ls-1"
    >
      {{ label }}
    </span>
    <span
      v-if="hint"
      class="product-price-empty-card__hint text-grey-darken-1 mt-1"
      data-testid="price-empty-card-hint"
    >
      {{ hint }}
    </span>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  icon: string
  label: string
  /** Optional secondary line, e.g. the last recorded price and its date. */
  hint?: string | null
}>()
</script>

<style scoped>
/* DA v1 (GOU-4090): the #FAFAFA block stayed light in dark A and its greys fall under AA; surface and texts
   take their roles. */
.v-theme--nudger-v1 .product-price-empty-card,
.v-theme--dark-v1 .product-price-empty-card {
  background-color: rgb(var(--v-theme-surface-sunken)) !important;
  border-color: rgb(var(--v-theme-border-subtle)) !important;
}

.v-theme--nudger-v1 .product-price-empty-card__icon,
.v-theme--dark-v1 .product-price-empty-card__icon {
  color: rgb(var(--v-theme-text-tertiary)) !important;
}

.v-theme--nudger-v1 .product-price-empty-card__label,
.v-theme--dark-v1 .product-price-empty-card__label,
.v-theme--nudger-v1 .product-price-empty-card__hint,
.v-theme--dark-v1 .product-price-empty-card__hint {
  color: rgb(var(--v-theme-text-secondary)) !important;
}
</style>
