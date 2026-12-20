import { describe, expect, it } from 'vitest'

import { distinctModels, normalizeModelPart } from './_distinct-models'

const product = (
  gtin: number,
  brand?: string | null,
  model?: string | null
) => ({
  gtin,
  identity: { brand, model },
})

describe('distinctModels (GOU-4605)', () => {
  it('keeps one line per model, the first variant, whatever its colour or storage', () => {
    const products = [
      product(6921815631408, 'OnePlus', 'Nord 6'),
      product(6921815631422, 'ONEPLUS', 'NORD-6'),
      product(6921815631446, 'oneplus ', ' nord  6'),
      product(1, 'Crosscall', 'Stellar-M6'),
    ]

    expect(distinctModels(products).map(item => item.gtin)).toEqual([
      6921815631408, 1,
    ])
  })

  it('keeps the order of the list and stops at the limit', () => {
    const products = [
      product(1, 'Crosscall', 'Stellar-M6'),
      product(2, 'OnePlus', 'Nord 6'),
      product(3, 'Crosscall', 'Core-Z5'),
      product(4, 'OnePlus', 'Nord6'),
      product(5, 'Fairphone', 'Gen. 6'),
      product(6, 'Apple', 'A3094'),
    ]

    expect(distinctModels(products, 3).map(item => item.gtin)).toEqual([
      1, 2, 3,
    ])
    expect(distinctModels(products).map(item => item.gtin)).toEqual([
      1, 2, 3, 5, 6,
    ])
  })

  it('never groups a product without brand or model', () => {
    const products = [
      product(1, 'OnePlus', null),
      product(2, 'OnePlus', ''),
      product(3, null, 'Nord 6'),
      product(4, '-', 'Nord 6'),
      product(1, 'OnePlus', null),
    ]

    expect(distinctModels(products).map(item => item.gtin)).toEqual([
      1, 2, 3, 4,
    ])
  })
})

describe('normalizeModelPart', () => {
  it('ignores case, accents, spaces and punctuation, like ModelVariants', () => {
    expect(normalizeModelPart(' Électrolux ')).toBe('ELECTROLUX')
    expect(normalizeModelPart('CORE-X5')).toBe(normalizeModelPart('core x5 '))
    expect(normalizeModelPart(' - ')).toBeNull()
    expect(normalizeModelPart(undefined)).toBeNull()
  })
})
