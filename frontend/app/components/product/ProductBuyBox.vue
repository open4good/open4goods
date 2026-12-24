<template>
  <section class="product-buy-box" :class="`product-buy-box--${condition}`">
    <header class="product-buy-box__head">
      <span>
        {{ priceTitle }}
        <span v-if="conditionLabel" class="product-buy-box__condition">
          · {{ conditionLabel }}</span
        >
      </span>
      <span v-if="offersCountLabel">{{ offersCountLabel }}</span>
    </header>

    <p class="product-buy-box__price">
      <span class="product-buy-box__amount">{{ priceLabel }}</span>
      <span v-if="priceCurrency" class="product-buy-box__currency">{{
        priceCurrency
      }}</span>
    </p>
    <p v-if="merchant" class="product-buy-box__merchant">
      {{ t('product.hero.buyBox.atMerchant', { merchant: merchant.name }) }}
    </p>
    <slot name="mentions" />

    <button
      v-if="trendLabel"
      type="button"
      class="product-buy-box__trend"
      :class="trendToneClass"
      :title="trendTooltip ?? undefined"
      @click="emit('trend-click')"
    >
      <v-icon v-if="trendIcon" :icon="trendIcon" size="16" />
      <span>{{ trendLabel }}</span>
    </button>

    <!-- Contrib links carry a client-side token: the button is a link only
         once hydrated, with the same box before, so nothing moves. -->
    <ClientOnly v-if="merchant?.url && merchant.clientOnly">
      <v-btn
        v-bind="ctaProps"
        :href="merchant.url"
        target="_blank"
        :rel="AFFILIATE_LINK_REL"
        :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
        @click="emitMerchantClick"
      >
        <span class="product-buy-box__cta-label">{{ ctaLabel }}</span>
        <v-icon :icon="mdiOpenInNew" size="18" end />
      </v-btn>
      <template #fallback>
        <v-btn v-bind="ctaProps" tabindex="-1">
          <span class="product-buy-box__cta-label">{{ ctaLabel }}</span>
          <v-icon :icon="mdiOpenInNew" size="18" end />
        </v-btn>
      </template>
    </ClientOnly>
    <v-btn
      v-else-if="merchant?.url"
      v-bind="ctaProps"
      :href="merchant.url"
      target="_blank"
      :rel="AFFILIATE_LINK_REL"
      :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
      @click="emitMerchantClick"
    >
      <span class="product-buy-box__cta-label">{{ ctaLabel }}</span>
      <v-icon :icon="mdiOpenInNew" size="18" end />
    </v-btn>

    <ul
      v-if="visibleOffers.length"
      class="product-buy-box__offers"
      :aria-label="offersListLabel"
    >
      <li v-for="offer in visibleOffers" :key="offer.id">
        <a
          :href="offer.url ?? undefined"
          target="_blank"
          :rel="AFFILIATE_LINK_REL"
          :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
          class="product-buy-box__offer"
          @click="onOfferSelected(offer)"
        >
          <span class="product-buy-box__offer-name">{{
            [offer.label, offer.conditionLabel].filter(Boolean).join(' · ')
          }}</span>
          <span class="product-buy-box__offer-price">{{
            offer.priceLabel
          }}</span>
          <v-icon :icon="mdiChevronRight" size="18" />
        </a>
      </li>
    </ul>

    <button
      v-if="offersCount > 1"
      type="button"
      class="product-buy-box__more"
      @click="emit('view-offers')"
    >
      {{ t('product.hero.buyBox.compareOffers', offersCount) }}
    </button>

    <p class="product-buy-box__legal">
      {{ t('product.hero.buyBox.disclosure') }}
    </p>
    <slot name="report" />
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiChevronRight, mdiOpenInNew } from '@mdi/js'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

/** An offer of the compact list under the main button. */
export interface BuyBoxOffer {
  id: string
  label: string
  /** State of the offer, only when it is not the one of the box. */
  conditionLabel?: string | null
  priceLabel: string
  url: string | null
}

/**
 * Buy box of the product hero (fiche produit v3): best price, one explicit
 * button to the merchant, then the other offers in compact rows. The data
 * comes from `ProductHeroPricing`, which also tracks the clicks.
 */
const props = withDefaults(
  defineProps<{
    condition: 'new' | 'occasion'
    /** "Neuf" / "Occasion" / "Reconditionné": the buy box always says which offer it shows. */
    conditionLabel?: string | null
    priceTitle: string
    priceLabel: string
    priceCurrency?: string | null
    offersCount?: number
    offersCountLabel?: string | null
    merchant?: {
      name: string
      url: string | null
      clientOnly: boolean
    } | null
    offersList?: BuyBoxOffer[]
    offersListLabel?: string
    trendLabel?: string | null
    trendTooltip?: string | null
    trendToneClass?: string
    trendIcon?: string | null
    /** Rows shown under the button; the rest is in the price section. */
    maxOffers?: number
  }>(),
  {
    conditionLabel: null,
    priceCurrency: null,
    offersCount: 0,
    offersCountLabel: null,
    merchant: null,
    offersList: () => [],
    offersListLabel: '',
    trendLabel: null,
    trendTooltip: null,
    trendToneClass: '',
    trendIcon: null,
    maxOffers: 2,
  }
)

