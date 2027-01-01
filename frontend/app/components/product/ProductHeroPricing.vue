<template>
  <!-- No microdata here: the Product JSON-LD (utils/product-jsonld.ts) is the
       only structured data of the offers. -->
  <div class="product-hero__pricing-card" v-bind="$attrs">
    <div v-if="visiblePanels.length === 0" class="product-hero__pricing-empty">
      <v-icon :icon="mdiBasketOffOutline" size="32" />
      <p class="product-hero__pricing-empty-title">
        {{ t('product.hero.noOffersUnified') }}
      </p>
      <ProductAmazonSearchLink
        v-if="amazonSearchLink"
        :link="amazonSearchLink"
        :gtin="productGtin"
        placement="product-hero-amazon-search"
      />
    </div>
    <template v-else>
      <!-- New and used offers: tabs on every width, from the server render
           on, so the layout never depends on the viewport (CLS). -->
      <v-tabs
        v-if="visiblePanels.length > 1"
        v-model="activeTab"
        density="compact"
        color="action-secondary"
        grow
        class="product-hero__pricing-tabs"
        :aria-label="t('product.hero.offerConditionsToggleAria')"
        @update:model-value="
          variantBucket?.chooseBucket($event as OfferCondition)
        "
      >
        <v-tab
          v-for="panel in visiblePanels"
          :key="panel.condition"
          :value="panel.condition"
        >
          <v-icon
            :icon="
              panel.condition === 'new' ? mdiTagOutline : mdiRecycleVariant
            "
            size="18"
            class="me-1"
          />
          {{ panel.conditionLabel }}
        </v-tab>
      </v-tabs>
      <template v-for="panel in visiblePanels" :key="panel.condition">
        <ProductBuyBox
          v-show="panel.condition === activeTab"
          :condition="panel.condition"
          :condition-label="panel.offerConditionLabel"
          :price-title="panel.priceTitle"
          :price-label="panel.priceLabel"
          :price-currency="panel.priceCurrency"
          :offers-count="panel.offersCount"
          :offers-count-label="panel.offersCountLabel"
          :merchant="panel.merchant"
          :offers-list="panel.offersList"
          :offers-list-label="panel.offersListLabel"
          :trend-label="panel.trendLabel"
          :trend-tooltip="panel.trendTooltip"
          :trend-tone-class="panel.trendToneClass"
          :trend-icon="panel.trendIcon"
          @merchant-click="handleMerchantClick"
          @trend-click="scrollToSelector('#price-history')"
          @view-offers="scrollToSelector('#prix', 136)"
        >
          <template v-if="panel.offer" #mentions>
            <!-- An out-of-stock offer is already named by the title of the box. -->
            <ProductOfferMentions
              :offer="panel.offer"
              :best-among="panel.offers"
              :show-out-of-stock="false"
              class="mt-2"
            />
          </template>
          <template v-if="panel.offer" #report>
            <ProductOfferReportLink
              :gtin="productGtin"
              :merchant="panel.offer.datasourceName"
              class="mt-1"
            />
          </template>
        </ProductBuyBox>
      </template>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch, type PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiBasketOffOutline, mdiTagOutline, mdiRecycleVariant } from '@mdi/js'
import { useAnalytics } from '~/composables/useAnalytics'
import { useProductPriceTrend } from '~/composables/useProductPriceTrend'
import { resolveOfferHref } from '~/utils/_product-pricing'
import { useAffiliationContentPath } from '~/composables/useAffiliationContentPath'
import {
  isRefurbished,
  offersOfBucket,
  resolveOfferBucket,
  type OfferBucket as OfferCondition,
} from '~~/shared/utils/offer-condition'
import type { ProductDto } from '~~/shared/api-client'
import ProductBuyBox from '~/components/product/ProductBuyBox.vue'
import ProductOfferMentions from '~/components/product/ProductOfferMentions.vue'
import ProductOfferReportLink from '~/components/product/ProductOfferReportLink.vue'
import ProductAmazonSearchLink from '~/components/product/ProductAmazonSearchLink.vue'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  product: {
    type: Object as PropType<ProductDto>,
    required: true,
  },
})

const { n, t, locale } = useI18n()
const {
  trackProductRedirect,
  trackAffiliateClick,
  isClientContribLink,
  extractTokenFromLink,
} = useAnalytics()

