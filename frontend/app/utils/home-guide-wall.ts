/** Place of one block of the wall of guides, from 960 px on: out of 12 columns. */
export interface GuideBlockLayout {
  /** From 1 240 px. */
  span: number
  /** From 960 to 1 239 px, where the narrowest block would cut a category name. */
  mediumSpan: number
  tone: number
}

/** Number of fills of `HomeVitrineGuides.vue`. Under 5, two blocks that touch could share theirs. */
export const GUIDE_TONES = 5

// One block alone keeps the width of a large one instead of filling the row.
const SPANS: Record<number, readonly number[]> = {
  1: [7],
  2: [7, 5],
  3: [5, 4, 3],
}

/**
 * Wall of guides of the "Vitrine" home page (GOU-5947): full rows of two or three blocks for any number of categories,
 * the rows of two first. In a row, the category with the most guides takes the widest block; equal ones take their
 * width from the left, then from the right on the next row.
 */
export const layoutGuideWall = (
  guideCounts: readonly number[]
): GuideBlockLayout[] => {
  const total = guideCounts.length
  const pairs = total === 1 ? 0 : (3 - (total % 3)) % 3
  const layout: GuideBlockLayout[] = []
  for (let row = 0; layout.length < total; row += 1) {
    const start = layout.length
    const size = Math.min(row < pairs ? 2 : 3, total - start)
    const spans = SPANS[size]!
    const ranked = guideCounts
      .slice(start, start + size)
      .map((count, column) => ({ count, column }))
      .sort(
        (a, b) =>
          b.count - a.count || (a.column - b.column) * (row % 2 ? -1 : 1)
      )
    for (let column = 0; column < size; column += 1) {
      const span = spans[ranked.findIndex(entry => entry.column === column)]!
      layout.push({
        span,
        mediumSpan: size === 3 ? 4 : span,
        tone: (start + column) % GUIDE_TONES,
      })
    }
  }
  return layout
}
