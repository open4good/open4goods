import { describe, expect, it } from 'vitest'

import { resolveQuestionPrefill } from './question-prefill'

describe('resolveQuestionPrefill', () => {
  it('reads vertical, product and a known entry point', () => {
    expect(
      resolveQuestionPrefill({
        vertical: 'tv',
        produit: ' Samsung X ',
        source: 'product',
      })
    ).toEqual({ verticalId: 'tv', productName: 'Samsung X', source: 'product' })
  })

  it('falls back to the hub on unknown input', () => {
    expect(
      resolveQuestionPrefill({ source: 'evil', vertical: ['a', 'b'] })
    ).toEqual({
      verticalId: 'a',
      productName: '',
      source: 'hub',
    })
  })
})