type AggregatedOffer = NonNullable<
  NonNullable<ProductDto['offers']>['bestPrice']
>

type OfferOption = {
  id: string
  label: string
  conditionLabel: string | null
  offerName: string | null
  priceLabel: string
  favicon: string | null
  url: string | null
}

const aggregatedBestOffer = computed<AggregatedOffer | null>(
  () => props.product.offers?.bestPrice ?? null
)

// Headline offer (GOU-4562): computed once by front-api, also described by the
// JSON-LD and the Google CSS input. Its condition comes first and its panel is
// open by default. Older payloads without it keep the occasion-first rule.
const headlineOffer = computed<AggregatedOffer | null>(
  () => props.product.offers?.headlineOffer ?? null
)

const headlineCondition = computed<OfferCondition | null>(() =>
  resolveOfferBucket(headlineOffer.value?.condition)
)

const bestOffersByCondition = computed<
  Record<OfferCondition, AggregatedOffer | null>
>(() => {
  const offers = props.product.offers
  const aggregated = aggregatedBestOffer.value
  const aggregatedCondition = resolveOfferBucket(aggregated?.condition)

  const mapped: Record<OfferCondition, AggregatedOffer | null> = {
    occasion: offers?.bestOccasionOffer ?? null,
    new: offers?.bestNewOffer ?? null,
  }

  if (!mapped.occasion && aggregatedCondition === 'occasion') {
    mapped.occasion = aggregated
  }

  if (!mapped.new && aggregatedCondition === 'new') {
    mapped.new = aggregated
  }

  if (!mapped.new && !mapped.occasion && aggregated) {
    mapped.new = aggregated
  }

  if (headlineCondition.value) {
    mapped[headlineCondition.value] = headlineOffer.value
  }

  return mapped
})

const conditionOrder = computed<OfferCondition[]>(() => {
  if (headlineCondition.value) {
    return headlineCondition.value === 'occasion'
      ? ['occasion', 'new']
      : ['new', 'occasion']
  }
  const hasOccasion = !!props.product.offers?.bestOccasionOffer
  return hasOccasion ? ['occasion', 'new'] : ['new', 'occasion']
})

const marketCurrency = useMarketCurrency()
const defaultCurrencyCode = computed(
  () => aggregatedBestOffer.value?.currency ?? marketCurrency
)

const resolveOffersForCondition = (condition: OfferCondition) =>
  offersOfBucket(props.product.offers?.offersByCondition, condition)

const offersCountByCondition = computed(() => ({
  new: resolveOffersForCondition('new').length,
  occasion: resolveOffersForCondition('occasion').length,
}))

// State of one offer: a panel gathers the second-hand offers, refurbished included.
const resolveOfferConditionLabel = (
  condition: OfferCondition,
  offer: AggregatedOffer | null
) =>
  isRefurbished(offer?.condition)
    ? t('product.price.condition.REFURBISHED')
    : t(`product.hero.offerConditions.${condition}`)

const isSameOffer = (
  offer: AggregatedOffer,
  bestOffer: AggregatedOffer | null
) => {
  if (!bestOffer) {
    return false
  }

  // One page of a merchant is one offer, whatever the state it is listed under.
  if (offer.url && offer.url === bestOffer.url) {
    return true
  }

  // Compare merchant, price and state only; URLs can differ across affiliation
  // tokens for the same underlying offer.
  return (
    offer.price === bestOffer.price &&
    offer.datasourceName === bestOffer.datasourceName &&
    isRefurbished(offer.condition) === isRefurbished(bestOffer.condition)
  )
}

const buildOffersList = (condition: OfferCondition): OfferOption[] => {
  const bestOffer = bestOffersByCondition.value[condition]
  const allOffers = resolveOffersForCondition(condition)

  // Alternatives only: the best offer is already promoted in the hero block.
  const alternatives = allOffers.filter(offer => !isSameOffer(offer, bestOffer))

  return alternatives.map((offer, index) => {
    const currency = offer.currency ?? defaultCurrencyCode.value
    const priceLabel = n(offer.price ?? 0, {
      style: 'currency',
      currency,
      maximumFractionDigits: 2,
    })

    return {
      id: `${condition}-${offer.datasourceName ?? 'offer'}-${offer.price ?? index}-${index}`,
      label:
        offer.datasourceName ??
        t('product.hero.alternativeOffers.unknownMerchant'),
      // Only when it differs from the state written above the list.
      conditionLabel:
        isRefurbished(offer.condition) === isRefurbished(bestOffer?.condition)
          ? null
          : resolveOfferConditionLabel(condition, offer),
      offerName: offer.offerName ?? null,
      priceLabel,
      favicon: offer.favicon ?? null,
      url: resolveOfferHref(offer, affiliationContentPath.value) ?? null,
    }
  })
}

