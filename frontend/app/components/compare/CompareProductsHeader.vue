<template>
  <div
    v-if="loading"
    class="compare-products"
    data-testid="compare-products-skeleton"
  >
    <p class="compare-products__sr-only" role="status">
      {{ t('compare.states.loading') }}
    </p>
    <div class="compare-products__columns" aria-hidden="true">
      <div
        v-for="column in SKELETON_COLUMNS"
        :key="column"
        class="compare-products__card compare-products__card--skeleton"
      />
    </div>
    <div class="compare-products__notes" aria-hidden="true">
      <div class="compare-products__bar" />
    </div>
    <div
      v-for="row in SKELETON_ROWS"
      :key="row"
      class="compare-products__bar"
      aria-hidden="true"
    />
  </div>

  <section
    v-else
    class="compare-products"
    :class="{ 'compare-products--dense': entries.length > 2 }"
    :aria-labelledby="titleId"
    data-testid="compare-products"
  >
    <h2 :id="titleId" class="compare-products__sr-only">
      {{ t('compare.sections.explicitTitle', { count: entries.length }) }}
    </h2>

    <ul class="compare-products__columns">
      <li
        v-for="column in columns"
        :key="column.entry.gtin"
        class="compare-products__card"
      >
        <!-- Same target as the model link below: out of the tab order and of the accessibility tree. -->
        <component
          :is="column.link ? NuxtLink : 'div'"
          :to="column.link"
          class="compare-products__media"
          tabindex="-1"
          aria-hidden="true"
        >
          <NuxtImg
            v-if="column.entry.coverImage"
            :src="column.entry.coverImage"
            alt=""
            width="180"
            height="180"
            format="webp"
            class="compare-products__image"
          />
          <span v-else class="compare-products__initials">
            {{ productInitials(column.entry.title) }}
          </span>
        </component>

        <ImpactScoreNote size="list" v-bind="column.note" />
        <!-- Owner rule (docs/impactscore/decisions.md): "x criteria out of y" and the date next to the score. An
             empty line keeps the columns level when one product only has neither. -->
        <p
          v-if="hasDetails"
          class="compare-products__details"
          data-testid="compare-score-details"
        >
          <span class="compare-products__details-full">{{
            column.details
          }}</span>
          <!-- Phone: "7 critères sur 8 · 23 déc."; the full text above stays for assistive technologies. -->
          <span class="compare-products__details-short" aria-hidden="true">{{
            column.shortDetails
          }}</span>
        </p>
        <p class="compare-products__line">{{ column.entry.brand ?? '—' }}</p>
        <h3 class="compare-products__model" :title="column.model">
          <NuxtLink
            v-if="column.link"
            :to="column.link"
            class="compare-products__model-link"
            :aria-label="
              t('compare.a11y.viewProduct', { name: column.entry.title })
            "
          >
            {{ column.model }}
          </NuxtLink>
          <template v-else>{{ column.model }}</template>
        </h3>

        <template v-if="column.newPrice">
          <p class="compare-products__price">
            <span class="compare-products__sr-only">
              {{ t('compare.pricing.newPrice') }}
            </span>
            {{ column.newPrice }}
          </p>
          <p class="compare-products__line">{{ column.merchant }}</p>
          <v-btn
            v-if="column.offerHref"
            :href="column.offerHref"
            target="_blank"
            :rel="AFFILIATE_LINK_REL"
            :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
            :aria-label="column.offerLabel"
            color="primary"
            variant="flat"
            height="40"
            class="compare-products__offer"
            data-testid="compare-offer-link"
            @click="
              trackOfferClick(
                column.entry,
                column.entry.product.offers?.bestNewOffer,
                column.offerHref
              )
            "
          >
            {{ t('product.hero.buyBox.ctaFallback') }}
          </v-btn>
        </template>
        <p v-else class="compare-products__no-offer">
          {{ t('compare.header.noNewOffer') }}
        </p>

        <a
          v-if="column.usedPrice && column.usedHref"
          :href="column.usedHref"
          target="_blank"
          :rel="AFFILIATE_LINK_REL"
          :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
          :aria-label="column.usedLabel"
          class="compare-products__used compare-products__used--link"
          data-testid="compare-used-offer-link"
          @click="
            trackOfferClick(
              column.entry,
              column.entry.product.offers?.bestOccasionOffer,
              column.usedHref
            )
          "
          >{{ column.usedPrice }}</a
        >
        <p v-else-if="column.usedPrice" class="compare-products__used">
          {{ column.usedPrice }}
        </p>
        <!-- Without a new offer, the merchant of the used one is the only merchant of the column. -->
        <p
          v-if="column.usedPrice && column.usedMerchant && !column.newPrice"
          class="compare-products__line"
        >
          {{ column.usedMerchant }}
        </p>

        <v-btn
          variant="text"
          size="small"
          class="compare-products__remove"
          data-compare-remove
          :aria-label="
            t('compare.actions.remove', { name: column.entry.title })
          "
          @click="emit('remove', column.entry.gtin)"
        >
          {{ t('compare.actions.removeShort') }}
        </v-btn>
      </li>
    </ul>

    <div class="compare-products__notes">
      <ul
        v-if="landmarks.length"
        class="compare-products__landmarks"
        :aria-label="t('compare.header.landmarks')"
        data-testid="compare-landmarks"
      >
        <li v-for="landmark in landmarks" :key="landmark">{{ landmark }}</li>
      </ul>
      <v-alert
        v-if="criteriaSetsDiffer"
        type="warning"
        variant="tonal"
        density="compact"
        role="status"
        data-testid="compare-criteria-warning"
      >
        {{ t('components.impactScore.v2.differentCriteria') }}
      </v-alert>
      <!-- Charter rule I1: one sentence, three facts, link to the ranking policy. -->
      <p v-if="hasMerchantLink" class="compare-products__disclosure">
        {{ t('topRatedInset.disclosure') }}
        <NuxtLink :to="rankingPolicyPath" class="compare-products__policy">
          {{ t('topRatedInset.rankingPolicy') }}
        </NuxtLink>
      </p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { NuxtLink } from '#components'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { useAnalytics } from '~/composables/useAnalytics'
