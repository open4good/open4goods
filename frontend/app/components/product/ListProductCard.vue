<template>
  <!--
    PROTOTYPE GOU-4308, NOT FOR MERGE. One list card for categories, search, guides and
    article widgets, in two variants:
    - a: tile, note in a column left of the image, offers on full-width lines;
    - b: compact row, image left, note under the name, one offer line (right column when wide).
  -->
  <article class="list-card" :class="`list-card--${variant}`">
    <NuxtLink
      :to="product.fullSlug ?? undefined"
      :rel="nofollowLinks ? 'nofollow' : undefined"
      class="list-card__overlay-link"
      :aria-label="name"
    />

    <div class="list-card__media">
      <ImpactScoreNote
        v-if="variant === 'a'"
        class="list-card__note"
        size="card"
        v-bind="note"
      />
      <div class="list-card__image">
        <ProductImage
          v-if="image"
          :src="image"
          :alt="imageAlt"
          :width="variant === 'a' ? 240 : 96"
          :height="variant === 'a' ? 180 : 96"
          :sizes="variant === 'a' ? '240px' : '96px'"
          fit="inside"
          :priority="isPriority"
        />
        <v-icon
          v-else
          :icon="mdiImageOffOutline"
          size="32"
          class="list-card__image-missing"
          aria-hidden="true"
        />
      </div>
    </div>

    <div class="list-card__body">
      <component :is="titleTag" class="list-card__title">{{ name }}</component>
      <div class="list-card__meta">
        <ImpactScoreNote
          v-if="variant === 'b'"
          class="list-card__note"
          size="list"
          v-bind="note"
        />
        <p v-if="attributesLine" class="list-card__attributes">
          {{ attributesLine }}
        </p>
      </div>
    </div>

    <div class="list-card__offer">
      <ProductPriceRows
        v-if="hasOffer"
        :product="product"
        :limit="variant === 'b' ? 1 : undefined"
      />
      <NuxtLink
        v-else
        :to="product.fullSlug ?? undefined"
        class="list-card__see-product"
      >
        {{ $t('category.products.listCard.seeProduct') }}
      </NuxtLink>
    </div>

    <div v-if="product.fullSlug" class="list-card__compare">
      <CompareToggleButton :product="product" size="compact" />
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { mdiImageOffOutline } from '@mdi/js'
import type {
  AttributeConfigDto,
  ProductCardDto,
  ProductDto,
} from '~~/shared/api-client'
import ProductImage from '~/components/product/ProductImage.vue'
import ProductPriceRows from '~/components/product/ProductPriceRows.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import CompareToggleButton from '~/components/shared/ui/CompareToggleButton.vue'
import type { ListCardVariant } from '~/composables/useListCardPrototype'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import { buildProductImageAlt } from '~/utils/images/product-image-alt'
import {
  formatAttributeValue,
  resolvePopularAttributes,
} from '~/utils/_product-attributes'
import { resolveProductCardName } from '~/utils/_product-title-resolver'

const props = withDefaults(
  defineProps<{
    product: ProductDto | ProductCardDto
    variant: ListCardVariant
    popularAttributes?: AttributeConfigDto[]
    titleTag?: 'h2' | 'h3' | 'h4'
    isPriority?: boolean
    nofollowLinks?: boolean
  }>(),
  {
    popularAttributes: () => [],
    titleTag: 'h3',
    isPriority: false,
    nofollowLinks: false,
  }
)

const { t, n, locale } = useI18n()

