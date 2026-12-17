<template>
  <v-row
    class="category-product-card-grid"
    :class="[
      `category-product-card-grid--size-${normalizedSize}`,
      `category-product-card-grid--variant-${variant}`,
      `category-product-card-grid--layout-${layout}`,
      { 'category-product-card-grid--disabled': isDisabledCategory },
    ]"
    @click="onGridClick"
  >
    <v-col
      v-for="(product, index) in products"
      :key="
        product.gtin ?? resolveCardProductName(product) ?? `product-${index}`
      "
      cols="12"
      v-bind="viewportColumns"
      class="category-product-card-col"
      :data-list-position="index + 1"
      :style="{ animationDelay: `${Math.min(index * 60, 480)}ms` }"
    >
      <ProductCard
        :product="product"
        :popular-attributes="popularAttributes"
        :sort-field="sortField"
        :field-metadata="fieldMetadata"
        :size="normalizedSize"
        :max-attributes="maxAttributes"
        :show-attribute-icons="showAttributeIcons"
        :disabled="isDisabledCategory"
        :nofollow-links="nofollowLinks"
        :is-priority="index < priorityCount"
      />
    </v-col>
  </v-row>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type {
  AttributeConfigDto,
  FieldMetadataDto,
  ProductCardDto,
} from '~~/shared/api-client'
import ProductCard from '~/components/product/ProductCard.vue'
import { resolveProductCardName } from '~/utils/_product-title-resolver'
import {
  useListProductClick,
  type ListProductClickContext,
} from '~/composables/useListProductClick'

const props = defineProps<{
  products: ProductCardDto[]
  popularAttributes?: AttributeConfigDto[]
  sortField?: string | null
  fieldMetadata?: Record<string, FieldMetadataDto>
  size?: 'compact' | 'comfortable' | 'small' | 'medium' | 'big'
  variant?: 'classic' | 'compact-tile'
  maxAttributes?: number
  showAttributeIcons?: boolean
  isCategoryDisabled?: boolean
  nofollowLinks?: boolean
  /**
   * `viewport` (default): columns follow the window breakpoints, for full-width listings.
   * `container`: columns follow the width of the grid itself, for widgets placed in a narrow
   * column (blog article, buying guide).
   */
  layout?: 'viewport' | 'container'
  /**
   * Leading cards rendered as LCP candidates (eager, high fetch priority, preload). Default 4,
   * for a listing at the top of the page. 0 for a widget inside a text: its preloads would
   * compete with the image of the page (GOU-4313).
   */
  priorityCount?: number
  /** Page context of the `list-product-click` event; none: not tracked. */
  listTracking?: ListProductClickContext | null
}>()

const { trackListProductClick } = useListProductClick()
const onGridClick = (event: MouseEvent) => {
  if (props.listTracking) {
    trackListProductClick(event, props.listTracking)
  }
}

const { locale } = useI18n()

const resolveCardProductName = (product: ProductCardDto) =>
  resolveProductCardName(product, locale.value)

// Normalize size prop to small/medium/big
const normalizedSize = computed(() => {
  if (props.size === 'compact') return 'small'
  if (props.size === 'comfortable') return 'medium'
  return props.size ?? 'medium'
})

const variant = computed(() => props.variant ?? 'classic')
const isDisabledCategory = computed(() => props.isCategoryDisabled ?? false)
const layout = computed(() => props.layout ?? 'viewport')
const priorityCount = computed(() => props.priorityCount ?? 4)

const viewportColumns = computed(() => {
  if (layout.value === 'container') return {}
  const size = normalizedSize.value
  return {
    sm: 6,
    md: size === 'medium' ? 6 : 4,
    lg: size === 'small' ? 3 : 4,
    xl: size === 'small' ? 2 : size === 'big' ? 4 : 3,
  }
})
</script>

<style scoped lang="sass">
.category-product-card-grid
  margin: 0

  // Window breakpoints give 4 columns of ~120px in a 552px article column (GOU-3627).
  // Same Vuetify column variable, set from the width of the grid: unlayered, it wins over
  // the `vuetify-components` layer. Thresholds keep each card at least 240px wide.
  &--layout-container
    container-type: inline-size

  &--disabled
    :deep(.product-card)
      filter: grayscale(1)
      opacity: 0.6

.category-product-card-col
  animation: card-entrance var(--duration-long) var(--ease-enter) both

@container (min-width: 504px)
  .category-product-card-grid--layout-container > .category-product-card-col
    --v-col-size: 6

@container (min-width: 900px)
  .category-product-card-grid--layout-container > .category-product-card-col
    --v-col-size: 4

@keyframes card-entrance
  from
    opacity: 0
    transform: translateY(12px) scale(0.97)
  to
    opacity: 1
    transform: translateY(0) scale(1)

@media (prefers-reduced-motion: reduce)
  .category-product-card-col
    animation: none
</style>
