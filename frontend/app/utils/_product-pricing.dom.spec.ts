import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import {
  AFFILIATE_LINK_REL,
  formatBestPrice,
  formatOffersCount,
  formatOfferPrice,
  formatPrice,
  openAffiliateLinkInNewTab,
  resolveOfferHref,
  withAffiliationContent,
} from './_product-pricing'
import type {
  ProductAggregatedPriceDto,
  ProductDto,
} from '~~/shared/api-client'

const frNumberFormatter = (value: number, options?: Intl.NumberFormatOptions) =>
  new Intl.NumberFormat('fr-FR', options).format(value)

describe('formatPrice', () => {
  it('formats a EUR price using French locale conventions (comma decimal, no dot)', () => {
    const result = formatPrice(1890, frNumberFormatter, 'EUR')

    expect(result).not.toMatch(/\d\.\d/)
    expect(result).toContain('890')
  })

  it('formats a non-round price with two decimal digits, comma separated', () => {
    const result = formatPrice(433.2, frNumberFormatter, 'EUR')

    expect(result).not.toMatch(/\d\.\d/)
    expect(result).toMatch(/433,2/)
  })

  it('falls back to a plain localized number when no currency is given', () => {
    const result = formatPrice(1890, frNumberFormatter)

    expect(result).not.toMatch(/\d\.\d/)
    expect(result).toMatch(/^1.890,00$/u)
  })
})

describe('formatOfferPrice', () => {
  // Same `n` as the pages: vue-i18n in the French locale of the site.
  const { n } = createI18n({ legacy: false, locale: 'fr-FR' }).global
  const frEur = (value: number) =>
    new Intl.NumberFormat('fr-FR', {
      style: 'currency',
      currency: 'EUR',
    }).format(value)
  // Offer as front-api sends it: `shortPrice` is the server string, pattern
  // "0.#" (1067.88 -> "1067.9").
  const offer = (
    price?: number,
    currency?: 'EUR'
  ): ProductAggregatedPriceDto => ({
    price,
    currency,
    shortPrice: price == null ? null : String(Math.round(price * 10) / 10),
  })

  it('formats thousands and cents like the product page, without rounding (GOU-4598)', () => {
    const result = formatOfferPrice(offer(1067.88, 'EUR'), n)

    expect(result).toBe(frEur(1067.88))
    // Narrow no-break space between thousands, no-break space before the symbol.
    expect(result).toBe('1\u202f067,88\u00a0€')
  })

  it('always shows two decimals', () => {
    expect(formatOfferPrice(offer(433.2, 'EUR'), n)).toBe(frEur(433.2))
  })

  it('shows ,00 for a price without cents', () => {
    expect(formatOfferPrice(offer(999, 'EUR'), n)).toBe(frEur(999))
  })

  it('uses the fallback currency when the offer has none', () => {
    expect(formatOfferPrice(offer(1067.88), n, 'EUR')).toBe(frEur(1067.88))
  })

  it('returns null without a numeric price, never the shortPrice', () => {
    expect(formatOfferPrice(undefined, n)).toBeNull()
    expect(formatOfferPrice(null, n)).toBeNull()
    expect(formatOfferPrice(offer(undefined, 'EUR'), n)).toBeNull()
    const shortPriceOnly: ProductAggregatedPriceDto = {
      currency: 'EUR',
      shortPrice: '1067.9',
    }
    expect(formatOfferPrice(shortPriceOnly, n)).toBeNull()
  })
})

describe('formatBestPrice', () => {
  const translate = (key: string) => key

  it('renders the unavailable-price key when there is no best offer', () => {
    const product = { offers: {} } as ProductDto

    expect(formatBestPrice(product, translate, frNumberFormatter)).toBe(
      'category.products.priceUnavailable'
    )
  })

  it('formats the best offer price consistently with formatPrice', () => {
    const product = {
      offers: { bestPrice: { price: 999, currency: 'EUR' } },
    } as ProductDto

    const result = formatBestPrice(product, translate, frNumberFormatter)

    expect(result).not.toMatch(/\d\.\d/)
  })
})

