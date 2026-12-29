/** Up to this length, every page is listed. */
const FULL_LIST_LENGTH = 7
const FAR_STEP = 50
const NEAR_STEP = 5

/**
 * Page numbers to render (1-based); `null` stands for an ellipsis.
 * Keeps the first and last pages, a window around the current one, the multiples of 50 and a few multiples of 5
 * around the current page: a crawler reaches any of 300 pages within 4 links of the first one (GOU-5588).
 */
export const buildPaginationItems = (
  length: number,
  current: number,
  siblings = 2
): Array<number | null> => {
  if (length <= 1) {
    return []
  }
  if (length <= FULL_LIST_LENGTH) {
    return Array.from({ length }, (_, index) => index + 1)
  }

  const pages = new Set<number>([1, length])
  const addPage = (page: number) => {
    if (page >= 1 && page <= length) {
      pages.add(page)
    }
  }
  for (let page = current - siblings; page <= current + siblings; page += 1) {
    addPage(page)
  }
  for (let page = FAR_STEP; page < length; page += FAR_STEP) {
    addPage(page)
  }
  const nearBase = Math.floor(current / NEAR_STEP) * NEAR_STEP
  for (let step = -2; step <= 3; step += 1) {
    addPage(nearBase + step * NEAR_STEP)
  }

  const sorted = [...pages].sort((a, b) => a - b)
  const items: Array<number | null> = []
  sorted.forEach((page, index) => {
    const previous = sorted[index - 1]
    if (previous !== undefined && page - previous > 1) {
      items.push(page - previous === 2 ? page - 1 : null)
    }
    items.push(page)
  })
  return items
}
