<template>
  <v-row
    class="category-product-card-grid"
    :class="[
      `category-product-card-grid--size-${normalizedSize}`,
      `category-product-card-grid--variant-${variant}`,
      { 'category-product-card-grid--disabled': isDisabledCategory },
    ]"
  >
    <v-col
      v-for="(product, index) in products"
      :key="
        product.gtin ?? resolveCardProductName(product) ?? `product-${index}`
      "
      cols="12"
      :sm="normalizedSize === 'small' ? 6 : 6"
      :md="normalizedSize === 'small' ? 4 : normalizedSize === 'big' ? 4 : 6"
      :lg="normalizedSize === 'small' ? 3 : normalizedSize === 'big' ? 4 : 4"
      :xl="normalizedSize === 'small' ? 2 : normalizedSize === 'big' ? 4 : 3"
      class="category-product-card-col"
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
        :is-priority="index < 4"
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
}>()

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
</script>

<style scoped lang="sass">
.category-product-card-grid
  margin: 0

  &--disabled
    :deep(.product-card)
      filter: grayscale(1)
      opacity: 0.6

.category-product-card-col
  animation: card-entrance 0.42s cubic-bezier(0.34, 1.56, 0.64, 1) both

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