const emit = defineEmits<{
  (
    event: 'merchant-click',
    payload: { name: string | null; url: string | null }
  ): void
  (event: 'trend-click' | 'view-offers'): void
}>()

defineSlots<{
  /** What is known of the offer (delay, availability, time of the reading), above the button. */
  mentions?: () => unknown
  /** Link to report an error on the offer, last line of the box. */
  report?: () => unknown
}>()

const { t } = useI18n()

const ctaProps = {
  color: 'primary',
  variant: 'flat',
  size: 'x-large',
  block: true,
  class: 'product-buy-box__cta',
  'data-test': 'product-buy-cta',
} as const

const ctaLabel = computed(() =>
  props.merchant
    ? t('product.hero.buyBox.cta', { merchant: props.merchant.name })
    : t('product.hero.buyBox.ctaFallback')
)

const visibleOffers = computed(() =>
  props.offersList.filter(offer => offer.url).slice(0, props.maxOffers)
)

const emitMerchantClick = () => {
  emit('merchant-click', {
    name: props.merchant?.name ?? null,
    url: props.merchant?.url ?? null,
  })
}

const onOfferSelected = (offer: BuyBoxOffer) => {
  if (offer.url) {
    emit('merchant-click', { name: offer.label, url: offer.url })
  }
}
</script>

<style scoped>
.product-buy-box {
  padding: 1.1rem 1.25rem;
  border-radius: 16px;
  background: rgb(var(--v-theme-surface));
  border: 1px solid rgba(var(--v-theme-on-surface), 0.18);
  box-shadow:
    0 1px 2px rgba(var(--v-theme-legacy-gray-ink), 0.06),
    0 8px 24px rgba(var(--v-theme-legacy-gray-ink), 0.06);
}

/* DA v1, shadow level 1: the border alone at rest. */
.v-theme--nudger-v1 .product-buy-box,
.v-theme--dark-v1 .product-buy-box {
  box-shadow: none;
}

.product-buy-box__head {
  display: flex;
  justify-content: space-between;
  gap: 1rem;
  font-size: 0.88rem;
  color: rgba(var(--v-theme-on-surface), 0.72);
}

.product-buy-box__price {
  display: flex;
  align-items: baseline;
  gap: 0.3rem;
  margin: 0.15rem 0 0;
  line-height: 1.1;
  color: rgba(var(--v-theme-on-surface), 0.95);
}

.product-buy-box__amount {
  font-size: 2.3rem;
  font-weight: 700;
  letter-spacing: -0.01em;
}

.product-buy-box__currency {
  font-size: 1.4rem;
  font-weight: 700;
}

.product-buy-box__merchant {
  margin: 0.2rem 0 0;
  font-size: 0.95rem;
  color: rgba(var(--v-theme-on-surface), 0.8);
  overflow-wrap: break-word;
}

.product-buy-box__trend {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  margin-top: 0.5rem;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 0.85rem;
  font-weight: 600;
  color: rgba(var(--v-theme-on-surface), 0.75);
  cursor: pointer;
}

/* Tone of the price trend, computed by ProductHeroPricing. */
.product-hero__price-trend--decrease {
  color: rgb(var(--v-theme-score-high-text));
}

.product-hero__price-trend--increase {
  color: rgb(var(--v-theme-score-mid-text));
}

.product-buy-box__cta {
  margin-top: 0.9rem;
  min-height: 54px;
  border-radius: 12px;
  text-transform: none;
  letter-spacing: 0;
  font-weight: 700;
  font-size: 1.05rem;
}

.product-buy-box__cta-label {
  white-space: normal;
  text-align: center;
  line-height: 1.2;
}

.product-buy-box__offers {
  margin: 0.9rem 0 0;
  padding: 0;
  list-style: none;
  border-top: 1px solid rgba(var(--v-theme-on-surface), 0.1);
}

.product-buy-box__offer {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto 18px;
  gap: 0.75rem;
  align-items: center;
  min-height: 44px;
  padding: 0.45rem 0.15rem;
  border-bottom: 1px solid rgba(var(--v-theme-on-surface), 0.1);
  text-decoration: none;
  color: rgba(var(--v-theme-on-surface), 0.92);
}

.product-buy-box__offer:hover {
  background: rgba(var(--v-theme-on-surface), 0.03);
}

.product-buy-box__offer-name {
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.product-buy-box__offer-price {
  font-weight: 700;
  white-space: nowrap;
}

.product-buy-box__more {
  margin-top: 0.6rem;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 0.92rem;
  font-weight: 700;
  color: rgb(var(--v-theme-text-primary));
  text-decoration: underline;
  cursor: pointer;
}

.product-buy-box__legal {
  margin: 0.6rem 0 0;
  font-size: 0.78rem;
  line-height: 1.4;
  color: rgba(var(--v-theme-on-surface), 0.7);
}

/* DA v1 (GOU-4090): the translucent text is 4.35:1 on the card; the role is opaque. */
.v-theme--nudger-v1 .product-buy-box__legal,
.v-theme--dark-v1 .product-buy-box__legal {
  color: rgb(var(--v-theme-text-secondary));
}
</style>
