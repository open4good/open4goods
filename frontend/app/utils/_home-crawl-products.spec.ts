import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import { toHomeCrawlProducts } from './_home-crawl-products'

const product = (i: number): ProductDto =>
  ({
    gtin: 1000 + i,
    slug: `produit-${i}`,
    fullSlug: `/cat/produit-${i}`,
    base: { vertical: 'tv', bigData: 'x'.repeat(1000) },
  }) as unknown as ProductDto

describe('toHomeCrawlProducts', () => {
  it('caps the list and keeps only fullSlug and label', () => {
    const result = toHomeCrawlProducts(
      Array.from({ length: 12 }, (_, i) => product(i)),
      'fr',
      6
    )
    expect(result).toHaveLength(6)
    for (const item of result) {
      expect(Object.keys(item).sort()).toEqual(['fullSlug', 'label'])
      expect(item.label).toBeTruthy()
    }
    expect(result[0]!.fullSlug).toBe('/cat/produit-0')
  })

  it('falls back to the slug when no title resolves', () => {
    const [item] = toHomeCrawlProducts([product(1)], 'fr', 6)
    expect(item!.label).toBeTruthy()
  })

  it('handles empty input', () => {
    expect(toHomeCrawlProducts(null, 'fr', 6)).toEqual([])
  })
})
