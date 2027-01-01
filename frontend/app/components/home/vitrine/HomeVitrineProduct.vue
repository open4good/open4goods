<script setup lang="ts">
// Real product of the "Vitrine" home page (GOU-5946): its cut-out image between the values of its page, read by the
// server in one call (`/api/home/featured-product`). Without product, the capture of a product page and no value.
import { computed } from 'vue'
import { useTheme } from 'vuetify'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { formatPrice } from '~/utils/_product-pricing'
import { themePreferenceFromVuetifyName } from '~~/shared/constants/theme'
import type { HomeFeaturedProduct } from '~~/shared/types/home-featured-product'
import { formatLocalizedDay } from '~~/shared/utils/localized-day'

const { t, n, locale } = useI18n()

// Filled by `pages/index.vue`.
const { data: product } = useNuxtData<HomeFeaturedProduct | null>(
  'home-featured-product'
)

// On a tall phone and on a tablet, the image is in the first screen and is the LCP element. Lazy, it would wait for the
// style sheets; eager everywhere, it would compete with them where it is under the first screen.
useHead({
  link: computed(() =>
    product.value
      ? [
          {
            rel: 'preload',
            as: 'image',
            href: product.value.image.src,
            media: '(max-width: 959.98px) and (min-height: 860px)',
          },
        ]
      : []
  ),
})

const theme = useTheme()
const captureUrl = computed(
  () =>
    `/homepage/gain/nudger-verdict-${themePreferenceFromVuetifyName(theme.global.name.value)}`
)

/** The known values only, in two columns of the same height: an unknown one leaves no room. */
const columns = computed(() => {
  const { energyClass, waterPerCycle, price, warrantyYears, noiseDb } =
    product.value ?? {}
  const keys = [
    'score' as const,
    energyClass && ('energy' as const),
    waterPerCycle && ('water' as const),
    price && ('price' as const),
    warrantyYears && ('warranty' as const),
    noiseDb && ('noise' as const),
  ].filter(key => !!key)
  const half = Math.ceil(keys.length / 2)
  return [keys.slice(0, half), keys.slice(half)].filter(({ length }) => length)
})

/** Same formats as the product page. */
const price = computed(() => {
  const { amount, currency, range } = product.value?.price ?? {}
  if (amount === undefined) return null
  const format = (value: number) => formatPrice(value, n, currency)
  return {
    amount: format(amount),
    range: range && {
      lowest: format(range.lowest),
      highest: format(range.highest),
      position: `${(((amount - range.lowest) / (range.highest - range.lowest)) * 100).toFixed(1)}%`,
    },
  }
})

const source = computed(() => {
  const { name, checkedAt } = product.value ?? {}
  return checkedAt
    ? t('home.vitrine.product.source', {
        name,
        date: formatLocalizedDay(checkedAt, locale.value, {
          day: 'numeric',
          month: 'long',
          year: 'numeric',
        }),
      })
    : name
})
</script>

<template>
  <section class="vitrine-product" aria-labelledby="home-product-title">
    <h2 id="home-product-title" class="vitrine-product__title">
      {{ t('home.solution.v2.title') }}
    </h2>

    <div class="vitrine-product__stage">
      <div class="vitrine-product__figure">
        <div
          class="vitrine-product__shape"
          data-parallax="0.12"
          aria-hidden="true"
        />
        <img
          v-if="product"
          v-bind="product.image"
          :alt="product.name"
          class="vitrine-product__image"
          loading="lazy"
          decoding="async"
          data-parallax="-0.05"
          data-parallax-drift
        />
        <img
          v-else
          :src="`${captureUrl}-1x.webp`"
          :srcset="`${captureUrl}-1x.webp 1x, ${captureUrl}-2x.webp 2x`"
          :alt="t('home.solution.v2.imageAlt')"
          class="vitrine-product__capture"
          width="340"
          height="384"
          loading="lazy"
          decoding="async"
        />
      </div>

      <template v-if="product">
        <ul
          v-for="(keys, index) in columns"
          :key="index"
          class="vitrine-product__values"
        >
          <li v-for="key in keys" :key="key" :data-value="key">
            <ImpactScoreNote
              v-if="key === 'score'"
              class="vitrine-product__note"
              size="header"
              :score="product.score"
              :level="product.level"
              :vertical-id="product.verticalId"
              :better-than-percent="product.betterThanPercent"
              :position="product.firstOf ? 1 : null"
              :rated-count="product.firstOf"
            />
            <template v-else-if="key === 'energy'">
              <strong>
                <span
                  class="vitrine-product__energy"
                  :style="{
                    '--energy': `var(--v-theme-energy-class-${product.energyClass!.charAt(0).toLowerCase()})`,
                  }"
                  >{{ product.energyClass }}</span
                >
              </strong>
              {{ t('home.vitrine.product.energyClass') }}
            </template>
            <template v-else-if="key === 'water'">
              <strong>{{
                t('home.vitrine.product.waterValue', {
                  value: n(product.waterPerCycle!),
                })
              }}</strong>
              {{ t('home.vitrine.product.waterLabel') }}
            </template>
            <template v-else-if="key === 'price'">
              <strong>{{ price!.amount }}</strong>
              {{ t('home.vitrine.product.priceLabel') }}
              <template v-if="price!.range">
                <span class="vitrine-product__gauge" aria-hidden="true">
                  <span :style="{ insetInlineStart: price!.range.position }" />
                </span>
                <span class="vitrine-product__bounds">
                  <span
                    >{{ price!.range.lowest }}
                    <span>{{ t('home.vitrine.product.priceLowest') }}</span>
                  </span>
                  {{ ' ' }}
                  <span
                    >{{ price!.range.highest }}
                    <span>{{ t('home.vitrine.product.priceHighest') }}</span>
                  </span>
                </span>
              </template>
            </template>
            <template v-else-if="key === 'warranty'">
              <strong>{{
                t(
                  'common.count.years',
                  { count: n(product.warrantyYears!) },
                  product.warrantyYears!
                )
              }}</strong>
              {{ t('home.vitrine.product.warrantyLabel') }}
            </template>
            <template v-else>
              <strong>{{
                t('home.vitrine.product.noiseValue', {
                  value: n(product.noiseDb!),
                })
              }}</strong>
              {{ t('home.vitrine.product.noiseLabel') }}
            </template>
          </li>
        </ul>
      </template>
    </div>

    <p v-if="product" class="vitrine-product__source">
      {{ source }}
      <NuxtLink :to="product.path"
        >{{ t('home.vitrine.product.link')
        }}<span class="d-sr-only"> : {{ product.name }}</span></NuxtLink
      >
    </p>
  </section>
