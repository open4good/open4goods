<template>
  <div v-if="mentions.length" class="product-offer-mentions">
    <span v-for="mention in mentions" :key="mention.key">{{
      mention.label
    }}</span>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProductAggregatedPriceDto } from '~~/shared/api-client'
import {
  formatOfferCheckedAt,
  isBestPriceUnderOtherBarcode,
  resolveOfferAvailability,
} from '~/utils/_offer-mentions'
import { resolveOfferShippingLabels } from '~/utils/_offer-shipping'

/** What is known of an offer beyond its price; an unknown value writes nothing. */
const props = withDefaults(
  defineProps<{
    offer: ProductAggregatedPriceDto
    /** Where the offer is shown as the best price: the offers of the same state. */
    bestAmong?: ProductAggregatedPriceDto[]
    /** Off where the delivery is already written (offers table). */
    showDelivery?: boolean
    /** Off where the out-of-stock label is already written (hero). */
    showOutOfStock?: boolean
  }>(),
  { bestAmong: undefined, showDelivery: true, showOutOfStock: true }
)

const { t, n, locale } = useI18n()

const mentions = computed(() => {
  const availability = resolveOfferAvailability(props.offer)
  // The network may have imported the price long before we read it (GOU-5190)
  const checkedAt =
    formatOfferCheckedAt(props.offer.importedAt, locale.value) ??
    formatOfferCheckedAt(props.offer.timeStamp, locale.value)
  const entries = [
    {
      key: 'other-barcode',
      label:
        props.bestAmong &&
        isBestPriceUnderOtherBarcode(props.offer, props.bestAmong)
          ? t('product.price.bestPriceUnderOtherBarcode')
          : null,
    },
    {
      key: 'availability',
      label:
        availability === 'unknown'
          ? t('product.price.availability.unknown')
          : availability === 'outOfStock' && props.showOutOfStock
            ? t('product.hero.outOfStockPriceTitle')
            : null,
    },
    {
      // A merchant of another country is named in place of its delivery (GOU-5348)
      key: 'delivery',
      label: !props.showDelivery
        ? null
        : props.offer.homeMarket
          ? t('product.price.foreignMerchant.label')
          : resolveOfferShippingLabels(props.offer, t, n).delay,
    },
    {
      key: 'checked-at',
      label: checkedAt ? t('product.price.checkedAt', checkedAt) : null,
    },
  ]
  return entries.filter(entry => entry.label)
})
</script>

<style scoped>
.product-offer-mentions {
  display: flex;
  flex-direction: column;
  gap: 0.1rem;
  font-size: 0.8rem;
  line-height: 1.35;
  color: rgb(var(--v-theme-text-secondary));
}
</style>
