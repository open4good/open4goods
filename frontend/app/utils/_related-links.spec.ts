import { describe, expect, it } from 'vitest'
import { pickRelatedProducts, toRelatedProductLinks } from './_related-links'

describe('pickRelatedProducts', () => {
  it('drops the current product, duplicates and unroutable entries, then caps', () => {
    const products = [
      { gtin: 1, fullSlug: '/tv/1-a' },
      { gtin: 2, fullSlug: '/tv/2-b' },
      { gtin: 3, fullSlug: '/tv/2-b' },
      { gtin: 4 },
      { gtin: 5, fullSlug: '/tv/5-e' },
    ]

    expect(pickRelatedProducts(products, '1').map(p => p.fullSlug)).toEqual([
      '/tv/2-b',
      '/tv/5-e',
    ])
    expect(pickRelatedProducts(products, 1, 1)).toHaveLength(1)
    expect(pickRelatedProducts(null, 1)).toEqual([])
  })
})

describe('toRelatedProductLinks', () => {
  it('keeps only the slug and the title', () => {
    const links = toRelatedProductLinks(
      [
        {
          gtin: 1,
          fullSlug: '/tv/1-a',
          slug: '1-a',
          identity: { brand: 'lg', model: 'X1' },
          offers: { offersCount: 3 },
        } as never,
      ],
      'fr'
    )

    expect(links).toHaveLength(1)
    expect(Object.keys(links[0]!).sort()).toEqual(['fullSlug', 'title'])
    expect(links[0]!.fullSlug).toBe('/tv/1-a')
    expect(links[0]!.title).toContain('LG')
  })
})