const name = computed(
  () =>
    resolveProductCardName(props.product, locale.value) ||
    t('category.products.untitledProduct')
)
const note = computed(() => resolveImpactScoreNote(props.product))
const image = computed(
  () =>
    props.product.resources?.coverImagePath ??
    props.product.resources?.externalCover ??
    props.product.resources?.images?.[0]?.url ??
    undefined
)
const imageAlt = computed(
  () =>
    buildProductImageAlt(props.product, { fallback: name.value }) || name.value
)
const attributesLine = computed(() =>
  resolvePopularAttributes(props.product, props.popularAttributes)
    .map(attribute => formatAttributeValue(attribute, t, n))
    .filter(Boolean)
    .slice(0, 3)
    .join(' · ')
)
const hasOffer = computed(() => {
  const offers = props.product.offers
  return !!(
    offers?.bestNewOffer ||
    offers?.bestOccasionOffer ||
    offers?.bestPrice
  )
})
</script>

<style scoped lang="sass">
.list-card
  position: relative
  display: grid
  gap: var(--space-8) var(--space-12)
  padding: var(--space-12)
  min-width: 0
  background: rgb(var(--v-theme-surface-page))
  border: 1px solid rgba(var(--v-theme-border-subtle), 0.22)
  border-radius: var(--radius-card, 8px)

  &:hover
    border-color: rgba(var(--v-theme-border-subtle), 0.45)

  &__overlay-link
    position: absolute
    inset: 0
    z-index: 1
    border-radius: inherit

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-text-link))
      outline-offset: 2px

  &__offer,
  &__compare,
  &__see-product
    position: relative
    z-index: 2

  &__image
    display: flex
    align-items: center
    justify-content: center
    overflow: hidden
    border-radius: var(--radius-control, 6px)
    background: #fff

    :deep(img)
      width: 100%
      height: 100%
      object-fit: contain

  &__image-missing
    color: rgb(var(--v-theme-text-secondary))

  &__body
    display: flex
    flex-direction: column
    gap: var(--space-4)
    min-width: 0

  &__title
    margin: 0
    font-size: 1rem
    font-weight: 600
    line-height: 1.3
    color: rgb(var(--v-theme-text-primary))
    display: -webkit-box
    overflow: hidden
    -webkit-line-clamp: 2
    -webkit-box-orient: vertical

  &__meta
    display: flex
    align-items: center
    gap: var(--space-8)
    min-width: 0

  &__note
    flex-shrink: 0

  &__attributes
    margin: 0
    min-width: 0
    font-size: 0.82rem
    color: rgb(var(--v-theme-text-secondary))
    white-space: nowrap
    overflow: hidden
    text-overflow: ellipsis

  &__see-product
    font-size: 0.9rem
    font-weight: 600
    color: rgb(var(--v-theme-text-link))

  &__compare
    position: absolute
    top: var(--space-8)
    right: var(--space-8)

  // The offer line holds the whole price: the merchant name gives way first, then wraps.
  :deep(.product-price-rows__amount)
    flex-shrink: 0
  // Inside the prose of a guide or an article (`.docs-prose a`), the offer links stay plain.
  :deep(a)
    text-decoration: none

// a: tile. Note column left of the image (fixed 140 px, note-et-score.md § 2), offers below.
.list-card--a
  grid-template-columns: minmax(0, 1fr)
  grid-template-rows: auto 1fr auto
  .list-card__media
    display: grid
    grid-template-columns: 140px minmax(0, 1fr)
    gap: var(--space-8)
    align-items: start
    padding-top: var(--space-32)
  .list-card__image
    height: 150px

// b: compact row. 96 px image, offer line under the row, in a right column from 560 px.
.list-card--b
  grid-template-columns: 96px minmax(0, 1fr)
  grid-template-areas: "media body" "offer offer"
  .list-card__body
    padding-right: var(--space-32)
  :deep(.product-price-rows__amount)
    font-size: 1.15rem
  .list-card__media
    grid-area: media
  .list-card__image
    width: 96px
    height: 96px
  .list-card__body
    grid-area: body
    justify-content: center
  .list-card__offer
    grid-area: offer

  @container list-card-cell (min-width: 560px)
    grid-template-columns: 96px minmax(0, 1fr) minmax(220px, 280px)
    grid-template-areas: "media body offer"
    align-items: center
</style>
