/** Absorbs the float noise and the 7-digit rounding of the matrices when two remainders are compared. */
const REMAINDER_PRECISION = 1e5

/**
 * Integer percentages of a weight matrix, by the largest-remainder method: the displayed weights always add up to
 * the rounded total of the matrix, 100 for a complete one. Rounding each weight alone gives 98 to 101.
 *
 * On equal remainders the larger weight is served first, then the order of the matrix: a heavier criterion never
 * shows less than a lighter one. Display only, the score is computed by the backend.
 */
export const roundImpactWeights = (
  weights: Record<string, number | null | undefined>
): Record<string, number> => {
  const entries = Object.entries(weights).map(([key, weight], index) => {
    const exact = Number.isFinite(weight)
      ? Math.max(0, Number(weight)) * 100
      : 0
    const scaled = Math.round(exact * REMAINDER_PRECISION)
    const percent = Math.floor(scaled / REMAINDER_PRECISION)
    return {
      key,
      index,
      exact,
      percent,
      remainder: scaled - percent * REMAINDER_PRECISION,
    }
  })

  const total = Math.round(entries.reduce((sum, { exact }) => sum + exact, 0))
  const missing = total - entries.reduce((sum, { percent }) => sum + percent, 0)

  const served = new Set(
    [...entries]
      .sort(
        (a, b) =>
          b.remainder - a.remainder || b.exact - a.exact || a.index - b.index
      )
      .slice(0, Math.max(0, missing))
      .map(({ key }) => key)
  )

  return Object.fromEntries(
    entries.map(({ key, percent }) => [
      key,
      percent + (served.has(key) ? 1 : 0),
    ])
  )
}
