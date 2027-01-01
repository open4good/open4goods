<template>
  <!-- Plain HTML, styled below like the `v-card` it was (GOU-5558): the server renders no Vuetify component per card. -->
  <div
    class="product-card"
    :class="[
      `product-card--size-${size}`,
      { 'product-card--disabled': disabled },
    ]"
  >
    <NuxtLink
      :to="resolvedProductLink"
      :rel="linkRel"
      class="product-card__overlay-link"
      data-list-product-link
      :aria-label="resolveCardProductName(product)"
    />
    <!-- Card Header -->
    <div class="product-card__header">
      <!-- Kept empty: it holds the compare button on the right. -->
      <div class="product-card__corner" role="presentation"></div>

      <!-- Actions (Right) -->
      <div class="product-card__actions">
        <CompareToggleButton :product="product" size="compact" />
      </div>
    </div>

    <div class="product-card__media-wrapper">
      <div class="product-card__media">
        <ProductImage
          v-if="resolveImage(product)"
          :src="resolveImage(product)!"
          :alt="imageAlt"
          :width="400"
          :height="300"
          sizes="320px"
          :priority="isPriority"
          class="product-card__image"
        />
        <i
          v-else
          class="v-icon notranslate product-card__image-missing"
          style="font-size: 32px; height: 32px; width: 32px"
          aria-hidden="true"
        >
          <svg
            class="v-icon__svg"
            xmlns="http://www.w3.org/2000/svg"
            viewBox="0 0 24 24"
            role="img"
            aria-hidden="true"
          >
            <path :d="mdiImageOffOutline" />
          </svg>
        </i>
      </div>
    </div>

    <div class="product-card__title-wrapper">
      <ProductDesignation
        :product="product"
        variant="card"
        :title-tag="titleTag"
        title-class="product-card__title"
      />
      <ProductLineColors
        class="product-card__colors"
        :product="product"
        :name="resolveCardProductName(product)"
        :nofollow-links="nofollowLinks"
      />
      <!-- DA v1: the note sits under the title, before the price (note-et-score.md § 2). -->
      <ImpactScoreNote class="product-card__note" size="card" v-bind="note" />
    </div>

    <div class="product-card__body">
      <div class="product-card__body-content">
        <div
          v-if="popularAttributesByProduct.length"
          class="product-card__attributes"
          role="list"
        >
          <span
            v-for="attribute in popularAttributesByProduct"
            :key="attribute.key"
            class="product-card__attribute"
            :class="{
              'product-card__attribute--sorted': attribute.isSorted,
            }"
            role="listitem"
          >
            <v-icon
              v-if="attribute.icon"
              :icon="attribute.icon"
              size="14"
              class="me-1 product-card__attribute-icon"
            />
            <span class="product-card__attribute-value">
              {{ attribute.value }}
            </span>
          </span>
        </div>

        <!-- Sorted field highlight -->
        <div
          v-if="shouldShowSortedField && sortedFieldDisplay"
          class="product-card__sorted-attribute"
        >
          <span class="product-card__sorted-attribute-label">
            {{ sortedFieldDisplay.label }}:
          </span>
          <span class="product-card__sorted-attribute-value">
            {{ sortedFieldDisplay.value }}
          </span>
        </div>
      </div>
    </div>

    <!-- Microtable Pricing Layout -->
    <div class="product-card__pricing-table">
      <ProductPriceRows :product="product" :nofollow-links="nofollowLinks" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type {
  AttributeConfigDto,
  FieldMetadataDto,
  ProductCardDto,
  ProductDto,
} from '~~/shared/api-client'
import ProductImage from '~/components/product/ProductImage.vue'
import { buildProductImageAlt } from '~/utils/images/product-image-alt'
import { mdiImageOffOutline } from '@mdi/js'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import CompareToggleButton from '~/components/shared/ui/CompareToggleButton.vue'
import ProductDesignation from '~/components/product/ProductDesignation.vue'
import ProductLineColors from '~/components/product/ProductLineColors.vue'
import ProductPriceRows from '~/components/product/ProductPriceRows.vue'
import {
  formatAttributeValue,
  resolvePopularAttributes,
} from '~/utils/_product-attributes'
import { resolveProductCardName } from '~/utils/_product-title-resolver'
import { resolveSortedFieldDisplay } from '~/utils/_sort-attribute-display'

