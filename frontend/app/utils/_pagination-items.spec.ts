import { describe, expect, it } from 'vitest'
import { buildPaginationItems } from './_pagination-items'

const linkedPages = (length: number, current: number) =>
  buildPaginationItems(length, current).filter(item => item !== null)

/** Clicks needed to reach each page from the first one, following the pagination links only. */
const clicksFromFirstPage = (length: number) => {
  const clicks = new Map([[1, 0]])
  // A Map iterates over the entries added during the loop: this is a breadth-first walk.
  for (const [page, count] of clicks) {
    for (const linked of linkedPages(length, page)) {
      if (!clicks.has(linked)) {
        clicks.set(linked, count + 1)
      }
    }
  }
  return clicks
}

describe('buildPaginationItems', () => {
  it('returns nothing for a single page', () => {
    expect(buildPaginationItems(1, 1)).toEqual([])
  })

  it('lists every page once, without ellipsis, under 8 pages', () => {
    for (let length = 2; length < 8; length += 1) {
      const all = Array.from({ length }, (_, index) => index + 1)
      for (const current of all) {
        expect(buildPaginationItems(length, current)).toEqual(all)
      }
    }
  })

  it('adds the multiples of 50 and the near multiples of 5', () => {
    expect(buildPaginationItems(210, 103)).toEqual(
      // prettier-ignore
      [
        1, null, 50, null, 90, null, 95, null, 100, 101, 102, 103, 104, 105, null, 110, null, 115,
        null, 150, null, 200, null, 210,
      ]
    )
  })

  it('fills a single-page gap instead of an ellipsis', () => {
    expect(buildPaginationItems(12, 3)).toEqual([
      1,
      2,
      3,
      4,
      5,
      null,
      10,
      11,
      12,
    ])
  })

  it('reaches every page within 4 clicks of the first one, up to 300 pages', () => {
    for (let length = 1; length <= 300; length += 1) {
      const clicks = clicksFromFirstPage(length)
      expect(clicks.size, `pages reached out of ${length}`).toBe(length)
      expect(
        Math.max(...clicks.values()),
        `clicks for ${length} pages`
      ).toBeLessThanOrEqual(4)
    }
  })

  it('stays sorted, without duplicate, and under 20 numbers', () => {
    for (let length = 2; length <= 300; length += 1) {
      for (let current = 1; current <= length; current += 1) {
        const pages = linkedPages(length, current)
        const isSorted = pages.every(
          (page, index) => index === 0 || page > pages[index - 1]!
        )
        if (!isSorted || pages.length >= 20 || !pages.includes(current)) {
          expect.fail(`page ${current} of ${length}: ${pages.join(', ')}`)
        }
      }
    }
  })
})
