import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import { normalizeEnergyClass } from '~/utils/_product-energy-class'
import type { ProductDto } from '~~/shared/api-client'
import type {
  HomeFeaturedProduct,
  HomeFeaturedProductImage,
} from '~~/shared/types/home-featured-product'
import { DEFAULT_EDITION, type Edition } from '~~/shared/utils/editions'

/**
 * Products the home page can show in detail, by preference: the first valid one is shown. Each has its cut-out image in
 * `app/public/homepage/vitrine/`. Choose rated washing machines and dishwashers with several new offers: they share the
 * six values of the section.
 */
export const HOME_FEATURED_PRODUCTS: readonly {
  gtin: string
  image: HomeFeaturedProductImage
}[] = [
  {
    gtin: '8447562034692',
    image: {
      src: '/homepage/vitrine/produit-cecotec-eu01-122326.webp',
      width: 847,
      height: 1100,
    },
  },
  {
    gtin: '6901101830135',
    image: {
      src: '/homepage/vitrine/produit-hisense-wf3s8043bw3.webp',
      width: 893,
      height: 1100,
    },
  },
  {
    gtin: '4242005502561',
    image: {
      src: '/homepage/vitrine/produit-bosch-sms6ecc12e.webp',
      width: 768,
      height: 1100,
    },
  },
]

/** Same threshold as the price section of the product page, which shows no lowest nor highest price below it. */
const MIN_HISTORY_POINTS = 3

const isPositive = (value: unknown): value is number =>
  typeof value === 'number' && Number.isFinite(value) && value > 0

type Offers = NonNullable<ProductDto['offers']>

const resolvePriceRange = (offers: Offers, price: number) => {
  const prices = (offers.newHistory?.entries ?? [])
    .map(entry => entry.price)
    .filter(isPositive)
  // An offer of another barcode of the product is not compared with the history of this one (ADR 0027).
  if (prices.length < MIN_HISTORY_POINTS || offers.bestNewOffer?.twinGtin) {
    return undefined
  }

  const lowest = Math.min(...prices)
  const highest = Math.max(...prices)
  return lowest < highest && price >= lowest && price <= highest
    ? { lowest, highest }
    : undefined
}

const resolvePrice = (offers: ProductDto['offers']) => {
  const offer = offers?.bestNewOffer
  if (!offers || !isPositive(offer?.price) || offer.quantityInStock === 0) {
    return undefined
  }

  return {
    amount: offer.price,
    currency: offer.currency ?? 'EUR',
    range: resolvePriceRange(offers, offer.price),
  }
}

/**
 * Projects a product to what the home page shows, or returns null when it cannot be shown: no score or no page, and in
 * the French market no new offer in stock. The prices and the counts followed are those of that market: the other
 * editions get none. Scores follow the rules of the product page.
 */
export const projectHomeFeaturedProduct = (
  product: ProductDto,
  image: HomeFeaturedProductImage,
  edition: Edition
): HomeFeaturedProduct | null => {
  const isFrenchMarket = edition === DEFAULT_EDITION
  const { score, level, betterThanPercent } = resolveImpactScoreNote(product)
  const status = product.scores?.impactScore
  const firstOf =
    isFrenchMarket && status?.position === 1
      ? (status.ratedCount ?? undefined)
      : undefined
  const name = product.identity?.bestName ?? product.base?.bestName
  const verticalId = product.base?.vertical
  const path = product.fullSlug
  const price = isFrenchMarket ? resolvePrice(product.offers) : undefined
  const offer = price && product.offers?.bestNewOffer

  if (
    score === null ||
    !name ||
    !verticalId ||
    !path ||
    (isFrenchMarket && !price)
  ) {
    return null
  }

  // A value the product page marks as not verified is not put forward.
  const attribute = (key: string) => {
    const indexed = product.attributes?.indexedAttributes?.[key]
    return indexed?.unverified ? undefined : indexed
  }
  const numeric = (key: string) => {
    const value = attribute(key)?.numericValue
    return isPositive(value) ? value : undefined
  }

  return {
    name,
    verticalId,
    path,
    image,
    // The network may have imported the price long before it was read: same date as the product page (GOU-5190).
    checkedAt:
      offer?.importedAt ?? offer?.timeStamp ?? product.base?.lastChange,
    score: Number(score.toFixed(1)),
    level: level ?? undefined,
    // "Ranked better than 100 %" counts the product itself: that place needs its count (GOU-5103).
    betterThanPercent:
      betterThanPercent === 100 && !firstOf
        ? undefined
        : (betterThanPercent ?? undefined),
    firstOf,
    energyClass:
      normalizeEnergyClass(attribute('CLASSE_ENERGY')?.value) ??
      normalizeEnergyClass(product.eprel?.energyClass) ??
      undefined,
    waterPerCycle: numeric('WATER_CONSUMPTION'),
    warrantyYears: numeric('WARRANTY'),
    noiseDb: numeric('NOISE_LEVEL'),
    price,
  }
}