import type { CompareProductEntry } from '~/services/compare/CompareService'
import type { ProductAggregatedPriceDto } from '~~/shared/api-client'
import {
  productInitials,
  productModelLabel,
  productName,
} from '~/utils/_compare-product'
import {
  resolveImpactScoreNote,
  type ImpactScoreNoteData,
} from '~/utils/_impact-score-note'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
  formatOfferPrice,
  resolveOfferHref,
} from '~/utils/_product-pricing'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import { isRefurbished } from '~~/shared/utils/offer-condition'

/**
 * Products header of `/comparer` (DA phase 4, lot 6a, GOU-4977), behind `compareHeaderV2Enabled`: one column per
 * product at every width, then the landmarks (best score, lowest new price). `loading` renders the skeleton the
 * server sends, in the same boxes: the hash that names the products never reaches the server.
 */
const props = withDefaults(
  defineProps<{
    entries?: CompareProductEntry[]
    loading?: boolean
    /** The scores rest on different criteria: warned under the landmarks, and no best score is named. */
    criteriaSetsDiffer?: boolean
    /** Products of several categories: their scores do not compare. */
    mixedVerticals?: boolean
    /** "x criteria out of y" of a product, null when unknown or already said by its status; `short` for a phone. */
    criteriaLabel?: (
      entry: CompareProductEntry,
      short?: boolean
    ) => string | null
    /** Date of the last update of a product, null when unknown; `short` (day and month) for a phone. */
    updatedLabel?: (
      entry: CompareProductEntry,
      short?: boolean
    ) => string | null
  }>(),
  {
    entries: () => [],
    loading: false,
    criteriaSetsDiffer: false,
    mixedVerticals: false,
    criteriaLabel: () => null,
    updatedLabel: () => null,
  }
)

const emit = defineEmits<{ remove: [gtin: string] }>()

// The server does not know how many products are compared: two columns, the smallest comparison.
const SKELETON_COLUMNS = 2
const SKELETON_ROWS = 6
const PLACEMENT = 'compare-header'

const { t, n, locale } = useI18n()
const titleId = useId()
const affiliationContentPath = useAffiliationContentPath()
const {
  extractTokenFromLink,
  isClientContribLink,
  trackAffiliateClick,
  trackProductRedirect,
} = useAnalytics()

const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath(
    'ranking-and-listing',
    normalizeLocale(locale.value)
  )
)

