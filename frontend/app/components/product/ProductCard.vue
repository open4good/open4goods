<template>
  <v-card
    class="product-card"
    :class="[
      `product-card--size-${size}`,
      { 'product-card--disabled': disabled },
    ]"
    :rounded="rounded"
    elevation="2"
    hover
  >
    <NuxtLink
      :to="resolvedProductLink"
      :rel="linkRel"
      class="product-card__overlay-link"
      :aria-label="resolveCardProductName(product)"
    />
    <!-- Card Header -->
    <div class="product-card__header">
      <!-- Impact Score (Left) -->
      <!-- Kept empty in DA v1: it holds the compare button on the right. -->
      <div class="product-card__corner" role="presentation">
        <template v-if="!designV1Enabled">
          <ImpactScore
            v-if="hasImpactScore"
            :score="impactScoreValue ?? 0"
            :max="20"
            size="small"
            flat
            :v2="impactScoreV2"
          />
          <span v-else class="product-card__corner-fallback">
            {{ $t('category.products.notRated') }}
          </span>
        </template>
      </div>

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
          sizes="(max-width: 600px) 90vw, (max-width: 1280px) 45vw, 320px"
          :priority="isPriority"
          class="product-card__image"
        />
        <v-icon
          v-else
          :icon="mdiImageOffOutline"
          size="32"
          class="product-card__image-missing"
          aria-hidden="true"
        />
      </div>
    </div>

    <div class="product-card__title-wrapper">
      <ProductDesignation
        :product="product"
        variant="card"
        :title-tag="titleTag"
        title-class="product-card__title"
      />
      <!-- DA v1: the note sits under the title, before the price (note-et-score.md § 2). -->
      <ImpactScoreNote
        v-if="designV1Enabled"
        class="product-card__note"
        size="card"
        v-bind="note"
        :category="verticalPluralName"
      />
    </div>

    <v-card-item class="product-card__body">
      <div
        v-if="popularAttributesByProduct.length"
        class="product-card__attributes"
        role="list"
      >
        <v-chip
          v-for="attribute in popularAttributesByProduct"
          :key="attribute.key"
          size="x-small"
          class="product-card__attribute"
          :class="{
            'product-card__attribute--sorted': attribute.isSorted,
          }"
          variant="flat"
          color="surface-primary-080"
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
        </v-chip>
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
    </v-card-item>

    <!-- Microtable Pricing Layout -->
    <div class="product-card__pricing-table">
      <ProductPriceRows :product="product" />
    </div>
  </v-card>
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
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import CompareToggleButton from '~/components/shared/ui/CompareToggleButton.vue'
import ProductDesignation from '~/components/product/ProductDesignation.vue'
import ProductPriceRows from '~/components/product/ProductPriceRows.vue'
import {
  formatAttributeValue,
  resolvePopularAttributes,
} from '~/utils/_product-attributes'
import { resolvePrimaryImpactScore } from '~/utils/_product-scores'
import {
  isImpactScoreNotRated,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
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
    /** Plural name of the vertical ("lave-linge"), frame of the v1 note level. */
    verticalPluralName?: string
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
    verticalPluralName: '',
  }
)

const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true
const note = computed(() => resolveImpactScoreNote(props.product))

const { t, n, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()

const resolveCardProductName = (product: ProductDto | ProductCardDto) =>
  resolveProductCardName(product, locale.value)

const popularAttributeConfigs = computed(() => props.popularAttributes ?? [])

const titleTag = computed(() => (props.size === 'big' ? 'h4' : 'h5'))

const rounded = computed(() => (props.size === 'small' ? 'lg' : 'xl'))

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

const impactScoreV2 = computed(() => resolveImpactScoreV2(props.product.scores))

const impactScoreValue = computed(() =>
  resolvePrimaryImpactScore(props.product)
)

// A V2 "not rated" product shows the fallback even when a score is present.
const hasImpactScore = computed(
  () =>
    impactScoreValue.value != null &&
    !isImpactScoreNotRated(impactScoreV2.value)
)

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
    const value = formatAttributeValue(attribute, t, n)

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

    &__corner-fallback
        font-size: 0.65rem
        font-weight: 700
        letter-spacing: 0.05em
        text-transform: uppercase
        color: rgba(var(--v-theme-text-secondary), 0.9)
        text-align: center
        line-height: 1.1
        transform: rotate(-12deg)
        margin-top: -4px /* visual tweak */
        margin-left: -4px
        display: inline-block
        padding: 4px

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
        gap: 0.25rem
        padding: 0 0.75rem 0.75rem
        flex-grow: 1

    &__title-wrapper
        padding: 0 0.75rem 0.5rem

    &__note
        margin-top: 6px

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

    &__attribute
        background: rgba(var(--v-theme-surface-primary-080), 0.5) !important
        color: rgb(var(--v-theme-text-secondary)) !important
        font-weight: 400
        border: 1px solid rgba(var(--v-theme-border-primary), 0.1)

    &__attribute--sorted
        font-weight: 700
        color: rgb(var(--v-theme-text-primary)) !important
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
