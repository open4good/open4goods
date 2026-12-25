import { computed, type Ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import { useAnalytics } from '~/composables/useAnalytics'
import { useMarketCurrency } from '~/composables/useMarketCurrency'
import { useAffiliationContentPath } from '~/composables/useAffiliationContentPath'
import { formatPrice, resolveOfferHref } from '~/utils/_product-pricing'
import { isRefurbished } from '~~/shared/utils/offer-condition'

/**
 * Best offer of the product for the section bar and the mobile buy bar
 * (fiche produit v3): its link, price label and click tracking. It is the offer
 * the hero buy box opens on (`ProductHeroPricing` puts the used panel first
 * when there is a used offer), so the bars never show another price; the
 * aggregated best price is the fallback.
 */
export function useBestOfferLink(productRef: Ref<ProductDto | null | undefined>) {
  const { n, t } = useI18n()
  const marketCurrency = useMarketCurrency()
  const affiliationContentPath = useAffiliationContentPath()
  const {
    trackAffiliateClick,
    trackProductRedirect,
    isClientContribLink,
    extractTokenFromLink,
  } = useAnalytics()

  const usedOffer = computed(() => {
    const candidate = productRef.value?.offers?.bestOccasionOffer
    return typeof candidate?.price === 'number' ? candidate : null
  })

  const offer = computed(() => {
    if (usedOffer.value) {
      return usedOffer.value
    }
    const offers = productRef.value?.offers
    if (typeof offers?.bestNewOffer?.price === 'number') {
      return offers.bestNewOffer
    }
    return typeof offers?.bestPrice?.price === 'number' ? offers.bestPrice : null
  })

  /** State of a used or refurbished offer, as the buy box names it; null for a new offer. */
  const conditionLabel = computed(() => {
    if (!usedOffer.value) {
      return null
    }
    return isRefurbished(usedOffer.value.condition)
      ? t('product.price.condition.REFURBISHED')
      : t('product.hero.offerConditions.occasion')
  })

  const href = computed(() => {
    const current = offer.value
    if (!current || typeof current.price !== 'number') {
      return null
    }
    return resolveOfferHref(current, affiliationContentPath.value) ?? null
  })

  const merchantName = computed(() => offer.value?.datasourceName ?? null)

  const priceLabel = computed(() => {
    const price = offer.value?.price
    return typeof price === 'number'
      ? formatPrice(price, n, offer.value?.currency ?? marketCurrency)
      : null
  })

  /** Contrib links carry a client-side token: render them after hydration. */
  const clientOnly = computed(() => Boolean(offer.value?.affiliationToken))

  const offersCount = computed(
    () => productRef.value?.offers?.offersCount ?? 0
  )

  const track = (placement: string) => {
    const link = href.value
    if (!isClientContribLink(link)) {
      return
    }
    const product = productRef.value
    const gtin = product?.gtin ?? product?.base?.gtin ?? null
    const token = extractTokenFromLink(link)
    trackProductRedirect({
      token,
      placement,
      source: merchantName.value,
      url: link,
    })
    trackAffiliateClick({
      token,
      url: link,
      merchantName: merchantName.value,
      placement,
      productId: gtin,
      gtin,
      vertical: product?.base?.vertical ?? null,
      categorySlug:
        product?.fullSlug?.split('/').filter(Boolean)[0] ?? null,
      offerRank: 1,
      price: offer.value?.price ?? null,
      currency: offer.value?.currency ?? null,
      condition: offer.value?.condition ?? null,
    })
  }

  return {
    href,
    merchantName,
    priceLabel,
    clientOnly,
    offersCount,
    conditionLabel,
    track,
  }
}