interface ProductColumn {
  entry: CompareProductEntry
  link: string | undefined
  model: string
  name: string
  note: ImpactScoreNoteData
  /** Criteria count and date of the last update; empty without either. */
  details: string
  shortDetails: string
  /** Formatted price of the best new offer; null without one, never the price of a used offer. */
  newPrice: string | null
  merchant: string
  offerHref: string | undefined
  /** Accessible name of the link, without merchant when it is unknown. */
  offerLabel: string
  usedPrice: string | null
  usedMerchant: string
  usedHref: string | undefined
  usedLabel: string
}

const detailsOf = (entry: CompareProductEntry): string => {
  const updated = props.updatedLabel(entry)
  return [
    props.criteriaLabel(entry),
    updated && `${t('compare.provenance.updatedLabel')} ${updated}`,
  ]
    .filter(Boolean)
    .join(' · ')
}

const shortDetailsOf = (entry: CompareProductEntry): string =>
  [props.criteriaLabel(entry, true), props.updatedLabel(entry, true)]
    .filter(Boolean)
    .join(' · ')

const usedPriceLabel = (entry: CompareProductEntry): string | null => {
  const offers = entry.product.offers
  const offer = offers?.bestOccasionOffer
  const price = formatOfferPrice(offer, n, offers?.bestPrice?.currency)
  if (!price) return null
  return t(
    isRefurbished(offer?.condition)
      ? 'compare.header.refurbishedFrom'
      : 'compare.header.usedFrom',
    { price }
  )
}

const columns = computed<ProductColumn[]>(() =>
  props.entries.map(entry => {
    const offers = entry.product.offers
    const offer = offers?.bestNewOffer
    const usedOffer = offers?.bestOccasionOffer
    const name = productName(entry)
    const merchant = offer?.datasourceName?.trim() ?? ''
    const usedPrice = usedPriceLabel(entry)
    const usedMerchant = usedOffer?.datasourceName?.trim() ?? ''
    return {
      entry,
      link: entry.product.fullSlug ?? undefined,
      model: productModelLabel(entry),
      name,
      note: resolveImpactScoreNote(entry.product),
      details: detailsOf(entry),
      shortDetails: shortDetailsOf(entry),
      newPrice: formatOfferPrice(offer, n, offers?.bestPrice?.currency),
      merchant,
      offerHref: offer
        ? resolveOfferHref(offer, affiliationContentPath.value)
        : undefined,
      offerLabel: merchant
        ? t('compare.header.viewOffer', { merchant, name })
        : t('compare.header.viewOfferNoMerchant', { name }),
      usedPrice,
      usedMerchant,
      usedHref: usedOffer
        ? resolveOfferHref(usedOffer, affiliationContentPath.value)
        : undefined,
      usedLabel: usedMerchant
        ? t('compare.header.viewUsedOffer', {
            offer: usedPrice,
            merchant: usedMerchant,
            name,
          })
        : t('compare.header.viewUsedOfferNoMerchant', {
            offer: usedPrice,
            name,
          }),
    }
  })
)

const hasDetails = computed(() => columns.value.some(({ details }) => details))
const hasMerchantLink = computed(() =>
  columns.value.some(
    ({ newPrice, offerHref, usedPrice, usedHref }) =>
      (newPrice && offerHref) || (usedPrice && usedHref)
  )
)

interface Landmark {
  columns: ProductColumn[]
  value: string
}

/**
 * Columns that hold the best value, judged on the value the visitor reads: two scores shown "14,4" are a tie.
 * Null with fewer than two values: nothing is compared.
 */
const resolveLandmark = (
  candidates: Array<{ column: ProductColumn; value: number; label: string }>,
  best: (...values: number[]) => number
): Landmark | null => {
  if (candidates.length < 2) return null
  const target = best(...candidates.map(({ value }) => value))
  const value = candidates.find(candidate => candidate.value === target)!.label
  return {
    columns: candidates
      .filter(({ label }) => label === value)
      .map(({ column }) => column),
    value,
  }
}

const bestScore = computed(() =>
  props.criteriaSetsDiffer || props.mixedVerticals
    ? null
    : resolveLandmark(
        columns.value.flatMap(column =>
          column.note.score === null
            ? []
            : [
                {
                  column,
                  value: column.note.score,
                  // Same format as ImpactScoreNote.
                  label: n(column.note.score, { maximumFractionDigits: 1 }),
                },
              ]
        ),
        Math.max
      )
)

