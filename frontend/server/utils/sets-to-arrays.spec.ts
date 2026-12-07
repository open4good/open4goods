import { describe, expect, it } from 'vitest'

import { ProductDtoFromJSON } from '~~/shared/api-client'
import { setsToArrays } from './sets-to-arrays'

describe('setsToArrays', () => {
  it('writes the Sets decoded by the generated client as arrays', () => {
    const product = ProductDtoFromJSON({
      gtin: 8718863041000,
      base: {
        externalIds: { mpn: ['55OLED806/12'], sku: ['SKU-1'] },
        excludedCauses: ['MISSING_BRAND'],
      },
      resources: {
        images: [{ url: 'a.jpg', tags: ['front'], hardTags: [] }],
      },
    })
    expect(product.base?.externalIds?.mpn).toBeInstanceOf(Set)

    const json = JSON.parse(JSON.stringify(setsToArrays(product)))

    expect(json.base.externalIds).toEqual({
      mpn: ['55OLED806/12'],
      sku: ['SKU-1'],
    })
    expect(json.base.excludedCauses).toEqual(['MISSING_BRAND'])
    expect(json.resources.images[0].tags).toEqual(['front'])
    expect(json.resources.images[0].hardTags).toEqual([])
  })

  it('converts Sets nested in Sets, arrays and records', () => {
    const body = {
      list: [{ tags: new Set(['a']) }],
      record: { tv: new Set(['b', 'c']) },
      nested: new Set([{ inner: new Set([1, 2]) }]),
    }

    expect(setsToArrays(body)).toEqual({
      list: [{ tags: ['a'] }],
      record: { tv: ['b', 'c'] },
      nested: [{ inner: [1, 2] }],
    })
  })

  it('leaves the input untouched and keeps branches without a Set', () => {
    const untouched = { name: 'TV', updatedAt: new Date(0) }
    const body = { untouched, tags: new Set(['a']) }

    const result = setsToArrays(body)

    expect(body.tags).toBeInstanceOf(Set)
    expect(result).not.toBe(body)
    expect(result.untouched).toBe(untouched)
    expect(result.untouched.updatedAt).toBeInstanceOf(Date)
  })

  it('returns a body without any Set as is', () => {
    const body = { products: [{ gtin: 1, names: ['a'] }], total: 1 }

    expect(setsToArrays(body)).toBe(body)
    expect(setsToArrays('<html></html>')).toBe('<html></html>')
    expect(setsToArrays(null)).toBeNull()
    expect(setsToArrays(undefined)).toBeUndefined()
  })
})
