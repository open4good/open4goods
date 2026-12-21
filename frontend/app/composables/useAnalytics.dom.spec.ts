import { describe, expect, it } from 'vitest'
import {
  buildAffiliateClickProps,
  normalizeAnalyticsSlug,
  resolveAnalyticsPageType,
  resolveAnalyticsHost,
  resolvePriceBucket,
} from './useAnalytics'

describe('useAnalytics affiliate properties', () => {
  it('normalizes merchant labels into stable slugs', () => {
    expect(normalizeAnalyticsSlug('Fnac / Darty Marketplace')).toBe(
      'fnac-darty-marketplace'
    )
    expect(normalizeAnalyticsSlug('Électro Dépôt')).toBe('electro-depot')
    expect(normalizeAnalyticsSlug('   ')).toBeNull()
  })

  it('extracts destination hosts without keeping full urls', () => {
    expect(
      resolveAnalyticsHost('https://www.example.com/path?token=secret')
    ).toBe('example.com')
    expect(resolveAnalyticsHost('/contrib/abc123')).toBeNull()
    expect(resolveAnalyticsHost('not a url')).toBeNull()
  })

  it('maps offer prices to low-cardinality buckets', () => {
    expect(resolvePriceBucket(12)).toBe('0-25')
    expect(resolvePriceBucket(99.99)).toBe('50-100')
    expect(resolvePriceBucket(1000)).toBe('1000-plus')
    expect(resolvePriceBucket(null)).toBeNull()
  })

  it('builds compact affiliate click props for Plausible custom properties', () => {
    const props = buildAffiliateClickProps({
      token: 'abc123',
      url: 'https://www.merchant.example/products/1?session=private',
      merchantName: 'Merchant Example',
      placement: 'offers-table',
      productId: 1234567890123,
      gtin: 1234567890123,
      vertical: 'televisions',
      categorySlug: 'tv',
      offerRank: 2,
      price: 349.9,
      currency: 'EUR',
      condition: 'NEW',
    })

    expect(props).toEqual({
      token: 'abc123',
      affiliatePlatform: 'unknown',
      merchantName: 'Merchant Example',
      merchantSlug: 'merchant-example',
      placement: 'offers-table',
      productId: 1234567890123,
      gtin: 1234567890123,
      vertical: 'televisions',
      categorySlug: 'tv',
      offerRank: 2,
      priceBucket: '250-500',
      currency: 'EUR',
      condition: 'NEW',
      destinationHost: 'merchant.example',
    })
    expect(props).not.toHaveProperty('url')
  })

  it('derives a stable page type from the route', () => {
    const slug = (...segments: string[]) => ({
      name: 'slug',
      path: `/${segments.join('/')}`,
      params: { slug: segments },
    })
    expect(resolveAnalyticsPageType(slug('televiseurs'))).toBe('category')
    expect(resolveAnalyticsPageType(slug('a', 'b', 'c'))).toBe('other')
    expect(resolveAnalyticsPageType({ name: 'index' })).toBe('home')
    expect(resolveAnalyticsPageType({ name: 'compare' })).toBe('compare')
    expect(resolveAnalyticsPageType({ name: 'search' })).toBe('search')
    expect(resolveAnalyticsPageType({ name: 'guides-slug' })).toBe('guide')
    expect(resolveAnalyticsPageType({ name: 'categorySlug-guideSlug' })).toBe(
      'guide'
    )
    expect(resolveAnalyticsPageType({ name: 'marques-slug' })).toBe('brand')
    expect(resolveAnalyticsPageType({ name: 'blog-slug' })).toBe('article')
    expect(resolveAnalyticsPageType({ name: 'contact' })).toBe('other')
    expect(resolveAnalyticsPageType(null)).toBe('other')
  })

  it('reads route names suffixed with the i18n locale, as in production', () => {
    const localized = (name: string, path = '/', slug?: string[]) => ({
      name: `${name}___fr-FR`,
      path,
      params: slug ? { slug } : {},
    })
    expect(
      resolveAnalyticsPageType(
        localized('slug', '/1234567890123-mon-produit', [
          '1234567890123-mon-produit',
        ])
      )
    ).toBe('product')
    expect(
      resolveAnalyticsPageType(
        localized('slug', '/televiseurs', ['televiseurs'])
      )
    ).toBe('category')
    expect(resolveAnalyticsPageType(localized('index'))).toBe('home')
    expect(resolveAnalyticsPageType(localized('compare'))).toBe('compare')
    expect(resolveAnalyticsPageType(localized('search'))).toBe('search')
    expect(resolveAnalyticsPageType(localized('guides-slug'))).toBe('guide')
    expect(resolveAnalyticsPageType(localized('categorySlug-guideSlug'))).toBe(
      'guide'
    )
    expect(resolveAnalyticsPageType(localized('marques-slug'))).toBe('brand')
    expect(resolveAnalyticsPageType(localized('blog-slug'))).toBe('article')
    expect(resolveAnalyticsPageType({ name: 'contact___de-AT' })).toBe('other')
  })

  it('detects product pages on the catch-all route', () => {
    expect(
      resolveAnalyticsPageType({
        name: 'slug',
        path: '/1234567890123-mon-produit',
        params: { slug: ['1234567890123-mon-produit'] },
      })
    ).toBe('product')
  })

  it('keeps pageType in affiliate click props', () => {
    expect(
      buildAffiliateClickProps({ token: 't', pageType: 'product' })
    ).toMatchObject({ pageType: 'product' })
  })
})
