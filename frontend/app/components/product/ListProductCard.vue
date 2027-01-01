<template>
  <!--
    List card of DA lot 2, variant B chosen on 17/12 (GOU-4304, GOU-4357): compact row, 96 px image left,
    note under the name, one offer line (the best one, new first), in a right column from 560 px.
  -->
  <article class="list-product-card">
    <NuxtLink
      v-if="product.fullSlug"
      :to="product.fullSlug"
      :rel="nofollowLinks ? 'nofollow' : undefined"
      class="list-product-card__overlay-link"
      :aria-label="name"
      data-list-product-link
    />

    <div class="list-product-card__image">
      <ProductImage
        v-if="image"
        :src="image"
        :alt="imageAlt"
        :width="96"
        :height="96"
        sizes="96px"
        :priority="isPriority"
      />
      <v-icon
        v-else
        :icon="mdiImageOffOutline"
        size="32"
        class="list-product-card__image-missing"
        aria-hidden="true"
      />
    </div>

    <div class="list-product-card__body">
      <component :is="titleTag" class="list-product-card__title">
        {{ name }}
      </component>
      <ProductLineColors
        :product="product"
        :name="name"
        :nofollow-links="nofollowLinks"
      />
      <div class="list-product-card__meta">
        <ImpactScoreNote
          class="list-product-card__note"
          size="list"
          v-bind="note"
        />
        <p v-if="attributesLine" class="list-product-card__attributes">
          {{ attributesLine }}
        </p>
      </div>
    </div>

    <div class="list-product-card__offer">
      <ProductPriceRows
        :product="product"
        :limit="1"
        :nofollow-links="nofollowLinks"
      >
        <!-- Visual duplicate of the card link: out of the tab order and of the accessibility tree. -->
        <template #empty>
          <NuxtLink
            v-if="product.fullSlug"
            :to="product.fullSlug"
            :rel="nofollowLinks ? 'nofollow' : undefined"
            class="list-product-card__see-product"
            tabindex="-1"
            aria-hidden="true"
            data-list-product-link
          >
            {{ $t('category.products.listCard.seeProduct') }}
          </NuxtLink>
        </template>
      </ProductPriceRows>
    </div>

    <div v-if="product.fullSlug" class="list-product-card__compare">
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
import ProductLineColors from '~/components/product/ProductLineColors.vue'
import ProductPriceRows from '~/components/product/ProductPriceRows.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import CompareToggleButton from '~/components/shared/ui/CompareToggleButton.vue'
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
    .map(attribute => formatAttributeValue(attribute, t, n, locale.value))
    .filter(Boolean)
    .slice(0, 3)
    .join(' · ')
)
</script>

<style scoped lang="sass">
// From 560 px the offer line sits under the compare button (top: --space-8, `size="compact"` of
// CompareToggleButton: 2.5rem), 4 px below it, measured from the card padding (GOU-4490).
$offer-under-compare: calc(var(--space-8) + 2.5rem + var(--space-4) - var(--space-12))

.list-product-card
  position: relative
  display: grid
  grid-template-columns: 96px minmax(0, 1fr)
  grid-template-areas: "image body" "offer offer"
  gap: var(--space-8) var(--space-12)
  min-width: 0
  padding: var(--space-12)
  background: rgb(var(--v-theme-surface-card))
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: var(--radius-card)

  &:hover
    border-color: rgb(var(--v-theme-border-control))

  &__overlay-link
    position: absolute
    inset: 0
    z-index: 1
    border-radius: inherit

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px

  &__offer,
  &__compare
    position: relative
    z-index: 2

  // Reserved 96 x 96 box: no layout shift when the image loads.
  &__image
    grid-area: image
    display: flex
    align-items: center
    justify-content: center
    width: 96px
    height: 96px
    overflow: hidden
    border-radius: var(--radius-control)

    :deep(img)
      object-fit: contain

  &__image-missing
    color: rgb(var(--v-theme-text-secondary))

  &__body
    grid-area: body
    display: flex
    flex-direction: column
    justify-content: center
    gap: var(--space-4)
    min-width: 0
    padding-right: var(--space-32)

  &__title
    display: -webkit-box
    margin: 0
    overflow: hidden
    font-size: var(--font-size-body)
    font-weight: 600
    line-height: 1.3
    color: rgb(var(--v-theme-text-primary))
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
    overflow: hidden
    font-size: var(--font-size-caption)
    color: rgb(var(--v-theme-text-secondary))
    text-overflow: ellipsis
    white-space: nowrap

  &__offer
    grid-area: offer
    min-width: 0

  &__see-product
    font-size: var(--font-size-small)
    font-weight: 600
    color: rgb(var(--v-theme-text-link))

  &__compare
    position: absolute
    top: var(--space-8)
    right: var(--space-8)

  // The amount is never shrunk: the merchant name gives way first (ellipsis in ProductPriceRows).
  :deep(.product-price-rows__amount)
    flex-shrink: 0
    font-size: var(--font-size-title-3)

  @container list-product-cell (min-width: 560px)
    grid-template-columns: 96px minmax(0, 1fr) minmax(220px, 280px)
    grid-template-areas: "image body offer"
    align-items: center

    // Top of the row, under the compare button: centred, the line slips under it (GOU-4490).
    .list-product-card__offer
      align-self: start
      margin-top: $offer-under-compare
</style>
