import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import {
  collectConflictingAttributes,
  hasConflictingAttributes,
} from './_product-conflicts'

// Product 8806095815572 (GOU-3248): icecat and rakuten publish their own raw
// attribute names, each with a single source, while the indexed
// REPAIRABILITY_INDEX aggregates both values and carries the conflict.
const repairabilityConflict = {
  attributes: {
    indexedAttributes: {
      REPAIRABILITY_INDEX: {
        name: 'Indice de réparabilité',
        value: '3.2',
        numericValue: 3.2,
        sourcing: {
          bestValue: '3.2',
          conflicts: true,
          sources: [
            { datasourceName: 'icecat.biz', value: '3.2' },
            { datasourceName: 'rakuten.com', value: '8.5' },
          ],
        },
      },
      WEIGHT: { name: 'Poids', value: '0.162', sourcing: { conflicts: false } },
    },
    allAttributes: {
      "L'INDICE DE REPARABILITE": {
        name: "L'INDICE DE REPARABILITE",
        value: '3.2',
        sourcing: { conflicts: false },
      },
      'REPAIRABILITY INDEX': {
        name: 'REPAIRABILITY INDEX',
        value: '8.5',
        sourcing: { conflicts: false },
      },
    },
  },
} as unknown as ProductDto

describe('collectConflictingAttributes', () => {
  it('flags a cross-source conflict carried by an indexed attribute', () => {
    expect(hasConflictingAttributes(repairabilityConflict)).toBe(true)
    expect(collectConflictingAttributes(repairabilityConflict)).toEqual([
      expect.objectContaining({
        name: 'Indice de réparabilité',
        value: '3.2',
        sourcing: expect.objectContaining({ conflicts: true }),
      }),
    ])
  })

  it('keeps raw attribute conflicts after the indexed ones', () => {
    const product = {
      attributes: {
        indexedAttributes: {
          COLOR: { name: 'Couleur', sourcing: { conflicts: true } },
        },
        allAttributes: {
          COLOUR: { name: 'COLOUR', sourcing: { conflicts: true } },
        },
      },
    } as unknown as ProductDto

    expect(
      collectConflictingAttributes(product).map(attr => attr.name)
    ).toEqual(['Couleur', 'COLOUR'])
  })

  it('reports no conflict when every source agrees', () => {
    const product = {
      attributes: {
        indexedAttributes: {
          REPAIRABILITY_INDEX: { sourcing: { conflicts: false } },
        },
        allAttributes: { COLOUR: { sourcing: { conflicts: false } } },
      },
    } as unknown as ProductDto

    expect(hasConflictingAttributes(product)).toBe(false)
    expect(hasConflictingAttributes(null)).toBe(false)
  })
})