describe('values of a line in a list (GOU-5763)', () => {
  const page = {
    offers: { offersCount: 3, bestPrice: { price: 700, currency: 'EUR' } },
  } as ProductDto
  const line = {
    offers: {
      ...page.offers,
      line: {
        offersCount: 60,
        bestPrice: { price: 424.98, currency: 'EUR' },
      },
    },
  } as ProductDto
  const count = (_key: string, value: number) => String(value)

  it('reads the line before the page', () => {
    expect(formatBestPrice(line, key => key, frNumberFormatter)).toContain(
      '424'
    )
    expect(formatOffersCount(line, count)).toBe('60')
    expect(formatBestPrice(page, key => key, frNumberFormatter)).toContain(
      '700'
    )
    expect(formatOffersCount(page, count)).toBe('3')
  })
})

describe('resolveOfferHref', () => {
  it('prefers the affiliation contrib redirect over the raw merchant url', () => {
    expect(
      resolveOfferHref({
        affiliationToken: 'abc123',
        url: 'https://merchant.example',
      })
    ).toBe('/contrib/abc123')
  })

  it('falls back to the raw url when there is no affiliation token', () => {
    expect(resolveOfferHref({ url: 'https://merchant.example' })).toBe(
      'https://merchant.example'
    )
  })

  it('adds ?from= to a /contrib/ url served without affiliationToken', () => {
    expect(
      resolveOfferHref(
        { affiliationToken: null, url: '/contrib/x' },
        '/blog/quelle-taille'
      )
    ).toBe('/contrib/x?from=%2Fblog%2Fquelle-taille')
  })

  it('leaves direct merchant urls and empty content state untouched', () => {
    expect(
      resolveOfferHref({ url: 'https://merchant.example' }, '/blog/a')
    ).toBe('https://merchant.example')
    expect(resolveOfferHref({ url: '/contrib/x' }, null)).toBe('/contrib/x')
  })
})

describe('affiliate link referrer handling (GOU-1184)', () => {
  it('keeps sponsored nofollow noopener but drops noreferrer', () => {
    expect(AFFILIATE_LINK_REL).toBe('sponsored nofollow noopener')
  })

  it('opens a new tab through a same-origin referrer anchor, then removes it', () => {
    const clicked: HTMLAnchorElement[] = []
    const clickSpy = vi
      .spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(function (this: HTMLAnchorElement) {
        clicked.push(this)
      })

    openAffiliateLinkInNewTab('/contrib/abc123')

    expect(clicked).toHaveLength(1)
    const [anchor] = clicked
    expect(anchor?.getAttribute('href')).toBe('/contrib/abc123')
    expect(anchor?.target).toBe('_blank')
    expect(anchor?.rel).toBe(AFFILIATE_LINK_REL)
    expect(anchor?.referrerPolicy).toBe('same-origin')
    expect(anchor?.isConnected).toBe(false)
    clickSpy.mockRestore()
  })
})

describe('withAffiliationContent (GOU-1829)', () => {
  it('adds the encoded article path to a contrib link', () => {
    expect(withAffiliationContent('/contrib/tok', '/blog/slug')).toBe(
      '/contrib/tok?from=%2Fblog%2Fslug'
    )
    expect(resolveOfferHref({ affiliationToken: 'tok' }, '/guides/four')).toBe(
      '/contrib/tok?from=%2Fguides%2Ffour'
    )
  })

  it('adds nothing without article context or for invalid paths', () => {
    expect(withAffiliationContent('/contrib/tok', null)).toBe('/contrib/tok')
    expect(withAffiliationContent('/contrib/tok', '/fours/x')).toBe(
      '/contrib/tok'
    )
    expect(resolveOfferHref({ affiliationToken: 'tok' })).toBe('/contrib/tok')
  })

  it('leaves merchant urls untouched', () => {
    expect(
      resolveOfferHref({ url: 'https://shop.example/p' }, '/blog/slug')
    ).toBe('https://shop.example/p')
  })
})