const offersListByCondition = computed<Record<OfferCondition, OfferOption[]>>(
  () => ({
    new: buildOffersList('new'),
    occasion: buildOffersList('occasion'),
  })
)

const productGtin = computed(
  () => props.product.gtin ?? props.product.base?.gtin
)
// Amazon search link (GOU-1396): only in the empty state, never an offer.
const amazonSearchLink = computed(
  () => props.product.offers?.amazonSearchLink ?? null
)
const productVertical = computed(() => props.product.base?.vertical ?? null)
const productCategorySlug = computed(() => {
  const fullSlug = props.product.fullSlug?.trim()
  if (!fullSlug) {
    return null
  }

  return fullSlug.split('/').filter(Boolean)[0] ?? null
})

const affiliationContentPath = useAffiliationContentPath()

const createMerchant = (offer: AggregatedOffer | null) => {
  if (!offer?.datasourceName) {
    return null
  }

  const url = resolveOfferHref(offer, affiliationContentPath.value) ?? null

  return {
    name: offer.datasourceName,
    url,
    favicon: offer.favicon ?? null,
    clientOnly: Boolean(offer.affiliationToken),
  }
}

const handleMerchantClick = (payload: {
  name: string | null
  url: string | null
}) => {
  const link = payload.url

  if (!isClientContribLink(link)) {
    return
  }

  trackProductRedirect({
    token: extractTokenFromLink(link),
    placement: 'product-hero',
    source: payload.name ?? null,
    url: link,
  })

  trackAffiliateClick({
    token: extractTokenFromLink(link),
    url: link,
    merchantName: payload.name ?? null,
    placement: 'product-hero',
    productId: productGtin.value ?? null,
    gtin: productGtin.value ?? null,
    vertical: productVertical.value,
    categorySlug: productCategorySlug.value,
    offerRank: 1,
    price: aggregatedBestOffer.value?.price ?? null,
    currency: aggregatedBestOffer.value?.currency ?? null,
    condition: aggregatedBestOffer.value?.condition ?? null,
  })
}

// Same locale/decimal rules as formatPrice() (used everywhere else on the
// page) rather than this component's own 0-1 fraction-digit decimal style -
// that mismatch is what produced "999 €" here vs "999,00 €" elsewhere.
// formatToParts (not formatPrice's plain string) so the number and the
// currency symbol can still render as separate, independently styled spans.
const formatPriceParts = (price: number | null, currency: string) => {
  if (typeof price !== 'number') {
    return { numberPart: '—', currencyPart: null as string | null }
  }

  const parts = new Intl.NumberFormat(locale.value, {
    style: 'currency',
    currency,
  }).formatToParts(price)

  const numberPart = parts
    .filter(part => part.type !== 'currency')
    .map(part => part.value)
    .join('')
    .trim()
  const currencyPart =
    parts.find(part => part.type === 'currency')?.value ?? null

  return { numberPart, currencyPart }
}

const {
  resolveShownTrend,
  resolvePriceTrendLabel,
  resolvePriceTrendTone,
  resolveTrendIcon,
  formatTrendTooltip,
} = useProductPriceTrend()

const scrollToSelector = (selector: string, offset = 120) => {
  if (!import.meta.client) {
    return
  }

  const target = document.querySelector<HTMLElement>(selector)
  if (!target) {
    return
  }

  const top =
    target.getBoundingClientRect().top +
    (window.scrollY || window.pageYOffset || 0) -
    offset
  window.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
}