</template>

<style scoped lang="sass">
.vitrine-product
  padding: 64px var(--home-vitrine-gutter, 20px) 40px

  &__title
    margin: 0 auto var(--space-32)
    font-size: clamp(30px, 4.4vw, 60px)
    font-weight: 700
    line-height: 1.1
    letter-spacing: -0.02em
    text-align: center
    text-wrap: balance

  &__stage
    display: grid
    grid-template-columns: repeat(2, minmax(0, 1fr))
    // More than the movement of the product under 960 px: neither it nor the shape reaches the values.
    gap: var(--space-32) 20px
    max-width: var(--home-vitrine-width, 1240px)
    margin-inline: auto

  &__figure
    position: relative
    grid-column: 1 / -1
    display: grid
    place-items: center
    padding: 0 50px var(--space-24)

  &__shape
    position: absolute
    inset: 0
    background: rgb(var(--v-theme-gradient-start))
    clip-path: polygon(22% 0, 100% 8%, 80% 100%, 0 86%)

  &__image,
  &__capture
    position: relative
    max-width: 100%
    height: auto

  &__image
    max-height: 340px
    object-fit: contain
    filter: drop-shadow(0 26px 22px rgba(var(--v-theme-shadow-primary-600), 0.3))

  &__capture
    margin-block: var(--space-32) 0
    border-radius: var(--radius-card, 16px)
    box-shadow: var(--shadow-3)

  &__values
    --value-size: clamp(26px, 7.4vw, 30px)
    display: grid
    align-content: start
    gap: 20px
    margin: 0
    padding: 0
    list-style: none
    font-size: 16px
    line-height: 1.5
    overflow-wrap: break-word
    color: rgb(var(--v-theme-text-primary))

    // « Energieeffizienzklasse » is wider than half of a small phone.
    &:lang(de)
      hyphens: auto

    strong
      display: block
      font-size: var(--value-size)
      font-weight: 700
      line-height: 1.1
      letter-spacing: -0.02em

  // The note of the product page, in the width of the column and with the size of the other values.
  &__values &__note
    width: auto

    :deep(.impact-score-note__value)
      font-size: var(--value-size)

  &__energy
    display: inline-block
    min-width: 2em
    padding: 4px 1em 4px 0.45em
    background: rgb(var(--energy))
    color: rgb(var(--v-theme-legacy-gray-ink))
    clip-path: polygon(0 0, calc(100% - 0.55em) 0, 100% 50%, calc(100% - 0.55em) 100%, 0 100%)

  &__gauge
    position: relative
    display: block
    height: 10px
    margin: 14px 11px var(--space-8)
    border-radius: var(--radius-control, 8px)
    background: rgb(var(--v-theme-border-subtle))
    // The marker stays inside the column at both ends, the bar goes up to its edges.
    box-shadow: -11px 0 0 rgb(var(--v-theme-border-subtle)), 11px 0 0 rgb(var(--v-theme-border-subtle))

    > span
      position: absolute
      top: -6px
      width: 22px
      height: 22px
      margin-inline-start: -11px
      border: 4px solid rgb(var(--v-theme-surface-card))
      border-radius: 50%
      background: rgb(var(--v-theme-chart-series))
      box-shadow: 0 0 0 2px rgb(var(--v-theme-text-link))

  &__bounds
    display: flex
    justify-content: space-between
    gap: var(--space-8)
    font-size: 15px
    line-height: 1.3

    > span > span
      display: block

    > span:last-child
      text-align: end

  &__source
    margin: 40px 0 0
    font-size: 15px
    text-align: center
    color: rgb(var(--v-theme-text-secondary))

    a
      color: rgb(var(--v-theme-text-link))
      text-decoration: underline

@media (min-width: 960px)
  .vitrine-product
    padding-block: 120px 90px

    &__title
      margin-bottom: 40px

    &__stage
      --gutter: 28px
      grid-template-columns: minmax(0, 1fr) 380px minmax(0, 1fr)
      column-gap: var(--gutter)
      align-items: center

    &__figure
      grid-area: 1 / 2
      padding: 0

    // Up to the edge of the values, never behind them.
    &__shape
      inset: 4% calc(-1 * var(--gutter))

    &__image
      max-height: 610px

    &__capture
      margin-block: 64px

    &__values
      grid-row: 1
      --value-size: 34px
      gap: 44px

      li
        max-width: 300px

      &:nth-of-type(1)
        justify-items: end
        text-align: end

        :deep(.vitrine-product__note)
          justify-content: flex-end

    &__source
      margin-top: 64px

@media (min-width: 1240px)
  .vitrine-product
    &__stage
      --gutter: 40px
      grid-template-columns: minmax(0, 1fr) 470px minmax(0, 1fr)

    &__values
      --value-size: 44px
</style>
