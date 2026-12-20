import { describe, expect, it } from 'vitest'

import { buildBrandJsonLd } from './brand-jsonld'

describe('buildBrandJsonLd', () => {
  it('keeps the name and the canonical URL, and nothing else', () => {
    expect(
      buildBrandJsonLd({
        name: 'SAMSUNG',
        url: 'https://nudger.fr/marques/samsung',
      })
    ).toEqual({
      '@context': 'https://schema.org',
      '@type': 'Brand',
      name: 'SAMSUNG',
      url: 'https://nudger.fr/marques/samsung',
    })
  })

  it('omits the URL when none is known, and never a rating', () => {
    const jsonLd = buildBrandJsonLd({ name: 'SAMSUNG', url: null })

    expect(jsonLd).not.toHaveProperty('url')
    expect(jsonLd).not.toHaveProperty('aggregateRating')
  })
})