const props = withDefaults(
  defineProps<{
    product: ProductDto | ProductCardDto
    popularAttributes?: AttributeConfigDto[]
    sortField?: string | null
    fieldMetadata?: Record<string, FieldMetadataDto>
    size?: 'small' | 'medium' | 'big'
    maxAttributes?: number
    showAttributeIcons?: boolean
    disabled?: boolean
    nofollowLinks?: boolean
    isPriority?: boolean
    /** Product type label used in the image alt (« Lave-linge »). */
    productType?: string | null
  }>(),
  {
    popularAttributes: () => [],
    sortField: null,
    fieldMetadata: () => ({}),
    size: 'medium',
    maxAttributes: undefined,
    showAttributeIcons: true,
    disabled: false,
    nofollowLinks: false,
    isPriority: false,
    productType: null,
  }
)

const note = computed(() => resolveImpactScoreNote(props.product))

const { t, n, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()

const resolveCardProductName = (product: ProductDto | ProductCardDto) =>
  resolveProductCardName(product, locale.value)

const popularAttributeConfigs = computed(() => props.popularAttributes ?? [])

const titleTag = computed(() => (props.size === 'big' ? 'h4' : 'h5'))

const linkRel = computed(() => (props.nofollowLinks ? 'nofollow' : undefined))

const imageAlt = computed(
  () =>
    buildProductImageAlt(props.product, {
      productType: props.productType,
      fallback: resolveCardProductName(props.product),
    }) || t('category.products.untitledProduct')
)

const resolveImage = (product: ProductDto | ProductCardDto) => {
  return (
    product.resources?.coverImagePath ??
    product.resources?.externalCover ??
    product.resources?.images?.[0]?.url ??
    undefined
  )
}

const resolvedProductLink = computed(() => props.product.fullSlug ?? undefined)

type DisplayedAttribute = {
  key: string
  label: string
  value: string
  icon?: string | null
  isSorted?: boolean
}

const sortedFieldDisplay = computed(() =>
  resolveSortedFieldDisplay(
    props.product,
    props.sortField,
    props.fieldMetadata,
    t,
    n,
    translatePlural
  )
)

const sortedAttributeKey = computed(
  () => sortedFieldDisplay.value?.attributeKey ?? null
)

const popularAttributesByProduct = computed<DisplayedAttribute[]>(() => {
  const attributes = resolvePopularAttributes(
    props.product,
    popularAttributeConfigs.value
  )
  const entries: DisplayedAttribute[] = []

  attributes.forEach(attribute => {
    const value = formatAttributeValue(attribute, t, n, locale.value)

    if (!value) {
      return
    }

    entries.push({
      key: attribute.key,
      label: attribute.label,
      value,
      icon: props.showAttributeIcons ? (attribute.icon ?? null) : null,
      isSorted: attribute.key === sortedAttributeKey.value,
    })
  })

  // In small mode, limit attributes even more strictly if not specified
  const effectiveMax = props.maxAttributes ?? (props.size === 'small' ? 2 : 3)

  return entries.slice(0, effectiveMax)
})

const shouldShowSortedField = computed(() => Boolean(sortedFieldDisplay.value))
</script>

<style scoped lang="sass">
.product-card
    // What the `v-card` (rounded xl, elevated, hover) gave the card and the rules below do not override (GOU-5558).
    padding: 0
    border-radius: 24px
    overflow-wrap: break-word
    z-index: 0
    cursor: pointer
    color: color-mix(in srgb, rgb(var(--v-theme-on-surface)) calc(var(--v-high-emphasis-opacity) * 100%), transparent)
    height: 100%
    display: flex
    flex-direction: column
    text-decoration: none
    transition: transform 0.3s cubic-bezier(0.34, 1.56, 0.64, 1), box-shadow 0.3s ease, border-color 0.3s ease
    position: relative
    background: rgb(var(--v-theme-surface-glass))
    overflow: hidden
    border: 1px solid rgba(var(--v-theme-border-primary), 0.15)
    box-shadow: 0 10px 30px -15px rgba(var(--v-theme-shadow-primary-600), 0.15)

    // Shadows of `v-card--hover`, swapped on hover: only their rounded corners show past `overflow: hidden`.
    &::before,
    &::after
        content: ""
        display: block
        position: absolute
        inset: 0
        border-radius: inherit
        pointer-events: none
        transition: inherit

    &::before
        z-index: -1
        opacity: 1
        box-shadow: 0 1px 2px 0 rgba(var(--v-shadow-color), var(--v-shadow-key-opacity, 0.3)), 0 1px 3px 1px rgba(var(--v-shadow-color), var(--v-shadow-ambient-opacity, 0.15))

    &::after
        z-index: 1
        opacity: 0
        box-shadow: 0 1px 3px 0 rgba(var(--v-shadow-color), var(--v-shadow-key-opacity, 0.3)), 0 4px 8px 3px rgba(var(--v-shadow-color), var(--v-shadow-ambient-opacity, 0.15))

    &:hover::before
        opacity: 0

    &:hover::after
        opacity: 1

    &__overlay-link
        position: absolute
        inset: 0
        z-index: 1
        outline: none /* Focus ring handled by card or custom */


    &:hover
        transform: translateY(-6px)
        box-shadow: 0 20px 40px -20px rgba(var(--v-theme-shadow-primary-600), 0.3)
        border-color: rgba(var(--v-theme-primary), 0.4)

    &--disabled
        filter: grayscale(1)
        opacity: 0.6

    &__media-wrapper
        position: relative
        overflow: hidden
        background: #fff
        /* Responsive sizing logic */
        aspect-ratio: 4/3
        min-height: 140px /* preventing too small images on mobile */
        max-height: 240px
        display: flex
        align-items: center
        justify-content: center

    &__media
        width: 100%
        height: 100%
        position: relative

    &__image
        width: 100%
        height: 100%
        transition: transform 0.3s ease
        object-fit: contain
        padding: 1rem /* Add some breathing room */
        mix-blend-mode: multiply
        background: #fff

    &__image-missing
        opacity: 0.4

    /* Hover effect on image */
    &:hover &__image
        transform: scale(1.08) rotate(1deg)

    &__header
        display: flex
        align-items: flex-start
        justify-content: space-between
        pointer-events: none /* let clicks pass through to image link */
        padding: 0
        z-index: 2 /* Above overlay */

    &__corner
        /* pointer-events: auto - corner fallback might not need pointer events, but keep if needed */

    &__actions
        pointer-events: auto
        position: relative /* Ensure z-index works */
        z-index: 2
        margin: 0.5rem 0.5rem 0 0 /* top right spacing */
        display: inline-flex
        align-items: center
        gap: 0.4rem

    &__body
        display: flex
        flex-direction: column
        align-items: center
        gap: 0.25rem
        padding: 0 0.75rem 0.75rem
        flex: 1 0 auto

    // Content box of the former `v-card-item`: centred, as wide as its attributes.
    &__body-content
        align-self: center
        overflow: hidden

    &__title-wrapper
        padding: 0 0.75rem 0.5rem

    &__note
        margin-top: 6px

    &__colors
        margin-top: 4px

    &__title
        font-size: 0.85rem
        font-weight: 700
        color: rgb(var(--v-theme-text-primary))
        margin: 0
        line-height: 1.2
        white-space: nowrap
        overflow: hidden
        text-overflow: ellipsis

    &__attributes
        display: flex
        flex-wrap: wrap
        justify-content: center
        gap: 0.35rem
        margin: 0.25rem 0

    &__sorted-attribute
        display: flex
        justify-content: center
        align-items: center
        gap: 0.25rem
        margin-top: 0.5rem
        font-size: 1.2em
        line-height: 1.2

    &__sorted-attribute-label
        font-weight: 600
        color: rgb(var(--v-theme-text-secondary))

    &__sorted-attribute-value
        font-weight: 700
        color: rgb(var(--v-theme-text-primary))

    // Pill of the former `v-chip` (x-small, flat).
    &__attribute
        display: inline-flex
        align-items: center
        position: relative
        overflow: hidden
        min-width: 0
        max-width: 100%
        height: 20px
        padding: 0 8px
        border-radius: 9999px
        font-size: 0.75rem
        white-space: nowrap
        vertical-align: middle
        text-decoration: none
        background: rgba(var(--v-theme-surface-primary-080), 0.5)
        color: rgb(var(--v-theme-text-secondary))
        font-weight: 400
        border: 1px solid rgba(var(--v-theme-border-primary), 0.1)

    &__attribute--sorted
        font-weight: 700
        color: rgb(var(--v-theme-text-primary))
        border-color: rgba(var(--v-theme-border-primary-strong), 0.4)

    &__pricing-table
        display: flex
        flex-direction: column
        gap: 0px
        border-top: 1px solid rgba(var(--v-theme-border-primary), 0.15)
        margin-top: auto /* Push to bottom */
        background: rgba(var(--v-theme-surface-default), 0.5)
        backdrop-filter: blur(4px)
        width: 100%
        position: relative /* Ensure z-index works */
        z-index: 2 /* External links need to be clickable above overlay */

/* Size variants */
.product-card
    &--size-small
        border-radius: 12px

        .product-card__media-wrapper
            min-height: 120px
            max-height: 180px

        .product-card__body
            padding: 0.75rem
            gap: 0.5rem

        .product-card__title
            font-size: 0.9rem

    &--size-big
        .product-card__media-wrapper
            min-height: 200px
            max-height: 320px

        .product-card__title
            font-size: 1rem
</style>
