import { describe, expect, it } from 'vitest'
import { GUIDE_TONES, layoutGuideWall } from './home-guide-wall'

type Width = 'span' | 'mediumSpan'

/** Rows of the grid, each block with its first and last column. */
const rowsOf = (counts: number[], width: Width) => {
  const rows: { tone: number; from: number; to: number }[][] = []
  let used = 12
  for (const block of layoutGuideWall(counts)) {
    if (used + block[width] > 12) {
      rows.push([])
      used = 0
    }
    rows
      .at(-1)!
      .push({ tone: block.tone, from: used + 1, to: used + block[width] })
    used += block[width]
  }
  return rows
}

describe('layoutGuideWall', () => {
  // The five categories of the mockup, with their number of guides.
  it('gives the widths of the mockup', () => {
    expect(layoutGuideWall([4, 2, 4, 2, 1]).map(({ span }) => span)).toEqual([
      7, 5, 5, 4, 3,
    ])
  })

  it('gives the widest block of a row to the category with the most guides', () => {
    expect(layoutGuideWall([1, 12]).map(({ span }) => span)).toEqual([5, 7])
    expect(layoutGuideWall([1, 2, 12]).map(({ span }) => span)).toEqual([
      3, 4, 5,
    ])
  })

  it('keeps a category alone at the width of a large block', () => {
    expect(layoutGuideWall([1])).toEqual([{ span: 7, mediumSpan: 7, tone: 0 }])
    expect(layoutGuideWall([])).toEqual([])
  })

  for (const width of ['span', 'mediumSpan'] as const) {
    it(`fills every row and never repeats the fill of a neighbour (${width})`, () => {
      for (let total = 2; total <= 15; total += 1) {
        for (const counts of [
          Array.from({ length: total }, () => 1),
          Array.from({ length: total }, (_, index) => index),
          Array.from({ length: total }, (_, index) => total - index),
          Array.from({ length: total }, (_, index) => (index * 7) % 5),
        ]) {
          const rows = rowsOf(counts, width)
          expect(rows.flat()).toHaveLength(total)
          for (const row of rows) {
            expect(row.length).toBeGreaterThan(1)
            expect(row.at(-1)!.to).toBe(12)
          }
          // In one column, a block touches the one before it.
          const tones = rows.flat().map(({ tone }) => tone)
          tones.forEach((tone, index) => {
            expect(tone).toBeLessThan(GUIDE_TONES)
            expect(tone).not.toBe(tones[index - 1])
          })
          rows.slice(1).forEach((row, index) => {
            for (const block of row) {
              for (const above of rows[index]!) {
                if (above.from <= block.to && block.from <= above.to) {
                  expect(block.tone).not.toBe(above.tone)
                }
              }
            }
          })
        }
      }
    })
  }
})
