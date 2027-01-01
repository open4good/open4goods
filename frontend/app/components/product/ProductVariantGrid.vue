<template>
  <div
    v-if="view?.grid"
    class="product-variant-grid"
    data-test="product-variant-grid"
  >
    <div class="product-variant-grid__header">
      <h3 :id="titleId" class="product-variant-grid__title">{{ title }}</h3>
      <ProductVariantCondition
        :buckets="buckets"
        :bucket="bucket"
        @choose="chooseBucket"
      />
    </div>
    <div class="product-variant-grid__scroll">
      <table :aria-labelledby="titleId">
        <thead>
          <tr>
            <th scope="col">{{ $t(`product.variants.prices.${bucket}`) }}</th>
            <th v-for="(label, index) in lineLabels" :key="index" scope="col">
              {{ label }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, rowIndex) in view.grid" :key="rowIndex">
            <th scope="row">
              <span v-if="linesOnly">{{
                $t('product.variants.allColors')
              }}</span>
              <span v-else class="product-variant-grid__color">
                <ProductColorSwatch
                  :color="view.colors[rowIndex]!.code"
                  :shade="view.colors[rowIndex]!.shade"
                  :label="colorLabel(view.colors[rowIndex]!.key)"
                  aria-hidden="true"
                />
                {{ colorLabel(view.colors[rowIndex]!.key) }}
              </span>
            </th>
            <td v-for="(choice, index) in row" :key="index">
              <ProductVariantLink
                v-if="choice"
                class="product-variant-grid__cell"
                :choice="choice"
                :lines="view.lines"
                :bucket="bucket"
                :context="cellContext(choice, rowIndex, index)"
                hint="–"
                :from="linesOnly"
                :lowest="
                  choice.price !== null && choice.price === view.lowest[index]
                "
                @follow="chooseBucket(bucket)"
              />
              <span v-else class="product-variant-grid__absent">
                <span aria-hidden="true">–</span>
                <span class="d-sr-only">{{
                  $t('product.variants.absent')
                }}</span>
              </span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <ProductVariantOtherPage
      v-if="!isOtherPageInGrid"
      :view="view"
      :bucket="bucket"
      @follow="chooseBucket(bucket)"
    />
    <p class="product-variant-grid__legend">
      {{
        linesOnly
          ? $t('product.variants.legendLines', { count: variants?.count ?? 0 })
          : $t('product.variants.legend')
      }}
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import { buildVariantView, type VariantChoice } from '~/utils/_product-variants'
import ProductColorSwatch from '~/components/product/ProductColorSwatch.vue'
import ProductVariantCondition from '~/components/product/ProductVariantCondition.vue'
import ProductVariantLink from '~/components/product/ProductVariantLink.vue'
import ProductVariantOtherPage from '~/components/product/ProductVariantOtherPage.vue'

/**
 * Price of every capacity and colour of a phone, in the price section (ADR 0031, § 5, GOU-5764). Only for a model with
 * both axes; beyond 120 variants needed by its cells, one price per capacity.
 */
const props = defineProps<{ product: ProductDto }>()

const { t } = useI18n()
const titleId = useId()
const { bucket, buckets, chooseBucket } = useVariantBucket(() => props.product)
const { lineLabel, colorLabel } = useVariantLabels()

const variants = computed(() => props.product.base?.variants)
const linesOnly = computed(() => Boolean(variants.value?.linesOnly))
const view = computed(() => buildVariantView(variants.value, bucket.value))
const title = computed(() =>
  t(
    linesOnly.value
      ? 'product.variants.gridTitleLines'
      : 'product.variants.gridTitle'
  )
)
/** Without the detail of the colours, the "from" price of a capacity may be the one of the other page. */
const isOtherPageInGrid = computed(() =>
  view.value?.grid
    ?.flat()
    .some(
      choice =>
        choice && !choice.redirected && choice.target === view.value!.otherPage
    )
)
const lineLabels = computed(
  () => view.value?.lines.map(line => lineLabel(line, view.value!.lines)) ?? []
)

/** The colour and capacity the cell stands for: a link is read out of its table too. */
const cellContext = (choice: VariantChoice, row: number, column: number) => {
  const { redirected, target } = choice
  const parts = [lineLabels.value[column]]
  if (!linesOnly.value) {
    parts.unshift(colorLabel(view.value!.colors[row]!.key))
  } else if (!redirected) {
    parts.unshift(colorLabel(target.variant.colorLabel ?? ''))
  }
  return `${parts.join(', ')}, `
}
</script>

<style scoped lang="sass">
.product-variant-grid
  &__header
    display: flex
    flex-wrap: wrap
    align-items: center
    justify-content: space-between
    gap: var(--space-12)
    margin-bottom: var(--space-12)

  &__title
    margin: 0
    font-size: 1.25rem
    font-weight: 700
    color: rgb(var(--v-theme-text-primary))

  // Four capacities or more on a phone: the table scrolls, not the page. Room for the focus ring of the cells.
  // Positioned, or the absolute `d-sr-only` texts of the cells escape it and widen the page (GOU-5979).
  &__scroll
    position: relative
    overflow-x: auto
    margin-inline: calc(-1 * var(--space-4))
    padding: var(--space-4)

  table
    width: 100%
    border-spacing: var(--space-4)
    border-collapse: separate

  th
    font-size: 0.875rem
    font-weight: 600
    color: rgb(var(--v-theme-text-primary))
    text-align: left

  thead th:not(:first-child)
    padding-inline: var(--space-4)
    text-align: right
    white-space: nowrap

  &__color
    display: inline-flex
    align-items: center
    gap: var(--space-8)

  &__cell,
  &__absent
    display: flex
    align-items: center
    justify-content: flex-end
    min-height: 44px
    padding: var(--space-4) var(--space-8)
    white-space: nowrap

    // Three capacities fit a 360 px screen
    @media (max-width: 599px)
      padding-inline: var(--space-4)
      // "à partir de" goes above its price, which has no breaking space
      text-align: right
      white-space: normal

  &__absent
    color: rgb(var(--v-theme-text-secondary))

  &__legend
    margin: var(--space-8) 0 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-secondary))
</style>
