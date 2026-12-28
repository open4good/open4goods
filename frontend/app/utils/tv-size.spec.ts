import { globSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'
import {
  clampDistance,
  computeTvSize,
  TV_SIZE_SUBCATEGORY,
  TV_STANDARD_SIZES,
} from './tv-size'

describe('computeTvSize', () => {
  it.each([
    // distance, resolution, minCm, maxCm, minIn, maxIn, recommended
    [1, '4k', 66.7, 83.3, 26, 33, 32],
    [2, '4k', 133.3, 166.7, 52, 66, 55],
    [3, '4k', 200, 250, 79, 98, 85],
    [4, '4k', 266.7, 333.3, 105, 131, 85],
    [6, '4k', 400, 500, 157, 197, 85],
    [1, 'full-hd', 50, 62.5, 20, 25, 32],
    [2, 'full-hd', 100, 125, 39, 49, 43],
    [3, 'full-hd', 150, 187.5, 59, 74, 65],
    [4, 'full-hd', 200, 250, 79, 98, 85],
    [6, 'full-hd', 300, 375, 118, 148, 85],
  ] as const)(
    '%s m %s → %s–%s cm, %s–%s", recommended %s"',
    (d, res, minCm, maxCm, minIn, maxIn, rec) => {
      const r = computeTvSize(d, res)
      expect(r.minCm).toBe(minCm)
      expect(r.maxCm).toBe(maxCm)
      expect(r.minInches).toBe(minIn)
      expect(r.maxInches).toBe(maxIn)
      expect(r.recommendedInches).toBe(rec)
    }
  )

  // GOU-4617: the 4K rule is the article's one, viewing distance = diagonal × 1.2 to 1.5
  // (the "recul" table of quelle-taille-de-tv-choisir-pour-son-salon).
  it.each([
    // distance (m), minIn, maxIn, recommended
    [1.7, 45, 56, 50],
    [2.1, 55, 69, 65],
  ] as const)(
    'follows the article rule in 4K at %s m → %s–%s", recommended %s"',
    (d, minIn, maxIn, rec) => {
      const r = computeTvSize(d, '4k')
      expect(r.minInches).toBe(minIn)
      expect(r.maxInches).toBe(maxIn)
      expect(r.recommendedInches).toBe(rec)
    }
  )

  it('always recommends a standard size', () => {
    for (let d = 1; d <= 6; d += 0.1) {
      expect(TV_STANDARD_SIZES).toContain(
        computeTvSize(d, '4k').recommendedInches
      )
    }
  })

  it('computes the 16:9 width and height of the recommended size', () => {
    const r = computeTvSize(2, '4k') // 55"
    expect(r.widthCm).toBe(121.8)
    expect(r.heightCm).toBe(68.5)
  })

  it('flags a range outside the standard sizes', () => {
    expect(computeTvSize(4, '4k').beyond).toBe('above')
    expect(computeTvSize(6, 'full-hd').beyond).toBe('above')
    expect(computeTvSize(3, '4k').beyond).toBeNull()
    expect(computeTvSize(2, '4k').beyond).toBeNull()
    expect(computeTvSize(1, 'full-hd').beyond).toBe('below')
    expect(computeTvSize(1, '4k').beyond).toBeNull()
  })

  it('clamps the distance to 1–6 m and falls back on NaN', () => {
    expect(clampDistance(0.2)).toBe(1)
    expect(clampDistance(12)).toBe(6)
    expect(clampDistance(Number.NaN)).toBe(3)
    expect(computeTvSize(12, '4k').distanceM).toBe(6)
  })

  // GOU-5413: the table kept ids that the category no longer had, so the link was missing.
  it('maps sizes to sub-categories that exist in the TV vertical', () => {
    const subCategories = resolve(
      __dirname,
      '../../../verticals/src/main/resources/categories/tv'
    )
    const ids = globSync(`${subCategories}/*.yml`).map(
      file => /^id: "?([\w-]+)"?$/m.exec(readFileSync(file, 'utf8'))?.[1]
    )
    for (const id of Object.values(TV_SIZE_SUBCATEGORY)) {
      expect(ids).toContain(id)
    }
  })
})