const lowestPrice = computed(() => {
  const candidates = columns.value.flatMap(column => {
    const offers = column.entry.product.offers
    const price = offers?.bestNewOffer?.price
    return column.newPrice && typeof price === 'number'
      ? [
          {
            column,
            value: price,
            label: column.newPrice,
            currency: offers?.bestNewOffer?.currency ?? null,
          },
        ]
      : []
  })
  return new Set(candidates.map(({ currency }) => currency)).size === 1
    ? resolveLandmark(candidates, Math.min)
    : null
})

const landmarks = computed<string[]>(() => {
  const score = bestScore.value
  const price = lowestPrice.value
  const names = (landmark: Landmark) =>
    new Intl.ListFormat(locale.value, { type: 'conjunction' }).format(
      landmark.columns.map(({ name }) => name)
    )

  if (
    score?.columns.length === 1 &&
    price?.columns.length === 1 &&
    score.columns[0] === price.columns[0]
  ) {
    return [
      t('compare.header.bestScoreAndPrice', {
        name: names(score),
        score: score.value,
        price: price.value,
      }),
    ]
  }

  const lines: string[] = []
  if (score) {
    lines.push(
      t(
        score.columns.length > 1
          ? 'compare.header.bestScoreTie'
          : 'compare.header.bestScore',
        { name: names(score), score: score.value }
      )
    )
  }
  if (price) {
    lines.push(
      t(
        price.columns.length > 1
          ? 'compare.header.lowestPriceTie'
          : 'compare.header.lowestPrice',
        { name: names(price), price: price.value }
      )
    )
  }
  return lines
})

const trackOfferClick = (
  entry: CompareProductEntry,
  offer: ProductAggregatedPriceDto | undefined,
  link: string | undefined
) => {
  if (!isClientContribLink(link)) {
    return
  }
  const { product } = entry
  const token = extractTokenFromLink(link)
  const merchantName = offer?.datasourceName ?? null
  const gtin = product.gtin ?? product.base?.gtin ?? entry.gtin

  trackProductRedirect({
    token,
    placement: PLACEMENT,
    source: merchantName,
    url: link,
  })
  trackAffiliateClick({
    token,
    url: link,
    merchantName,
    placement: PLACEMENT,
    productId: gtin,
    gtin,
    vertical: entry.verticalId,
    categorySlug: product.fullSlug?.split('/').filter(Boolean)[0] ?? null,
    price: offer?.price ?? null,
    currency: offer?.currency ?? null,
    condition: offer?.condition ?? null,
  })
}
</script>

<style scoped lang="sass">
.compare-products
  display: flex
  flex-direction: column
  gap: var(--space-12)

.compare-products__columns
  display: grid
  grid-auto-flow: column
  // A column is never narrower than its longest word: a reference such as "WM14N27QFR" is not cut. When the
  // columns no longer fit (4 products on a phone), the header scrolls sideways, not the page.
  grid-auto-columns: minmax(min-content, 1fr)
  gap: var(--space-8)
  margin: 0
  padding: 0
  overflow-x: auto
  list-style: none

.compare-products__card
  // Room for every line of two products, used price included: they have the height of the skeleton. The narrow columns
  // of three products on a phone wrap more and are a little taller.
  min-height: 400px
  display: flex
  flex-direction: column
  align-items: flex-start
  gap: 2px
  padding: var(--space-8)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: var(--radius-card, 16px)
  background: rgb(var(--v-theme-surface-card))
  color: rgb(var(--v-theme-text-secondary))
  font-size: 0.8125rem
  line-height: 1.35

.compare-products__card--skeleton,
.compare-products__bar
  background: rgba(var(--v-theme-border-subtle), 0.45)
  border-color: transparent

.compare-products__bar
  height: 56px
  border-radius: var(--radius-control, 8px)

.compare-products__media
  display: flex
  align-items: center
  justify-content: center
  // Out of the min-content width of the column, as the lines cut with an ellipsis.
  width: 0
  min-width: 100%
  height: 88px
  margin-bottom: var(--space-4)
  text-decoration: none

.compare-products__image
  max-width: 100%
  height: 100%
  border-radius: var(--radius-control, 8px)
  object-fit: contain

.compare-products__initials
  font-size: 1.5rem
  font-weight: 600
  color: rgb(var(--v-theme-text-tertiary))

// Kept to three lines (two on a phone, with the short text, and above 960 px): the prices stay level from a column to
// the next.
.compare-products__details
  min-height: calc(3 * 1.35em)
  margin: 0
  font-size: 0.75rem

.compare-products__details-short
  display: none

