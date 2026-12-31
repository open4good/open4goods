import type {
  Filter,
  ProductCardDto,
  ProductCardScoresDto,
  ProductDto,
  ProductImpactScoreStatusDto,
  ProductScoresDto,
} from '~~/shared/api-client'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import { resolveAttributeRawValueByKey } from '~/utils/_product-attributes'
import { isInListedLine, lineGtins } from '~/utils/_product-line'

/**
 * Rule of the "better rated, cheaper, same use" card of the product hero.
 *
 * A candidate is shown only when, against the product of the page:
 * - its ImpactScore is strictly higher, as displayed (one decimal);
 * - its best new offer costs strictly less than the product's best new offer,
 *   so the card always has a saving to show under its "cheaper" title;
 * - its size is in the comparison band of the category (same bands as the
 *   MCP `find_better_alternatives` tool, `ProductViewMapper.CAPACITIES` in
 *   mcp-server: the site and the agent give the same answer);
 * - its blocking attributes (installation type...) are equal, and known on
 *   both products: a built-in fridge is never compared with a free-standing
 *   one;
 * - its ImpactScore rests on at least as complete criteria;
 * - it is not another variant of the same model.
 *
 * Without a score, a new price, a size or a blocking attribute on the product
 * of the page, there is no card: an unverifiable claim is never shown.
 *
 * Price reference (GOU-3462): the saving is computed in one state only, new
 * against new (and used against used, should the card ever compare used
 * offers). The hero may open on the best used offer, which can be lower than
 * both new prices: the label names its reference ("... de moins que le
 * neuf") so the visitor never reads it against the used price shown above.
 */

/** Size attribute of a category and the half-width of its comparison band. */
export interface CapacityBand {
  key: string
  tolerance: number
  relative: boolean
}

/** Mirrors `ProductViewMapper.CAPACITIES` (mcp-server). */
export const HERO_ALTERNATIVE_CAPACITIES: Readonly<
  Record<string, CapacityBand>
> = {
  dishwasher: { key: 'PLACE_SETTINGS', tolerance: 1, relative: false },
  'washing-machine': {
    key: 'WASHING_CAPACITY',
    tolerance: 1,
    relative: false,
  },
  refrigerator: { key: 'TOTAL_VOLUME', tolerance: 0.15, relative: true },
  oven: { key: 'OVEN_CAPACITY', tolerance: 0.15, relative: true },
  tv: { key: 'DIAGONALE_POUCES', tolerance: 0.1, relative: true },
  smartphones: { key: 'STORAGE_CAPACITY', tolerance: 0, relative: false },
}

/** Keyword attributes that must match exactly: they decide where the product fits. */
export const HERO_ALTERNATIVE_BLOCKING_KEYS: Readonly<
  Record<string, readonly string[]>
> = {
  refrigerator: ['INSTALLATION_TYPE'],
  freezer: ['INSTALLATION_TYPE'],
  'wine-cooler': ['INSTALLATION_TYPE'],
  dishwasher: ['INSTALLATION_TYPE'],
  'washing-machine': ['INSTALLATION_TYPE'],
  oven: ['OVEN_INSTALLATION_TYPE'],
}

/** Number of candidates read: the post-filters below drop some of them. */
export const HERO_ALTERNATIVE_PAGE_SIZE = 12

const indexedField = (key: string, leaf: 'numericValue' | 'value') =>
  `attributes.indexed.${key}.${leaf}`

const toNumber = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value
  }
  if (typeof value === 'string') {
    const parsed = Number.parseFloat(value.replace(',', '.'))
    return Number.isFinite(parsed) ? parsed : null
  }
  return null
}

const toTerm = (value: unknown): string | null => {
  if (Array.isArray(value)) {
    return toTerm(value.find(entry => entry != null))
  }
  if (typeof value === 'string' && value.trim()) {
    return value.trim()
  }
  return null
}

const roundOneDecimal = (value: number) => Math.round(value * 10) / 10

const roundBand = (value: number) => Math.round(value * 10) / 10

/** Score on 20 of a product or card, as displayed on the site. */
export const resolveScoreOn20 = (
  scores: ProductScoresDto | ProductCardScoresDto | null | undefined
): number | null => {
  const value = scores?.scores?.ECOSCORE?.value
  return typeof value === 'number' && Number.isFinite(value)
    ? Math.max(0, Math.min(value, 20))
    : null
}

const criteriaRatio = (
  status: ProductImpactScoreStatusDto | null | undefined
): number | null => {
  const real = status?.realCriteriaCount
  const total = status?.totalCriteriaCount
  if (typeof real !== 'number' || typeof total !== 'number' || total <= 0) {
    return null
  }
  return real / total
}

