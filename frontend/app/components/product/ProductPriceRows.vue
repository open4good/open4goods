<template>
  <slot v-if="!shownBadges.length && slots.empty" name="empty" />
  <div
    v-else
    class="product-price-rows"
    :class="{ 'product-price-rows--compact': variant === 'compact' }"
  >
    <template v-for="badge in shownBadges" :key="badge.key">
      <div
        class="product-price-rows__row"
        :class="[
          `product-price-rows__row--${badge.appearance}`,
          { 'product-price-rows__row--refurbished': badge.refurbished },
        ]"
      >
        <!-- Label (Neuf / Occasion / Reconditionné) -->
        <span class="product-price-rows__label">
          {{ badge.label }}
        </span>

        <div class="product-price-rows__offer">
          <!-- Price of a line (GOU-5763): it leads to the page that has it, not to a merchant. -->
          <NuxtLink
            v-if="badge.to"
            v-ripple
            :to="badge.to"
            :rel="nofollowLinks ? 'nofollow' : undefined"
            class="v-btn v-btn--slim text-action-secondary v-btn--density-compact v-btn--size-default v-btn--variant-text product-price-rows__content product-price-rows__content--line"
            :aria-label="
              t('category.lines.priceLink', {
                name: resolveProductCardName(product, locale),
                condition: badge.label,
                price: badge.price,
              })
            "
            data-list-product-link
          >
            <span class="v-btn__overlay" /><span class="v-btn__underlay" />
            <span class="v-btn__content">
              <span class="product-price-rows__from">{{
                t('category.lines.from')
              }}</span>
              <span class="product-price-rows__amount">{{ badge.price }}</span>
            </span>
          </NuxtLink>

          <!-- Price Area (Clickable). Plain HTML with the classes of `v-btn` (GOU-5558). -->
          <a
            v-else
            v-ripple
            :href="badge.url"
            target="_blank"
            :rel="AFFILIATE_LINK_REL"
            :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
            class="v-btn v-btn--slim text-action-secondary v-btn--density-compact v-btn--size-default v-btn--variant-text product-price-rows__content"
            @click.stop="trackOfferClick(badge.offer, badge.url, 'price-row')"
          >
            <span class="v-btn__overlay" /><span class="v-btn__underlay" />
            <span class="v-btn__content">
              <!-- Merchant Favicon -->
              <img
                v-if="badge.favicon"
                :src="badge.favicon"
                :alt="badge.merchantName"
                class="product-price-rows__favicon"
                width="16"
                height="16"
              />
              <i
                v-else
                class="v-icon notranslate product-price-rows__fallback-icon"
                style="font-size: 16px; height: 16px; width: 16px"
              >
                <svg
                  class="v-icon__svg"
                  xmlns="http://www.w3.org/2000/svg"
                  viewBox="0 0 24 24"
                  role="img"
                  aria-hidden="true"
                >
                  <path
                    :d="badge.appearance === 'new' ? mdiTagOutline : mdiRecycle"
                  />
                </svg>
              </i>

              <!-- Price -->
              <span class="product-price-rows__amount">
                {{ badge.price }}
              </span>

              <!-- Merchant name -->
              <span
                v-if="badge.merchantName"
                class="product-price-rows__merchant"
                data-testid="price-row-merchant"
              >
                {{ badge.merchantName }}
              </span>
            </span>
          </a>

          <!-- Trend: its tooltip is created on the first hover or keyboard focus. -->
          <i
            v-if="badge.trendIcon"
            class="v-icon notranslate v-icon--size-small product-price-rows__trend"
            :class="badge.trendColor ? `text-${badge.trendColor}` : undefined"
            :tabindex="badge.trendDescription ? 0 : undefined"
            :role="badge.trendDescription ? 'img' : undefined"
            :aria-label="badge.trendDescription || undefined"
            @mouseenter="activateTrendTooltip(badge, $event)"
            @focus="activateTrendTooltip(badge, $event)"
            @mouseleave="trendTooltips.close(badge.key)"
            @blur="trendTooltips.close(badge.key)"
          >
            <svg
              class="v-icon__svg"
              xmlns="http://www.w3.org/2000/svg"
              viewBox="0 0 24 24"
              role="img"
              aria-hidden="true"
            >
              <path :d="badge.trendIcon" />
            </svg>
          </i>
          <v-tooltip
            v-if="
              badge.trendDescription && trendTooltips.activators.has(badge.key)
            "
            v-model="trendTooltips.open[badge.key]"
            :activator="trendTooltips.activators.get(badge.key)"
            location="bottom"
            :text="badge.trendDescription"
          />

          <!-- Alternatives Dropdown: the menu is created on the first opening. -->
          <button
            v-if="badge.alternatives.length"
            v-ripple.center
            type="button"
            class="v-btn v-btn--icon v-btn--density-compact v-btn--variant-text product-price-rows__more-btn"
            style="width: 20px; height: 20px"
            aria-haspopup="menu"
            :aria-expanded="Boolean(menus.open[badge.key])"
            @click.stop.prevent="menus.activate(badge.key, $event)"
            @keydown.down.up.prevent="openMenuByArrow(badge.key, $event)"
          >
            <span class="v-btn__overlay" /><span class="v-btn__underlay" />
            <span class="v-btn__content">
              <i class="v-icon notranslate v-icon--size-default">
                <svg
                  class="v-icon__svg"
                  xmlns="http://www.w3.org/2000/svg"
                  viewBox="0 0 24 24"
                  role="img"
                  aria-hidden="true"
                >
                  <path :d="mdiChevronDown" />
                </svg>
              </i>
            </span>
          </button>
          <v-menu
            v-if="menus.activators.has(badge.key)"
            v-model="menus.open[badge.key]"
            :activator="menus.activators.get(badge.key)"
            location="bottom end"
            :close-on-content-click="true"
          >
            <v-list
              :ref="list => setMenuList(badge.key, list)"
              density="compact"
              nav
              class="product-price-rows__menu-list"
            >
              <v-list-item
                v-for="alt in badge.alternatives"
                :key="alt.id"
                :href="alt.url"
                target="_blank"
                :rel="AFFILIATE_LINK_REL"
                :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
                class="product-price-rows__menu-item"
                @click="
                  trackOfferClick(alt.offer, alt.url, 'price-row-alternative')
                "
              >
                <template #prepend>
                  <img
                    v-if="alt.favicon"
                    :src="alt.favicon"
                    :alt="alt.merchantName"
                    width="16"
                    height="16"
                    class="mr-2"
                  />
                  <v-icon v-else :icon="mdiStore" size="16" class="mr-2" />
                </template>

                <div
                  class="d-flex justify-space-between align-center w-100 gap-4"
                >
                  <span
                    class="font-weight-semibold text-truncate"
                    style="max-width: 100px"
                  >
                    {{ alt.merchantName }}
                  </span>
                  <span v-if="alt.conditionLabel" class="text-body-small">
                    {{ alt.conditionLabel }}
                  </span>
                  <span class="font-weight-bold text-action-secondary">
                    {{ alt.priceLabel }}
                  </span>
                </div>
              </v-list-item>
            </v-list>
          </v-menu>
        </div>
      </div>
    </template>
    <p v-if="lineBadges.length" class="product-price-rows__count">
      {{ formatOffersCount(product, translatePlural) }}
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, useSlots } from 'vue'
import {
  mdiTagOutline,
  mdiRecycle,
  mdiChevronDown,
  mdiStore,
  mdiTrendingDown,
  mdiTrendingNeutral,
  mdiTrendingUp,
} from '@mdi/js'
import { useDeferredOverlay } from '~/composables/useDeferredOverlay'
import { useProductPriceTrend } from '~/composables/useProductPriceTrend'
import { useAnalytics } from '~/composables/useAnalytics'
import { useOfferPlacement } from '~/composables/useOfferPlacement'
import type {
  ProductCardDto,
  ProductDto,
  ProductAggregatedPriceDto,
  ProductCardOfferDto,
  ProductLinePriceDto,
} from '~~/shared/api-client'
import {
  formatBestPrice,
  formatOffersCount,
  formatPrice,
  resolveOfferHref,
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'
import {
  isRefurbished,
  offersOfBucket,
  type OfferBucket,
} from '~~/shared/utils/offer-condition'
import { resolveProductCardName } from '~/utils/_product-title-resolver'

const props = defineProps<{
  product: ProductDto | ProductCardDto
  variant?: 'default' | 'compact'
  /** Number of offer lines shown, in order (new, occasion, best price); all by default. */
  limit?: number
  /** For the links of a line towards its pages. */
  nofollowLinks?: boolean
}>()

defineSlots<{
  /** Rendered alone, without the rows box, when no offer line shows; it also replaces the "price unavailable" line (ListProductCard). */
  empty?: () => unknown
}>()
const slots = useSlots()

const { t, n, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const marketCurrency = useMarketCurrency()
const {
  extractTokenFromLink,
  isClientContribLink,
  trackAffiliateClick,
  trackProductRedirect,
} = useAnalytics()

const affiliationContentPath = useAffiliationContentPath()
const blockPlacement = useOfferPlacement()

// Listing cards carry `ProductCardOfferDto`, the product page `ProductAggregatedPriceDto`.
type PriceOffer = ProductAggregatedPriceDto | ProductCardOfferDto

const resolveUrl = (offer: PriceOffer | undefined) => {
  if (!offer) return undefined
  return resolveOfferHref(offer, affiliationContentPath.value)
}

// Always format the numeric price with the shared formatter, like the hero
// and the price section. The backend `shortPrice` string is built with the
// server locale (dot decimal, trailing zero dropped, e.g. "1280.5"): it only
// serves as a last resort when no numeric price is available.
const formatOfferPrice = (offer: PriceOffer | undefined): string | null => {
  if (!offer) return null
  const price = offer.price

  if (typeof price === 'number' && Number.isFinite(price)) {
    return formatPrice(price, n, offer.currency ?? undefined)
  }

  return offer.shortPrice?.trim() || null
}

const { resolveShownTrend, resolvePriceTrendTone, formatTrendTooltip } =
  useProductPriceTrend()

// SVG paths of `resolveTrendIcon`: a plain `<svg>` does not resolve `mdi-*` names.
const resolveTrendIcon = (tone: 'decrease' | 'increase' | 'stable') => {
  switch (tone) {
    case 'decrease':
      return mdiTrendingDown
    case 'increase':
      return mdiTrendingUp
    default:
      return mdiTrendingNeutral
  }
}

const trendTooltips = useDeferredOverlay()
const menus = useDeferredOverlay()

type MenuList = {
  $el: HTMLElement
  focus: (location: 'first' | 'last', options?: FocusOptions) => void
}
const menuLists = new Map<string, MenuList>()

const setMenuList = (key: string, list: unknown) => {
  if (list) {
    menuLists.set(key, list as MenuList)
  } else {
    menuLists.delete(key)
  }
}

/** Frames left to the menu to render its offers, as in Vuetify's `VMenu`. */
const MENU_FOCUS_ATTEMPTS = 10

/**
 * Opens the menu and moves the focus to its first offer (last one with the up arrow) (GOU-5570).
 *
 * `VMenu` does not do it here: the key that creates the menu comes before its listeners, and with a `v-model` it
 * reads the state of before the key, so it gives up. Once open, its own listener handles the arrows.
 */
const openMenuByArrow = (key: string, event: KeyboardEvent) => {
  if (menus.open[key]) {
    return
  }
  menus.activate(key, event)

  const location = event.key === 'ArrowUp' ? 'last' : 'first'
  const focusOffer = (attemptsLeft: number) => {
    if (!menus.open[key]) {
      return
    }
    const list = menuLists.get(key)
    // The menu is not placed yet: a scroll would follow its temporary position.
    list?.focus(location, { preventScroll: true })
    if (!list?.$el.contains(document.activeElement) && attemptsLeft > 1) {
      requestAnimationFrame(() => focusOffer(attemptsLeft - 1))
    }
  }
  requestAnimationFrame(() => focusOffer(MENU_FOCUS_ATTEMPTS))
}

const activateTrendTooltip = (badge: Badge, event: Event) => {
  if (badge.trendDescription) {
    trendTooltips.activate(badge.key, event)
  }
}

const resolveTrendColor = (tone: string): string | undefined => {
  switch (tone) {
    case 'decrease':
      return 'success' // Price down is good
    case 'increase':
      return 'error' // Price up is bad
    case 'stable':
      return 'neutral'
    default:
      return undefined
  }
}

// Generate deterministic ID from offer URL to avoid SSR hydration mismatches
const deterministicId = (url?: string, index: number = 0) =>
  url ? `row-${url.slice(-12).replace(/[^a-z0-9]/gi, '-')}` : `row-${index}`

type AlternativeOffer = {
  id: string
  merchantName: string
  /** State of the offer, only when it is not the one of the row. */
  conditionLabel: string | null
  priceLabel: string
  favicon?: string
  url?: string
  offer: PriceOffer
}

const resolveUsedLabel = (offer: PriceOffer) =>
  isRefurbished(offer.condition)
    ? t('product.price.condition.REFURBISHED')
    : t('category.products.pricing.occasionOfferLabel')

const getBucketOffers = (bucket: OfferBucket): PriceOffer[] =>
  offersOfBucket<PriceOffer>(props.product.offers?.offersByCondition, bucket)

const getAlternatives = (
  bucket: OfferBucket,
  bestOffer: PriceOffer
): AlternativeOffer[] => {
  const offers = getBucketOffers(bucket)

  // The only offer of a bucket is the best one, even when its link differs.
  return offers.length < 2
    ? []
    : offers
        .filter(o => o.url !== bestOffer.url)
        .map((o, index) => ({
          id: deterministicId(o.url ?? undefined, index),
          merchantName: o.datasourceName ?? t('product.price.unknownMerchant'),
          conditionLabel:
            isRefurbished(o.condition) === isRefurbished(bestOffer.condition)
              ? null
              : resolveUsedLabel(o),
          priceLabel:
            formatOfferPrice(o) || t('category.products.priceUnavailable'),
          favicon: o.favicon ?? undefined,
          url: resolveUrl(o), // Apply same URL resolution logic
          offer: o,
        }))
}

type Badge = {
  key: string
  label: string
  price: string
  appearance: 'new' | 'occasion' | 'default'
  refurbished?: boolean
  trendIcon?: string
  trendColor?: string
  trendDescription?: string | null
  favicon?: string
  merchantName?: string
  url?: string
  /** Page of the line that has the price, instead of an offer. */
  to?: string
  offer?: PriceOffer
  alternatives: AlternativeOffer[]
}

const lineBadge = (price: ProductLinePriceDto | undefined): Badge[] => {
  if (typeof price?.price !== 'number' || !price.fullSlug) {
    return []
  }
  const isNew = price.condition === 'NEW'
  return [
    {
      key: isNew ? 'new' : 'occasion',
      label: isNew
        ? t('category.products.pricing.newOfferLabel')
        : t('category.products.pricing.occasionOfferLabel'),
      price: formatPrice(price.price, n, price.currency),
      appearance: isNew ? 'new' : 'occasion',
      to: price.fullSlug,
      alternatives: [],
    },
  ]
}

/** Prices of the line that the card stands for; on one row, the price that the list sorts and filters. */
const lineBadges = computed<Badge[]>(() => {
  const line = props.product.offers?.line
  return props.limit === 1
    ? lineBadge(line?.bestPrice)
    : [...lineBadge(line?.newPrice), ...lineBadge(line?.usedPrice)]
})

const offerBadges = computed<Badge[]>(() => {
  if (lineBadges.value.length) {
    return lineBadges.value
  }
  const entries: Badge[] = []
  const newOffer = props.product.offers?.bestNewOffer
  const occasionOffer = props.product.offers?.bestOccasionOffer
  const newTrend = resolveShownTrend(props.product.offers?.newTrend, newOffer)
  const occasionTrend = resolveShownTrend(
    props.product.offers?.occasionTrend,
    occasionOffer
  )

  if (newOffer) {
    const formatted = formatOfferPrice(newOffer)
    const url = resolveUrl(newOffer)
    const tone = resolvePriceTrendTone(newTrend)
    if (formatted) {
      entries.push({
        key: 'new',
        label: t('category.products.pricing.newOfferLabel'),
        price: formatted,
        appearance: 'new',
        trendIcon: newTrend ? resolveTrendIcon(tone) : undefined,
        trendColor: resolveTrendColor(tone),
        trendDescription: formatTrendTooltip(
          newTrend,
          newOffer.currency ?? marketCurrency
        ),
        favicon: newOffer.favicon ?? undefined,
        merchantName: newOffer.datasourceName ?? undefined,
        url,
        offer: newOffer,
        alternatives: getAlternatives('new', newOffer),
      })
    }
  }

  if (occasionOffer) {
    const formatted = formatOfferPrice(occasionOffer)
    const url = resolveUrl(occasionOffer)
    const tone = resolvePriceTrendTone(occasionTrend)
    if (formatted) {
      entries.push({
        key: 'occasion',
        label: resolveUsedLabel(occasionOffer),
        price: formatted,
        appearance: 'occasion',
        refurbished: isRefurbished(occasionOffer.condition),
        trendIcon: occasionTrend ? resolveTrendIcon(tone) : undefined,
        trendColor: resolveTrendColor(tone),
        trendDescription: formatTrendTooltip(
          occasionTrend,
          occasionOffer.currency ?? marketCurrency
        ),
        favicon: occasionOffer.favicon ?? undefined,
        merchantName: occasionOffer.datasourceName ?? undefined,
        url,
        offer: occasionOffer,
        alternatives: getAlternatives('occasion', occasionOffer),
      })
    }
  }

  // NOTE: If we want to fallback to "Best Price" generic if no specific new/used logic matches?
  // The request implies "condition row", so we usually expect New/Occasion.
  // But if both missing but there is a price?
  if (!entries.length) {
    const fallbackOffer = props.product.offers?.bestPrice
    const formatted =
      formatOfferPrice(fallbackOffer) ??
      (slots.empty ? null : formatBestPrice(props.product, t, n))
    // An out-of-stock offer is never labelled as the best price.
    if (
      formatted &&
      formatted !== '—' &&
      fallbackOffer?.quantityInStock !== 0
    ) {
      // Only show if valid price
      const url = resolveUrl(fallbackOffer)
      entries.push({
        key: 'best',
        label: t('category.products.pricing.bestOfferLabel'),
        price: formatted,
        appearance: 'default',
        favicon: fallbackOffer?.favicon ?? undefined,
        merchantName: fallbackOffer?.datasourceName ?? undefined,
        url,
        offer: fallbackOffer,
        alternatives: [],
      })
    }
  }

  return entries
})

const shownBadges = computed(() =>
  props.limit !== undefined
    ? offerBadges.value.slice(0, props.limit)
    : offerBadges.value
)

const productGtin = computed(
  () => props.product.gtin ?? props.product.base?.gtin ?? null
)
const productCategorySlug = computed(() => {
  const fullSlug = props.product.fullSlug?.trim()

  return fullSlug?.split('/').filter(Boolean)[0] ?? null
})

const trackOfferClick = (
  offer: PriceOffer | undefined,
  link: string | undefined,
  placement: 'price-row' | 'price-row-alternative'
) => {
  if (!isClientContribLink(link)) {
    return
  }

  const token = extractTokenFromLink(link)
  const merchantName = offer?.datasourceName ?? null
  const eventPlacement = blockPlacement ?? placement

  trackProductRedirect({
    token,
    placement: eventPlacement,
    source: merchantName,
    url: link,
  })
  trackAffiliateClick({
    token,
    url: link,
    merchantName,
    placement: eventPlacement,
    productId: productGtin.value,
    gtin: productGtin.value,
    vertical: props.product.base?.vertical ?? null,
    categorySlug: productCategorySlug.value,
    price: offer?.price ?? null,
    currency: offer?.currency ?? null,
    condition: offer?.condition ?? null,
  })
}
</script>

<style scoped lang="sass">
.product-price-rows
  --price-rows-label-min: 4rem
  // The rows share the label column: as wide as the longest of « Neuf » and « Occasion » in the language, so the word
  // stays on one line and the prices stay aligned (GOU-5775).
  display: grid
  grid-template-columns: minmax(var(--price-rows-label-min), max-content) minmax(0, 1fr)
  column-gap: 0.25rem
  border: 1px solid rgba(var(--v-theme-border-primary), 0.15)
  border-radius: 8px
  overflow: hidden
  background: rgba(var(--v-theme-surface-default), 0.6)
  backdrop-filter: blur(4px)

  &__row
    display: grid
    grid-column: 1 / -1
    grid-template-columns: subgrid
    align-items: center
    padding: 0.25rem 0.5rem
    gap: 0.25rem
    min-height: 32px /* Consistent height */

    &:not(:last-child)
      border-bottom: 1px solid rgba(var(--v-theme-border-primary), 0.15)

    &--new
      .product-price-rows__label
         color: rgb(var(--v-theme-action-secondary))
      .product-price-rows__amount
         font-weight: 700
         color: rgb(var(--v-theme-text-primary))

    &--occasion
      .product-price-rows__label
         color: rgb(var(--v-theme-text-accent))
      .product-price-rows__amount
         font-weight: 700
         color: rgb(var(--v-theme-text-primary))

  &__label
    font-size: 0.7rem
    text-transform: uppercase
    font-weight: 700
    letter-spacing: 0.05em
    opacity: 0.85
    white-space: nowrap
    flex-shrink: 0

  &__offer
    display: flex
    align-items: center
    gap: inherit
    min-width: 0

  // « Meilleur prix » is alone in its card: it keeps its two lines.
  &__row--default .product-price-rows__label
    width: min-content
    white-space: normal

  // « Reconditionné » is wider than the column of « Neuf » and « Occasion »: it stays out of it and, in a narrow card,
  // the price goes under it.
  &__row--refurbished
    display: flex
    flex-wrap: wrap

    .product-price-rows__offer
      display: contents

    .product-price-rows__content
      flex-basis: 11.5rem

  &__content
    flex: 1
    min-width: 0
    height: auto !important
    text-transform: none
    letter-spacing: normal
    border-radius: 4px

    :deep(.v-btn__content)
      display: flex
      align-items: center
      justify-content: flex-start
      // In a narrow card, the merchant goes under the price instead of being cut to a letter or two (GOU-5786).
      flex-wrap: wrap
      gap: 0 0.35rem
      width: 100%
      text-align: left

    :deep(.v-btn__overlay)
      border-radius: inherit

  // The price of a line has no merchant to send under it: "from" stays next to the amount.
  &__content--line :deep(.v-btn__content)
    flex-wrap: nowrap

  &__favicon
    border-radius: 2px
    object-fit: contain
    flex-shrink: 0

  &__fallback-icon
    opacity: 0.6

  &__amount
    font-size: 1.4rem
    font-weight: 700
    white-space: nowrap

  &__from
    font-size: 0.75rem
    color: rgb(var(--v-theme-text-secondary))

  &__count
    grid-column: 1 / -1
    margin: 0
    padding: 0.25rem 0.5rem
    font-size: 0.75rem
    color: rgb(var(--v-theme-text-secondary))

  &__merchant
    // Width under which it leaves the line of the price: the minimum of mobile-overflow.spec.ts.
    flex: 1 1 2.5rem
    min-width: 0
    font-size: 0.75rem
    font-weight: 600
    color: rgb(var(--v-theme-text-secondary))
    overflow: hidden
    text-overflow: ellipsis
    white-space: nowrap

  &__trend
    opacity: 0.8
    flex-shrink: 0

  &__more-btn
    opacity: 0.6
    flex-shrink: 0
    margin-left: -2px /* Tighten layout */
    &:hover
      opacity: 1
      background: rgba(0,0,0,0.05)

  &__menu-list
     min-width: 200px

.product-price-rows--compact
  --price-rows-label-min: 3.25rem
  border-radius: 6px
  column-gap: 0.3rem

  .product-price-rows__row
    min-height: 20px
    padding: 0.1rem 0.35rem
    gap: 0.3rem

  .product-price-rows__label
    font-size: 0.55rem

  .product-price-rows__amount
    font-size: 0.9rem

  .product-price-rows__favicon
    width: 14px
    height: 14px

// DA v1: the 0.85 opacity drops the label (action.secondary / text.accent on the translucent row) under 4.5:1 in the
// light theme (GOU-3977), so the v1 themes write it fully opaque.
.v-theme--nudger-v1 .product-price-rows__label,
.v-theme--dark-v1 .product-price-rows__label
  opacity: 1
</style>
