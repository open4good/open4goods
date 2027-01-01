import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  AFFILIATION_CONTENT_QUERY_PARAM,
  sanitizeAffiliationContentPath,
} from '~~/shared/utils/affiliation-content-path'

type NumberFormatFn = (
  value: number,
  options?: Intl.NumberFormatOptions
) => string
type TranslateFn = (key: string, params?: Record<string, unknown>) => string
type PluralizeFn = (
  key: string,
  count: number,
  params?: Record<string, unknown>
) => string

export const formatPrice = (
  price: number,
  n: NumberFormatFn,
  currency?: string
): string => {
  if (currency) {
    try {
      return n(price, { style: 'currency', currency })
    } catch {
      return `${n(price, {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      })} ${currency}`.trim()
    }
  }

  return n(price, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/**
 * Formats the numeric price of an offer like the product page ("1 067,88 €"
 * in fr-FR), or returns null without a finite price. The backend `shortPrice`
 * is never shown: it is built with the server locale and rounded to one
 * decimal ("1067.9").
 */
export const formatOfferPrice = (
  offer: { price?: number | null; currency?: string | null } | null | undefined,
  n: NumberFormatFn,
  fallbackCurrency?: string | null
): string | null => {
  const price = offer?.price
  if (typeof price !== 'number' || !Number.isFinite(price)) {
    return null
  }

  return formatPrice(price, n, offer?.currency ?? fallbackCurrency ?? undefined)
}

/**
 * What a list shows, sorts and filters for a product: the values of its line when it stands for one (GOU-5763),
 * otherwise those of its page.
 */
const listedOffers = (product: ProductDto | ProductCardDto) =>
  product.offers?.line ?? product.offers

export const formatBestPrice = (
  product: ProductDto | ProductCardDto,
  t: TranslateFn,
  n: NumberFormatFn
): string => {
  const { price, currency } = listedOffers(product)?.bestPrice ?? {}

  if (price == null) {
    return t('category.products.priceUnavailable')
  }

  return formatPrice(price, n, currency ?? undefined)
}

export const formatOffersCount = (
  product: ProductDto | ProductCardDto,
  translatePlural: PluralizeFn
): string => {
  const count = listedOffers(product)?.offersCount ?? 0
  return translatePlural('category.products.offerCount', count, { count })
}

/** rel for outbound affiliate/offer links — Google requires `sponsored` for paid links.
 * No `noreferrer`: /contrib/ reads the nudger.fr Referer for the click origin
 * path, see AFFILIATE_LINK_REFERRER_POLICY. */
export const AFFILIATE_LINK_REL = 'sponsored nofollow noopener'

/** referrerpolicy for the same links: the Referer is sent to /contrib/ on
 * nudger.fr (click origin path) but never to a merchant or network origin. */
export const AFFILIATE_LINK_REFERRER_POLICY = 'same-origin'

/**
 * Opens an affiliate/offer link in a new tab with the same rel and referrer
 * policy as the anchors (window.open cannot set a referrer policy).
 */
export const openAffiliateLinkInNewTab = (href: string): void => {
  const anchor = document.createElement('a')
  anchor.href = href
  anchor.target = '_blank'
  anchor.rel = AFFILIATE_LINK_REL
  anchor.referrerPolicy = AFFILIATE_LINK_REFERRER_POLICY
  anchor.style.display = 'none'
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
}

/**
 * Adds `?from=<article path>` to a `/contrib/<token>` link when the visitor
 * read a blog article or guide earlier in this tab (GOU-1829). Other links
 * (merchant URLs) are returned untouched.
 */
export const withAffiliationContent = <T extends string | null | undefined>(
  href: T,
  contentPath?: string | null
): T => {
  if (!href || !href.startsWith('/contrib/') || href.includes('?')) {
    return href
  }
  const path = sanitizeAffiliationContentPath(contentPath)
  return path
    ? (`${href}?${AFFILIATION_CONTENT_QUERY_PARAM}=${encodeURIComponent(path)}` as T)
    : href
}

export const resolveOfferHref = (
  offer: {
    affiliationToken?: string | null
    url?: string | null
  },
  contentPath?: string | null
): string | undefined =>
  offer.affiliationToken
    ? withAffiliationContent(`/contrib/${offer.affiliationToken}`, contentPath)
    : withAffiliationContent(offer.url ?? undefined, contentPath)

/** Single-sourced condition color grammar, used everywhere a "new" vs
 * "occasion" offer badge/chip renders. */
export const NEW_CONDITION_COLOR = 'success'
export const OCCASION_CONDITION_COLOR = 'secondary'
