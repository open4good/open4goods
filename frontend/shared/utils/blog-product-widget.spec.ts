import { describe, expect, it } from 'vitest'

import {
  toBlogProductWidget,
  toBlogTvSizeCalculator,
} from './blog-product-widget'

describe('blog-product-widget', () => {
  describe('toBlogProductWidget', () => {
    it('reads vertical, subcategory and top', () => {
      expect(
        toBlogProductWidget({
          vertical: 'tv',
          subcategory: 'tv_55_inches',
          top: '4',
        })
      ).toEqual({ vertical: 'tv', subcategory: 'tv_55_inches', top: 4 })
    })

    it('defaults top to 3 and omits an empty subcategory', () => {
      expect(toBlogProductWidget({ vertical: 'oven' })).toEqual({
        vertical: 'oven',
        top: 3,
      })
    })

    it('falls back to 3 for an out-of-range or non-numeric top', () => {
      expect(toBlogProductWidget({ vertical: 'tv', top: '50' })?.top).toBe(3)
      expect(toBlogProductWidget({ vertical: 'tv', top: 'x' })?.top).toBe(3)
    })

    it('drops the widget without a valid vertical or with an invalid subcategory', () => {
      expect(toBlogProductWidget({ top: '3' })).toBeNull()
      expect(
        toBlogProductWidget({ vertical: '<script>alert(1)</script>' })
      ).toBeNull()
      expect(
        toBlogProductWidget({ vertical: 'tv', subcategory: 'a b' })
      ).toBeNull()
    })
  })

  describe('toBlogTvSizeCalculator', () => {
    it('reads the default distance, the resolution and the heading level', () => {
      expect(
        toBlogTvSizeCalculator({
          distance: '2,5',
          resolution: 'full-hd',
          headingLevel: '2',
        })
      ).toEqual({ distance: 2.5, resolution: 'full-hd', headingLevel: 2 })
    })

    it('falls back to 3 m / 4K / H3 on missing or invalid values', () => {
      const defaults = { distance: 3, resolution: '4k', headingLevel: 3 }
      expect(toBlogTvSizeCalculator({})).toEqual(defaults)
      expect(
        toBlogTvSizeCalculator({
          distance: '99',
          resolution: '<x>',
          headingLevel: '1',
        })
      ).toEqual(defaults)
    })
  })
})
