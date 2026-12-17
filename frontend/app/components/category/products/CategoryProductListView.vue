<template>
  <v-list
    class="category-product-list"
    lines="three"
    density="comfortable"
    @click="onListClick"
  >
    <v-list-item
      v-for="(product, index) in products"
      :key="
        product.gtin ?? resolveListProductName(product) ?? `product-${index}`
      "
      class="category-product-list__item"
      :data-list-position="index + 1"
      rounded="lg"
    >
      <template #prepend>
        <v-avatar size="88" rounded="lg">
          <ProductImage
            v-if="resolveImage(product)"
            :src="resolveImage(product)!"
            :alt="
              buildProductImageAlt(product, {
                fallback: resolveListProductName(product),
              }) || $t('category.products.untitledProduct')
            "
            :width="88"
            :height="88"
            sizes="88px"
            class="category-product-list__image"
          />
          <v-icon v-else :icon="mdiImageOffOutline" aria-hidden="true" />
        </v-avatar>
      </template>

      <!--
        Stretched link instead of a link row: the price rows hold their own
        affiliate <a>, and an <a> nested in another <a> is invalid HTML that
        the browser re-parses, breaking hydration of server-rendered lists.
      -->
      <NuxtLink
        v-if="productLink(product)"
        :to="productLink(product)"
        class="category-product-list__overlay-link"
        :aria-label="
          resolveListProductName(product) ||
          $t('category.products.untitledProduct')
        "
        data-test="product-row-link"
        data-list-product-link
      />

      <div class="category-product-list__layout">
        <div class="category-product-list__content">
          <div class="category-product-list__header">
            <h2 class="category-product-list__title">
              {{
                resolveListProductName(product) ||
                (product.gtin
                  ? '#' + product.gtin
                  : $t('category.products.untitledProduct'))
              }}
            </h2>
          </div>

          <ul
            v-if="popularAttributesByProduct(product).length"
            class="category-product-list__attributes"
            role="list"
          >
            <li
              v-for="attribute in popularAttributesByProduct(product)"
              :key="attribute.key"
              class="category-product-list__attribute"
              :class="{
                'category-product-list__attribute--sorted': attribute.isSorted,
              }"
              role="listitem"
            >
              <span class="category-product-list__attribute-label">{{
                attribute.label
              }}</span>
              <span
                class="category-product-list__attribute-separator"
                aria-hidden="true"
                >:</span
              >
              <span class="category-product-list__attribute-value">{{
                attribute.value
              }}</span>
            </li>
          </ul>

          <!-- Sorted field highlight -->
          <div
            v-if="sortedFieldDisplay(product)"
            class="category-product-list__sorted-attribute"
          >
            <span class="category-product-list__sorted-attribute-label">
              {{ sortedFieldDisplay(product)!.label }}:
            </span>
            <span class="category-product-list__sorted-attribute-value">
              {{ sortedFieldDisplay(product)!.value }}
            </span>
          </div>
        </div>

        <div class="category-product-list__prices-column">
          <ProductPriceRows :product="product" />
        </div>

        <div class="category-product-list__score">
          <ImpactScoreNote
            v-if="designV1Enabled"
            size="list"
            v-bind="resolveImpactScoreNote(product)"
          />
          <ImpactScore
            v-else-if="hasImpactScore(product)"
            :score="impactScoreValue(product) ?? 0"
            :max="20"
            size="xs"
            flat
            :v2="resolveImpactScoreV2(product.scores)"
          />
          <span v-else class="category-product-list__score-fallback">
            {{ $t('category.products.notRated') }}
          </span>
        </div>

        <div v-if="hasVertical(product)" class="category-product-list__actions">
          <CompareToggleButton
            :product="product"
            variant="button-icon"
            size="compact"
            appearance="plain"
            class="category-product-list__compare-button"
          />
        </div>
      </div>
    </v-list-item>
  </v-list>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import type {
  AttributeConfigDto,
  FieldMetadataDto,
  ProductCardDto,
} from '~~/shared/api-client'
import ProductImage from '~/components/product/ProductImage.vue'
import { buildProductImageAlt } from '~/utils/images/product-image-alt'
import { mdiImageOffOutline } from '@mdi/js'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import ProductPriceRows from '~/components/product/ProductPriceRows.vue'
import CompareToggleButton from '~/components/shared/ui/CompareToggleButton.vue'
import {
  formatAttributeValue,
  resolvePopularAttributes,
} from '~/utils/_product-attributes'
import { resolvePrimaryImpactScore } from '~/utils/_product-scores'
import {
  isImpactScoreNotRated,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
import { resolveProductShortName } from '~/utils/_product-title-resolver'
import { resolveSortedFieldDisplay } from '~/utils/_sort-attribute-display'
import {
  useListProductClick,
  type ListProductClickContext,
} from '~/composables/useListProductClick'

const props = defineProps<{
  products: ProductCardDto[]
  popularAttributes?: AttributeConfigDto[]
  sortField?: string | null
  fieldMetadata?: Record<string, FieldMetadataDto>
  /** Page context of the `list-product-click` event; none: not tracked. */
  listTracking?: ListProductClickContext | null
}>()

const { trackListProductClick } = useListProductClick()
const onListClick = (event: MouseEvent) => {
  if (props.listTracking) {
    trackListProductClick(event, props.listTracking)
  }
}

const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const { t, n, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()

const popularAttributeConfigs = computed(() => props.popularAttributes ?? [])

const resolveListProductName = (product: ProductCardDto) =>
  resolveProductShortName(product, locale.value)

const resolveImage = (product: ProductCardDto) => {
  return (
    product.resources?.coverImagePath ??
    product.resources?.externalCover ??
    product.resources?.images?.[0]?.url ??
    undefined
  )
}

const productLink = (product: ProductCardDto) => product.fullSlug ?? undefined

const impactScoreValue = (product: ProductCardDto) =>
  resolvePrimaryImpactScore(product)

// A V2 "not rated" product shows the fallback even when a score is present.
const hasImpactScore = (product: ProductCardDto) =>
  impactScoreValue(product) != null &&
  !isImpactScoreNotRated(resolveImpactScoreV2(product.scores))

type DisplayedAttribute = {
  key: string
  label: string
  value: string
  isSorted?: boolean
}

const popularAttributesByProduct = (
  product: ProductCardDto
): DisplayedAttribute[] => {
  const sortedKey =
    resolveSortedFieldDisplay(
      product,
      props.sortField,
      props.fieldMetadata,
      t,
      n,
      translatePlural
    )?.attributeKey ?? null

  return resolvePopularAttributes(product, popularAttributeConfigs.value)
    .map((attribute): DisplayedAttribute | null => {
      const value = formatAttributeValue(attribute, t, n)

      if (!value) {
        return null
      }

      return {
        key: attribute.key,
        label: attribute.label,
        value,
        isSorted: attribute.key === sortedKey,
      }
    })
    .filter((attribute): attribute is DisplayedAttribute => attribute != null)
}

const hasVertical = (product: ProductCardDto) => {
  return !!product.fullSlug?.trim()
}

const sortedFieldDisplay = (
  product: ProductCardDto
): { label: string; value: string } | null => {
  const display = resolveSortedFieldDisplay(
    product,
    props.sortField,
    props.fieldMetadata,
    t,
    n,
    translatePlural
  )

  if (!display) {
    return null
  }

  if (
    display.key === ECOSCORE_RELATIVE_FIELD ||
    display.key === 'price.minPrice.price'
  ) {
    return null
  }

  if (display.attributeKey) {
    const isVisible = popularAttributesByProduct(product).some(
      attribute => attribute.key === display.attributeKey
    )

    if (isVisible) {
      return null
    }
  }

  return {
    label: display.label,
    value: display.value,
  }
}
</script>

<style scoped lang="sass">
.category-product-list
  background: transparent
  display: flex
  flex-direction: column
  gap: var(--space-8)

  :deep(.v-list-item__prepend)
    align-self: center

  // The row follows the width left to it, not the viewport: the 1 200 px page column of the
  // DA v1 leaves 722 px at 1440 px (GOU-4073).
  :deep(.v-list-item__content)
    container: category-product-row / inline-size

  &__item
    position: relative
    background: rgb(var(--v-theme-surface-page))
    border: 1px solid rgba(var(--v-theme-border-subtle), 0.22)
    border-radius: var(--radius-card, 8px)
    margin-bottom: 0
    padding: var(--space-12) var(--space-12)
    min-height: 128px
    transition: border-color var(--duration-medium) var(--ease-standard), box-shadow var(--duration-medium) var(--ease-standard)

    &:hover
      border-color: rgba(var(--v-theme-border-subtle), 0.45)
      box-shadow: var(--shadow-2, 0 10px 24px -20px rgba(21, 46, 73, 0.22))

  &__overlay-link
    position: absolute
    inset: 0
    z-index: 1
    border-radius: inherit

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-primary))
      outline-offset: 2px

  &__prices-column,
  &__actions
    position: relative
    z-index: 2

  &__layout
    display: grid
    grid-template-columns: minmax(260px, 1fr)
    align-items: center
    gap: var(--space-12)
    width: 100%

    // From 992 px: content on a first line, then prices, score and compare button; the columns
    // below when the row is wide enough. Under 992 px the single column stays as it was.
    @media (min-width: 992px)
      grid-template-columns: minmax(0, 1fr) auto auto

      // Compact columns sized to their content (prices about 200 px, score 106, button 116),
      // the title keeping at least 240 px.
      @container category-product-row (min-width: 700px)
        grid-template-columns: minmax(240px, 1fr) auto auto auto

      // Sum of the minimums of the wide columns and their three gaps.
      @container category-product-row (min-width: 774px)
        grid-template-columns: minmax(300px, 1fr) minmax(190px, 240px) minmax(132px, 160px) minmax(116px, auto)

  &__content
    display: flex
    flex-direction: column
    gap: var(--space-8)
    min-width: 0

    @media (min-width: 992px)
      grid-column: 1 / -1

      @container category-product-row (min-width: 700px)
        grid-column: auto

  &__header
    display: flex
    gap: var(--space-12)
    align-items: center

  &__title
    margin: 0
    font-weight: 600
    font-size: 1rem
    line-height: 1.3
    color: rgb(var(--v-theme-text-primary))
    flex: 1 1 auto
    min-width: 0
    display: -webkit-box
    overflow: hidden
    -webkit-line-clamp: 2
    -webkit-box-orient: vertical

  &__meta
    display: flex
    gap: var(--space-16)
    flex-wrap: wrap
    font-size: 0.82rem
    color: rgb(var(--v-theme-text-secondary))

  &__prices-column
    display: flex
    flex-direction: column
    justify-content: center
    width: auto
    min-width: 0

  &__status
    display: inline-flex
    align-items: center
    gap: var(--space-8)
    font-size: 0.82rem
    color: rgb(var(--v-theme-text-secondary))

  &__status-text
    font-weight: 400
    color: rgb(var(--v-theme-text-primary))

  &__offers
    display: inline-flex
    align-items: center
    gap: var(--space-4)

  &__score
    display: flex
    align-items: center
    justify-content: center
    width: auto
    min-width: 0

  &__actions
    display: flex
    align-items: center
    justify-content: flex-end
    gap: var(--space-8)

  &__score-fallback
    font-size: 0.82rem
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__attributes
    display: flex
    flex-wrap: wrap
    gap: var(--space-4) var(--space-12)
    margin: 0
    padding: 0
    list-style: none

  &__attribute
    display: flex
    gap: var(--space-4)
    align-items: baseline
    font-size: 0.82rem

  &__attribute-label
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__attribute-separator
    color: rgb(var(--v-theme-text-secondary))
    font-weight: 600

  &__attribute-value
    color: rgb(var(--v-theme-text-secondary))

  &__attribute--sorted
    .category-product-list__attribute-label,
    .category-product-list__attribute-value
      font-weight: 700
      color: rgb(var(--v-theme-text-primary))

  &__sorted-attribute
    margin-top: var(--space-4)
    display: inline-flex
    gap: var(--space-4)
    align-items: baseline
    font-size: 0.88rem

  &__sorted-attribute-label
    font-weight: 600
    color: rgb(var(--v-theme-text-secondary))

  &__sorted-attribute-value
    font-weight: 700
    color: rgb(var(--v-theme-text-primary))

  &__compare-button
    justify-self: end

@media (max-width: 991px)
  .category-product-list
    :deep(.v-list-item__prepend)
      margin-inline-end: var(--space-12)

    &__item
      min-height: 0

    &__layout
      align-items: start

    &__prices-column,
    &__score,
    &__actions
      justify-content: flex-start
</style>
