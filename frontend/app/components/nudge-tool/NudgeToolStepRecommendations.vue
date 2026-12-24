<template>
  <div class="nudge-step-recos">
    <!-- Header removed, moved to Wizard -->

    <div v-if="showSkeleton" class="py-4">
      <v-skeleton-loader type="image, article" class="mb-4" />
      <v-skeleton-loader type="image, article" />
    </div>
    <div
      v-else
      :class="{ 'nudge-step-recos__outdated': loading }"
      :inert="loading"
      :aria-busy="loading"
    >
      <CategoryProductCardGrid
        v-if="hasProducts"
        :products="products.slice(0, 10)"
        :popular-attributes="popularAttributes"
      />
      <p v-else class="nudge-step-recos__empty">
        {{ $t('nudge-tool.steps.recommendations.empty') }}
      </p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AttributeConfigDto, ProductCardDto } from '~~/shared/api-client'
import CategoryProductCardGrid from '~/components/category/products/CategoryProductCardGrid.vue'

const props = withDefaults(
  defineProps<{
    products?: ProductCardDto[]
    popularAttributes?: AttributeConfigDto[]
    loading?: boolean
    // During a new search, keeps the former products, greyed, instead of a skeleton that is not as high (GOU-5062).
    keepProducts?: boolean
  }>(),
  {
    products: () => [],
    popularAttributes: () => [],
    loading: false,
    keepProducts: false,
  }
)

const products = computed(() => props.products)
const popularAttributes = computed(() => props.popularAttributes)
const loading = computed(() => props.loading)
const hasProducts = computed(() => products.value.length > 0)
const showSkeleton = computed(
  () => loading.value && !(props.keepProducts && hasProducts.value)
)
</script>

<style scoped lang="scss">
.nudge-step-recos {
  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 12px;
    margin-bottom: 12px;
  }

  &__title {
    margin: 0;
    font-size: 1.5rem;
    font-weight: 700;
  }

  &__subtitle {
    margin: 0;
    color: rgb(var(--v-theme-text-neutral-secondary));
  }

  &__outdated {
    opacity: 0.5;
  }

  &__empty {
    margin: 16px 0;
    color: rgb(var(--v-theme-text-neutral-secondary));
  }
}
</style>