.compare-products__line
  width: 0
  min-width: 100%
  min-height: 1.35em
  margin: 0
  overflow: hidden
  text-overflow: ellipsis
  white-space: nowrap

.compare-products__model
  display: -webkit-box
  min-height: 2.5em
  margin: 0
  overflow: hidden
  -webkit-line-clamp: 2
  -webkit-box-orient: vertical
  font-size: 0.9375rem
  font-weight: 700
  line-height: 1.25
  letter-spacing: normal
  color: rgb(var(--v-theme-text-primary))

.compare-products__model-link
  // A one-line reference is 17 px high: the link takes the height kept for two lines.
  display: block
  min-height: 24px
  color: inherit
  text-decoration: none

  &:hover
    color: rgb(var(--v-theme-text-link))

.compare-products__price
  margin: var(--space-4) 0 0
  font-size: 1.125rem
  font-weight: 700
  white-space: nowrap
  color: rgb(var(--v-theme-text-primary))

.compare-products__no-offer
  margin: var(--space-4) 0 0
  font-size: 0.875rem

.compare-products__offer
  align-self: stretch
  margin-top: var(--space-4)
  padding-inline: var(--space-4)
  border-radius: var(--radius-control, 8px)
  font-size: 0.875rem
  font-weight: 700
  letter-spacing: 0
  text-transform: none

.compare-products__used
  margin: var(--space-4) 0 0

.compare-products__used--link
  display: inline-flex
  align-items: center
  min-height: 24px
  color: rgb(var(--v-theme-text-link))
  text-underline-offset: 2px

.compare-products__remove
  margin-top: auto
  min-width: 0
  padding-inline: 0
  letter-spacing: 0
  text-decoration: underline
  text-transform: none
  text-underline-offset: 2px
  color: rgb(var(--v-theme-text-secondary))

.compare-products__notes
  display: flex
  flex-direction: column
  gap: var(--space-12)

.compare-products__landmarks
  display: flex
  flex-wrap: wrap
  gap: var(--space-4) var(--space-24)
  margin: 0
  padding: var(--space-8) var(--space-12)
  border-inline-start: 3px solid rgb(var(--v-theme-text-accent))
  background: rgb(var(--v-theme-surface-card))
  color: rgb(var(--v-theme-text-primary))
  font-size: 0.9375rem
  line-height: 1.4
  list-style: none

.compare-products__disclosure
  margin: 0
  font-size: 0.8125rem
  line-height: 1.5
  color: rgb(var(--v-theme-text-secondary))

.compare-products__policy
  display: inline-flex
  align-items: center
  min-height: 24px
  color: rgb(var(--v-theme-text-link))
  text-underline-offset: 2px

.compare-products__model-link:focus-visible,
.compare-products__used--link:focus-visible,
.compare-products__policy:focus-visible
  outline: 2px solid rgb(var(--v-theme-focus-ring))
  outline-offset: 2px

.compare-products__sr-only
  position: absolute
  width: 1px
  height: 1px
  margin: -1px
  padding: 0
  overflow: hidden
  clip: rect(0, 0, 0, 0)
  white-space: nowrap
  border: 0

// Three columns or more on a phone: about 114 px each at 390 px.
@media (max-width: 599px)
  .compare-products__details
    position: relative
    min-height: calc(2 * 1.35em)

  .compare-products__details-full
    position: absolute
    width: 1px
    height: 1px
    overflow: hidden
    clip: rect(0, 0, 0, 0)
    white-space: nowrap

  .compare-products__details-short
    display: inline

  .compare-products--dense .compare-products__model
    font-size: 0.8125rem

  .compare-products--dense .compare-products__price
    font-size: 1rem

// The columns of the table under the header (`compare-grid`): labels 220 px wide, gaps and side padding of 1rem,
// products from 220 px, on several rows when they no longer fit. A cell does not repeat its product above 960 px.
@media (min-width: 961px)
  .compare-products__columns
    grid-auto-flow: row
    grid-template-columns: repeat(auto-fit, minmax(220px, 1fr))
    gap: 1rem

  .compare-products__columns,
  .compare-products__notes
    margin-inline: calc(220px + 2rem) 1rem

  .compare-products__card
    padding: var(--space-12) var(--space-16) var(--space-8)

  .compare-products__details
    min-height: calc(2 * 1.35em)

  .compare-products__media
    height: 104px

  .compare-products__offer
    align-self: flex-start
    padding-inline: var(--space-16)
</style>
