<template>
  <div
    v-if="view && (axes.length || otherPages.length)"
    class="product-variants"
    data-test="product-variants"
  >
    <ProductVariantCondition
      v-if="axes.length"
      :buckets="hasTabs ? [bucket] : buckets"
      :bucket="bucket"
      @choose="chooseBucket"
    />
    <nav
      v-for="axis in axes"
      :key="axis.name"
      :aria-label="axis.title"
      :data-test="`product-variants-${axis.name}`"
    >
      <p class="product-variants__title">{{ axis.title }}</p>
      <ul class="product-variants__list" role="list">
        <li v-for="(option, index) in axis.options" :key="index">
          <ProductVariantLink
            class="product-variants__option"
            :choice="option.choice"
            :lines="view.lines"
            :bucket="bucket"
            :context="option.context"
            :hint="option.hint"
            @follow="chooseBucket(bucket)"
          >
            <span class="product-variants__name">
              <ProductColorSwatch
                v-if="option.color"
                :color="option.color.code"
                :shade="option.color.shade"
                :label="option.label"
                aria-hidden="true"
              />
              {{ option.label }}
            </span>
          </ProductVariantLink>
        </li>
      </ul>
    </nav>
    <ProductVariantOtherPage
      v-for="other in otherPages"
      :key="other.bucket"
      :view="other.view"
      :bucket="other.bucket"
      @follow="chooseBucket(other.bucket)"
    />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import {
  buildVariantView,
  type VariantChoice,
  type VariantColor,
} from '~/utils/_product-variants'
import ProductColorSwatch from '~/components/product/ProductColorSwatch.vue'
import ProductVariantCondition from '~/components/product/ProductVariantCondition.vue'
import ProductVariantLink from '~/components/product/ProductVariantLink.vue'
import ProductVariantOtherPage from '~/components/product/ProductVariantOtherPage.vue'

/**
 * Capacities and colours of a phone at the top of its page, each with its price (ADR 0031, § 5, GOU-5764): the
 * capacities in the colour of the page, the colours in its capacity. An axis with a single value is not shown.
 * A model sold new and second-hand has its choice of state here only when the buy box has no tabs, which make the same one.
 */
const props = defineProps<{ product: ProductDto }>()

const { t } = useI18n()
const { bucket, buckets, chooseBucket } = useVariantBucket(() => props.product)
const { lineLabel, colorLabel } = useVariantLabels()

/** As the buy box, which has one tab per state with an offer. */
const hasTabs = computed(() => {
  const { bestNewOffer, bestOccasionOffer } = props.product.offers ?? {}
  return [bestNewOffer, bestOccasionOffer].every(
    offer => typeof offer?.price === 'number'
  )
})

const view = computed(() =>
  buildVariantView(props.product.base?.variants, bucket.value)
)

/**
 * Another page of this colour and capacity, in the state shown. In both states without tabs or without swatches: the
 * other state would show nowhere at the top of the page. Always in one order: nothing moves with the state.
 */
const otherPages = computed(() =>
  (axes.value.length && hasTabs.value ? [bucket.value] : buckets.value).flatMap(
    state => {
      const other = buildVariantView(props.product.base?.variants, state)
      return other?.otherPage ? [{ bucket: state, view: other }] : []
    }
  )
)

interface Option {
  label: string
  color?: VariantColor
  choice: VariantChoice
  context: string
  hint: string
}

const axes = computed(() => {
  if (!view.value) {
    return []
  }
  const { lines, colors, currentLine, currentColor } = view.value
  const capacities: Option[] = lines.map((line, index) => {
    const choice = view.value!.lineChoices[index]!
    return {
      label: lineLabel(line, lines),
      choice,
      context: `, ${colorLabel(currentColor)}, `,
      hint: t(
        choice.redirected && choice.target.line === line
          ? 'product.variants.otherColor'
          : 'product.variants.noOffer'
      ),
    }
  })
  const swatches: Option[] = colors.map((color, index) => {
    const choice = view.value!.colorChoices[index]!
    return {
      label: colorLabel(color.key),
      color,
      choice,
      context: `, ${lineLabel(currentLine, lines)}, `,
      hint: t(
        choice.redirected &&
          (choice.target.variant.colorLabel ?? '') === color.key
          ? 'product.variants.otherCapacity'
          : 'product.variants.noOffer'
      ),
    }
  })
  return [
    {
      name: 'capacity',
      title: t('product.variants.capacity'),
      options: capacities,
    },
    { name: 'color', title: t('product.variants.color'), options: swatches },
  ].filter(({ options }) => options.length > 1)
})
</script>

<style scoped lang="sass">
.product-variants
  display: flex
  flex-direction: column
  gap: var(--space-12)

  &__title
    margin: 0 0 var(--space-8)
    font-size: 0.875rem
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))

  &__list
    display: grid
    // Three columns on a 360 px screen
    grid-template-columns: repeat(auto-fill, minmax(6.25rem, 1fr))
    gap: var(--space-8)
    margin: 0
    padding: 0
    list-style: none

    @media (min-width: 600px)
      grid-template-columns: repeat(auto-fill, minmax(8rem, 1fr))

  &__option
    flex-direction: column
    justify-content: space-between
    gap: var(--space-4)
    height: 100%
    min-height: 56px
    padding: var(--space-8)

  &__name
    display: flex
    align-items: center
    gap: var(--space-8)
    font-size: 0.875rem
    font-weight: 600
    overflow-wrap: anywhere
</style>