const modelKey = (
  brand: string | null | undefined,
  model: string | null | undefined
): string | null => {
  const normalized = `${brand ?? ''} ${model ?? ''}`
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, '')
  return normalized.length ? normalized : null
}

/**
 * Lowest new price of a candidate and the page that has it: those of its line when it stands for one (GOU-5763),
 * otherwise its own best new offer.
 */
export const resolveCandidateNewPrice = (
  candidate: ProductCardDto
): { price?: number | null; fullSlug?: string | null } | null | undefined =>
  candidate.offers?.line
    ? candidate.offers.line.newPrice
    : candidate.offers?.bestNewOffer && {
        price: candidate.offers.bestNewOffer.price,
        fullSlug: candidate.fullSlug,
      }

/** The reference values of the product of the page, read once. */
export interface HeroAlternativeReference {
  gtin: string
  /** Barcodes of the pages of its line: another colour of it is no alternative. */
  lineGtins: number[]
  verticalId: string
  score: number
  newPrice: number
  criteriaRatio: number | null
  modelKey: string | null
  filters: Filter[]
}

/**
 * Builds the comparison of the product of the page.
 *
 * @param product product of the page
 * @param verticalId its category
 * @returns the reference and its search filters, or null when one of the
 *   facts the rule needs is missing
 */
export const buildHeroAlternativeReference = (
  product: ProductDto | null | undefined,
  verticalId: string | null | undefined
): HeroAlternativeReference | null => {
  const vertical = verticalId?.trim()
  if (!product?.gtin || !vertical) {
    return null
  }

  const score = resolveScoreOn20(product.scores)
  const newPrice = product.offers?.bestNewOffer?.price
  if (score == null || typeof newPrice !== 'number' || newPrice <= 0) {
    return null
  }

  const filters: Filter[] = [
    { field: ECOSCORE_RELATIVE_FIELD, operator: 'range', min: score },
    { field: 'price.minPrice.price', operator: 'range', max: newPrice },
  ]

  const capacity = HERO_ALTERNATIVE_CAPACITIES[vertical]
  if (capacity) {
    const size = toNumber(resolveAttributeRawValueByKey(product, capacity.key))
    if (size == null) {
      return null
    }
    const halfWidth = capacity.relative
      ? Math.abs(size) * capacity.tolerance
      : capacity.tolerance
    filters.push({
      field: indexedField(capacity.key, 'numericValue'),
      operator: 'range',
      min: roundBand(size - halfWidth),
      max: roundBand(size + halfWidth),
    })
  }

  for (const key of HERO_ALTERNATIVE_BLOCKING_KEYS[vertical] ?? []) {
    const term = toTerm(resolveAttributeRawValueByKey(product, key))
    if (!term) {
      return null
    }
    filters.push({
      field: indexedField(key, 'value'),
      operator: 'term',
      terms: [term],
    })
  }

  return {
    gtin: String(product.gtin),
    lineGtins: lineGtins(product),
    verticalId: vertical,
    score,
    newPrice,
    criteriaRatio: criteriaRatio(product.scores?.impactScore),
    modelKey: modelKey(product.identity?.brand, product.identity?.model),
    filters,
  }
}

/**
 * Picks the card to show among candidates already sorted by ImpactScore.
 *
 * @param candidates search results, best ImpactScore first
 * @param reference comparison of the product of the page
 * @returns the first candidate that passes every check, else null
 */
export const pickHeroAlternative = (
  candidates: readonly ProductCardDto[],
  reference: HeroAlternativeReference
): ProductCardDto | null => {
  const referenceScore = roundOneDecimal(reference.score)
  return (
    candidates.find(candidate => {
      if (!candidate.gtin || String(candidate.gtin) === reference.gtin) {
        return false
      }
      // Another colour of the product of the page.
      if (isInListedLine(candidate, reference.lineGtins)) {
        return false
      }
      if (!candidate.fullSlug?.trim()) {
        return false
      }
      const key = modelKey(candidate.identity?.brand, candidate.identity?.model)
      if (key && key === reference.modelKey) {
        return false
      }
      const score = resolveScoreOn20(candidate.scores)
      if (score == null || roundOneDecimal(score) <= referenceScore) {
        return false
      }
      const price = resolveCandidateNewPrice(candidate)?.price
      if (typeof price !== 'number' || price >= reference.newPrice) {
        return false
      }
      if (reference.criteriaRatio != null) {
        const ratio = criteriaRatio(candidate.scores?.impactScore)
        if (ratio == null || ratio < reference.criteriaRatio) {
          return false
        }
      }
      return true
    }) ?? null
  )
}
