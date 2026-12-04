import { describe, expect, it } from 'vitest'
import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  buildHeroAlternativeReference,
  pickHeroAlternative,
} from './_hero-alternative'

const fridge = (overrides: Partial<ProductDto> = {}): ProductDto =>
  ({
    gtin: '4242005267750',
    identity: { brand: 'BOSCH', model: 'KIN86VFE0' },
    scores: {
      scores: { ECOSCORE: { value: 8.6 } },
      impactScore: { realCriteriaCount: 4, totalCriteriaCount: 4 },
    },
    offers: { bestNewOffer: { price: 1280.53, currency: 'EUR' } },
    attributes: {
      indexedAttributes: {
        TOTAL_VOLUME: { value: '260', numericValue: 260 },
        INSTALLATION_TYPE: { value: 'INTÉGRÉ' },
      },
    },
    ...overrides,
  }) as unknown as ProductDto

const card = (overrides: Record<string, unknown> = {}): ProductCardDto =>
  ({
    gtin: '8003437056062',
    fullSlug: '/frigos/8003437056062-frigo-whirlpool-whc18d011c2fr',
    identity: { brand: 'WHIRLPOOL', model: 'WHC18D011C2 FR' },
    scores: {
      scores: { ECOSCORE: { value: 10.1 } },
      impactScore: { realCriteriaCount: 4, totalCriteriaCount: 4 },
    },
    offers: { bestNewOffer: { price: 799.99, currency: 'EUR' } },
    ...overrides,
  }) as unknown as ProductCardDto

describe('buildHeroAlternativeReference', () => {
  it('compares within the size band and on the installation type', () => {
    const reference = buildHeroAlternativeReference(fridge(), 'refrigerator')

    expect(reference).not.toBeNull()
    expect(reference!.filters).toContainEqual({
      field: 'attributes.indexed.TOTAL_VOLUME.numericValue',
      operator: 'range',
      min: 221,
      max: 299,
    })
    expect(reference!.filters).toContainEqual({
      field: 'attributes.indexed.INSTALLATION_TYPE.value',
      operator: 'term',
      terms: ['INTÉGRÉ'],
    })
    expect(reference!.filters).toContainEqual({
      field: 'price.minPrice.price',
      operator: 'range',
      max: 1280.53,
    })
  })

  it('gives up when the installation type is unknown: no unverifiable claim', () => {
    const product = fridge({
      attributes: {
        indexedAttributes: { TOTAL_VOLUME: { numericValue: 260 } },
      },
    } as Partial<ProductDto>)

    expect(buildHeroAlternativeReference(product, 'refrigerator')).toBeNull()
  })

  it('gives up without a score, a new price, a size or a category', () => {
    expect(
      buildHeroAlternativeReference(
        fridge({ scores: {} } as Partial<ProductDto>),
        'refrigerator'
      )
    ).toBeNull()
    expect(
      buildHeroAlternativeReference(
        fridge({ offers: {} } as Partial<ProductDto>),
        'refrigerator'
      )
    ).toBeNull()
    expect(
      buildHeroAlternativeReference(
        fridge({
          attributes: {
            indexedAttributes: { INSTALLATION_TYPE: { value: 'INTÉGRÉ' } },
          },
        } as Partial<ProductDto>),
        'refrigerator'
      )
    ).toBeNull()
    expect(buildHeroAlternativeReference(fridge(), '')).toBeNull()
  })

  it('needs no installation type where the category has none', () => {
    const tv = fridge({
      attributes: {
        indexedAttributes: { DIAGONALE_POUCES: { numericValue: 55 } },
      },
    } as Partial<ProductDto>)

    const reference = buildHeroAlternativeReference(tv, 'tv')
    expect(reference?.filters).toContainEqual({
      field: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
      operator: 'range',
      min: 49.5,
      max: 60.5,
    })
  })
})

describe('pickHeroAlternative', () => {
  const reference = buildHeroAlternativeReference(fridge(), 'refrigerator')!

  it('keeps the first candidate that passes every check', () => {
    const first = card()
    expect(pickHeroAlternative([first, card({ gtin: '1' })], reference)).toBe(
      first
    )
  })

  it('skips the product itself and the other variants of its model', () => {
    const self = card({ gtin: '4242005267750' })
    const variant = card({
      gtin: '4242005267751',
      identity: { brand: 'Bosch', model: 'KIN86-VFE0' },
    })
    expect(pickHeroAlternative([self, variant], reference)).toBeNull()
  })

  it('needs a strictly higher score as displayed', () => {
    const tied = card({ scores: { scores: { ECOSCORE: { value: 8.64 } } } })
    expect(pickHeroAlternative([tied], reference)).toBeNull()
  })

  it('needs a best new offer strictly cheaper than the product', () => {
    const dearer = card({ offers: { bestNewOffer: { price: 1299 } } })
    const samePrice = card({ offers: { bestNewOffer: { price: 1280.53 } } })
    const usedOnly = card({ offers: { bestOccasionOffer: { price: 500 } } })
    expect(
      pickHeroAlternative([dearer, samePrice, usedOnly], reference)
    ).toBeNull()
  })

  it('compares new against new when the product opens on a used offer (GOU-3462)', () => {
    // Hero of the product: best used offer 314.99, best new offer 699.99.
    const openedOnUsed = buildHeroAlternativeReference(
      fridge({
        offers: {
          bestPrice: { price: 314.99, currency: 'EUR' },
          bestOccasionOffer: { price: 314.99, currency: 'EUR' },
          bestNewOffer: { price: 699.99, currency: 'EUR' },
        },
      } as Partial<ProductDto>),
      'refrigerator'
    )!
    expect(openedOnUsed.newPrice).toBe(699.99)
    expect(openedOnUsed.filters).toContainEqual({
      field: 'price.minPrice.price',
      operator: 'range',
      max: 699.99,
    })
    const alternative = card({ offers: { bestNewOffer: { price: 549.99 } } })
    expect(pickHeroAlternative([alternative], openedOnUsed)).toBe(alternative)
  })

  it('needs criteria at least as complete as the product', () => {
    const sparser = card({
      scores: {
        scores: { ECOSCORE: { value: 10.1 } },
        impactScore: { realCriteriaCount: 3, totalCriteriaCount: 4 },
      },
    })
    expect(pickHeroAlternative([sparser], reference)).toBeNull()
  })

  it('needs a page to link to', () => {
    expect(pickHeroAlternative([card({ fullSlug: '' })], reference)).toBeNull()
  })
})
