import { CATEGORY_SLUG_PATTERN } from './slug-patterns'

export interface ProductRouteMatch {
  categorySlug: string | null
  gtin: string
  slug: string
}

const PRODUCT_SEGMENT_PATTERN = /^(?<gtin>\d{6,})-(?<slug>.+)$/u
const GTIN_ONLY_PATTERN = /^\d{6,}$/
const SLUG_ONLY_PATTERN = /^[\p{L}0-9]+(?:-[\p{L}0-9]+)*$/u

const normaliseCategorySlug = (value: string | undefined): string | null => {
  if (value == null) {
    return null
  }

  const slug = value.trim().toLowerCase()

  if (!slug || !CATEGORY_SLUG_PATTERN.test(slug)) {
    return null
  }

  return slug
}

const matchProductSegment = (
  productSegment: string | undefined
): { gtin: string; slug: string } | null => {
  const match = productSegment?.trim().match(PRODUCT_SEGMENT_PATTERN)

  if (!match?.groups) {
    return null
  }

  const { gtin, slug } = match.groups as { gtin: string; slug: string }

  if (!gtin || gtin.length < 6 || !slug) {
    return null
  }

  return { gtin, slug: slug.toLowerCase() }
}

const matchSplitProductSegments = (
  gtinSegment: string | undefined,
  slugSegment: string | undefined
): { gtin: string; slug: string } | null => {
  const gtin = gtinSegment?.trim() ?? ''
  const slug = slugSegment?.trim() ?? ''

  if (!GTIN_ONLY_PATTERN.test(gtin) || !SLUG_ONLY_PATTERN.test(slug)) {
    return null
  }

  return {
    gtin,
    slug: slug.toLowerCase(),
  }
}

export const matchProductRouteFromSegments = (
  segments: readonly string[]
): ProductRouteMatch | null => {
  if (segments.length === 0 || segments.length > 3) {
    return null
  }

  if (segments.length === 1) {
    const [segment = ''] = segments
    const product = matchProductSegment(segment)

    if (product) {
      return { categorySlug: null, ...product }
    }

    // Check for pure GTIN (redirect scenario)
    if (GTIN_ONLY_PATTERN.test(segment)) {
      return { categorySlug: null, gtin: segment, slug: '' }
    }

    return null
  }

  if (segments.length === 2) {
    const [first, second] = segments

    const categorySlug = normaliseCategorySlug(first)

    if (categorySlug) {
      const product = matchProductSegment(second)

      return product ? { categorySlug, ...product } : null
    }

    const product = matchSplitProductSegments(first, second)

    return product ? { categorySlug: null, ...product } : null
  }

  const [maybeCategory, maybeGtin, maybeSlug] = segments
  const categorySlug = normaliseCategorySlug(maybeCategory)

  if (!categorySlug) {
    return null
  }

  const product = matchSplitProductSegments(maybeGtin, maybeSlug)

  return product ? { categorySlug, ...product } : null
}

export const isBackendNotFoundError = (error: unknown): boolean => {
  if (!error || typeof error !== 'object') {
    return false
  }

  const maybeError = error as {
    statusCode?: number
    response?: { status?: number }
  }

  const status = maybeError.statusCode ?? maybeError.response?.status

  return status === 404
}

/**
 * True when the digits form a plausible GTIN: not all zeros and, for the
 * GTIN-8/12/13/14 lengths, a valid GS1 check digit. Other lengths are not
 * checkable and are left to the backend.
 */
export const isValidGtin = (gtin: string): boolean => {
  if (!/^\d+$/.test(gtin) || /^0+$/.test(gtin)) {
    return false
  }

  if (![8, 12, 13, 14].includes(gtin.length)) {
    return true
  }

  const digits = gtin.split('').map(Number)
  const checkDigit = digits.pop() as number
  const sum = digits
    .reverse()
    .reduce((acc, digit, index) => acc + digit * (index % 2 === 0 ? 3 : 1), 0)

  return (10 - (sum % 10)) % 10 === checkDigit
}
