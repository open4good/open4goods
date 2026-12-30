import type {
  ProductAttributeDto,
  ProductAttributesDto,
  ProductDto,
  ProductReferenceDto,
  ProductScoreDto,
  ProductScoresDto,
} from '~~/shared/api-client'

/**
 * Projection of the product of `/api/products/{gtin}` to what the product
 * page reads (GOU-5635). The route's JSON is serialised into the page's
 * `__NUXT_DATA__`: the full reference products and `allAttributes` weighed
 * 85 KB of a 566 KB page. The front-api contract does not change.
 *
 * Kept:
 * - reference products (`lowestScore`, `highestScore` of each score): name,
 *   brand, model, link, and the values of their scores (radar of
 *   `ProductPage.vue`, read through `absolute.value` and
 *   `resolveScoreNumericValue`);
 * - ranking references (`globalBest`, `globalBetter`): name, brand, model,
 *   link, no scores (no reader);
 * - `allAttributes`: the `MIN_*` entries (`ProductVigilanceSection.vue`) and the
 *   entries whose sources disagree (`_product-conflicts.ts`). The audit table
 *   of signed-in visitors loads the full map from
 *   `/api/products/{gtin}/attributes`.
 *
 * `scores.ecoscore` stays, although it repeats `scores.scores.ECOSCORE`:
 * `ProductAlternatives.vue` and the compare page read it.
 */

type Defined<T> = { [K in keyof T]: Exclude<T[K], undefined> }

const pickDefined = <T extends object, K extends keyof T>(
  source: T,
  keys: readonly K[]
): Partial<Defined<Pick<T, K>>> => {
  const picked: Partial<Defined<Pick<T, K>>> = {}
  for (const key of keys) {
    const value = source[key]
    if (value !== undefined) {
      picked[key] = value as Defined<Pick<T, K>>[K]
    }
  }
  return picked
}

const REFERENCE_IDENTITY_KEYS = [
  'id',
  'fullSlug',
  'bestName',
  'brand',
  'model',
] as const satisfies readonly (keyof ProductReferenceDto)[]

const REFERENCE_SCORE_KEYS = [
  'id',
  'value',
  'percent',
  'on20',
] as const satisfies readonly (keyof ProductScoreDto)[]

const projectReferenceScore = (score: ProductScoreDto): ProductScoreDto => {
  const projected: ProductScoreDto = pickDefined(score, REFERENCE_SCORE_KEYS)
  if (score.absolute?.value !== undefined) {
    projected.absolute = { value: score.absolute.value }
  }
  if (score.relativ?.value !== undefined) {
    projected.relativ = { value: score.relativ.value }
  }
  return projected
}

const projectReference = (
  reference: ProductReferenceDto | undefined,
  withScores: boolean
): ProductReferenceDto | undefined => {
  if (!reference) {
    return reference
  }

  const projected: ProductReferenceDto = pickDefined(
    reference,
    REFERENCE_IDENTITY_KEYS
  )
  const scores = reference.scores?.scores
  if (withScores && scores) {
    projected.scores = {
      scores: Object.fromEntries(
        Object.entries(scores).map(([id, score]) => [
          id,
          projectReferenceScore(score),
        ])
      ),
    }
  }
  return projected
}

const projectScore = (score: ProductScoreDto): ProductScoreDto => {
  const { lowestScore, highestScore, ...rest } = score
  const projected: ProductScoreDto = rest
  if (lowestScore) {
    projected.lowestScore = projectReference(lowestScore, true)
  }
  if (highestScore) {
    projected.highestScore = projectReference(highestScore, true)
  }
  return projected
}

const projectScores = (scores: ProductScoresDto): ProductScoresDto => {
  const projected: ProductScoresDto = { ...scores }
  if (scores.scores) {
    projected.scores = Object.fromEntries(
      Object.entries(scores.scores).map(([id, score]) => [
        id,
        projectScore(score),
      ])
    )
  }
  if (scores.ecoscore) {
    projected.ecoscore = projectScore(scores.ecoscore)
  }
  if (scores.ranking) {
    const { globalBest, globalBetter, ...ranking } = scores.ranking
    projected.ranking = ranking
    if (globalBest) {
      projected.ranking.globalBest = projectReference(globalBest, false)
    }
    if (globalBetter) {
      projected.ranking.globalBetter = projectReference(globalBetter, false)
    }
  }
  return projected
}

/**
 * Whether the product page reads this entry of `allAttributes`: a `MIN_*`
 * attribute (vigilance) or an attribute whose sources disagree (conflicts).
 */
export const isPageReadRawAttribute = (
  key: string,
  attribute: ProductAttributeDto | null | undefined
): boolean =>
  key.toUpperCase().startsWith('MIN_') ||
  attribute?.sourcing?.conflicts === true

const projectAttributes = (
  attributes: ProductAttributesDto
): ProductAttributesDto => {
  if (!attributes.allAttributes) {
    return attributes
  }

  return {
    ...attributes,
    allAttributes: Object.fromEntries(
      Object.entries(attributes.allAttributes).filter(([key, attribute]) =>
        isPageReadRawAttribute(key, attribute)
      )
    ),
  }
}

/**
 * Returns a copy of the product with only the reference and raw attribute
 * fields that the product page reads. The input is not modified.
 */
export const projectProductForPage = (product: ProductDto): ProductDto => {
  const projected: ProductDto = { ...product }
  if (product.scores) {
    projected.scores = projectScores(product.scores)
  }
  if (product.attributes) {
    projected.attributes = projectAttributes(product.attributes)
  }
  return projected
}