type ConditionPanel = {
  condition: OfferCondition
  /** Name of the tab: the bucket. */
  conditionLabel: string
  /** State of the offer the panel puts forward. */
  offerConditionLabel: string
  offersCount: number
  offersCountLabel: string | null
  priceTitle: string
  priceLabel: string
  priceCurrency: string | null
  hasOffer: boolean
  offer: AggregatedOffer | null
  offers: AggregatedOffer[]
  merchant: {
    name: string
    url: string | null
    favicon: string | null
    clientOnly: boolean
  } | null
  offerName: string | null
  offersList: OfferOption[]
  offersListLabel: string
  trendLabel: string | null
  trendTooltip: string | null
  trendToneClass: string
  trendIcon: string | null
}

const conditionPanels = computed<ConditionPanel[]>(() => {
  const offers = props.product.offers
  return conditionOrder.value.map(condition => {
    const offer = bestOffersByCondition.value[condition]
    const currency = offer?.currency ?? defaultCurrencyCode.value
    const price = typeof offer?.price === 'number' ? offer.price : null
    const { numberPart: priceLabel, currencyPart: priceCurrency } =
      formatPriceParts(price, currency)
    const trend = resolveShownTrend(
      condition === 'occasion' ? offers?.occasionTrend : offers?.newTrend,
      offer
    )
    const trendLabel = resolvePriceTrendLabel(trend, currency)
    const trendTone = resolvePriceTrendTone(trend)
    const trendIcon = resolveTrendIcon(trendTone)
    const trendTooltip = formatTrendTooltip(trend, currency)

    const count = offersCountByCondition.value[condition]
    const offersList = offersListByCondition.value[condition]
    const merchant = createMerchant(offer)

    return {
      condition,
      conditionLabel: t(`product.hero.offerConditions.${condition}`),
      offerConditionLabel: resolveOfferConditionLabel(condition, offer),
      offersCount: count,
      offersCountLabel:
        count > 0 ? t('product.hero.offersCountLabel', count) : null,
      // An out-of-stock offer is never advertised as the best price.
      priceTitle:
        offer?.quantityInStock === 0
          ? t('product.hero.outOfStockPriceTitle')
          : t('product.hero.bestPriceTitle'),
      priceLabel,
      priceCurrency,
      hasOffer: typeof offer?.price === 'number',
      offer,
      offers: resolveOffersForCondition(condition),
      merchant,
      offerName: offer?.offerName ?? null,
      offersList,
      offersListLabel: t('product.hero.alternativeOffers.label'),
      trendLabel,
      trendTooltip,
      trendToneClass: `product-hero__price-trend--${trendTone}`,
      trendIcon,
    }
  })
})

const visiblePanels = computed<ConditionPanel[]>(() => {
  // Filter out fully empty conditions when there's at least one with offers
  const panels = conditionPanels.value
  const anyHasOffer = panels.some(panel => panel.hasOffer)
  if (!anyHasOffer) {
    return []
  }
  return panels.filter(panel => panel.hasOffer)
})

const activeTab = ref<OfferCondition>(
  visiblePanels.value[0]?.condition ?? 'new'
)

watch(visiblePanels, panels => {
  if (
    panels.length > 0 &&
    !panels.some(panel => panel.condition === activeTab.value)
  ) {
    activeTab.value = panels[0]?.condition ?? 'new'
  }
})

// A phone with variants has one « Neuf / Occasion » choice for its swatches,
// its price grid and these tabs (GOU-5764).
const variantBucket = props.product.base?.variants
  ? useVariantBucket(() => props.product)
  : null
watch(
  () => variantBucket?.bucket.value,
  value => {
    if (
      value &&
      visiblePanels.value.some(({ condition }) => condition === value)
    ) {
      activeTab.value = value
    }
  }
)
</script>

<style scoped>
.product-hero__pricing-card {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  height: 100%;
}

.product-hero__pricing-stack {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.product-hero__pricing-tabs {
  border-radius: 16px;
  background: rgba(var(--v-theme-surface-glass-strong), 0.7);
  backdrop-filter: blur(8px);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.2);
  margin-bottom: 0.5rem;
  overflow: hidden;
}

.product-hero__pricing-window {
  width: 100%;
}

.product-hero__pricing-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.75rem;
  padding: 2rem 1.5rem;
  border-radius: 24px;
  background: rgba(var(--v-theme-surface-primary-050), 0.6);
  border: 1px dashed rgba(var(--v-theme-border-primary-strong), 0.25);
  color: rgb(var(--v-theme-text-secondary));
  text-align: center;
}

.product-hero__pricing-empty-title {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 600;
}
</style>
