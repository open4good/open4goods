import type { ProductCardDto } from '~~/shared/api-client'

type ModelProduct = Pick<ProductCardDto, 'gtin' | 'identity'>

const MARKS = /\p{M}+/gu
const NOT_ALPHANUMERIC = /[^\p{L}\p{N}]+/gu

/**
 * Brand or model in upper case, without accents, spaces or punctuation, so
 * that `CORE-X5` and `core x5 ` match; `null` when nothing is left.
 * Same rule as `ModelVariants.normalized` (mcp-server, GOU-3005): keep both aligned.
 */
export const normalizeModelPart = (
  value: string | null | undefined
): string | null => {
  if (value == null) {
    return null
  }
  const key = value
    .normalize('NFD')
    .replace(MARKS, '')
    .replace(NOT_ALPHANUMERIC, '')
    .toUpperCase()
  return key || null
}

/**
 * Key of the model of a product: its normalized brand and model. A product
 * without brand or model is never grouped, so its key is its GTIN (or the
 * product itself when it has none).
 */
const modelKey = (product: ModelProduct): unknown => {
  const brand = normalizeModelPart(product.identity?.brand)
  const model = normalizeModelPart(product.identity?.model)
  if (brand && model) {
    return `${brand}|${model}`
  }
  return product.gtin != null ? `gtin:${product.gtin}` : product
}

/**
 * One product per model, in the order of the list (GOU-4605): the first
 * product of a model stands for it, whatever the colour or storage of the
 * others. Unlike the MCP, the capacity does not split a model.
 *
 * @param limit number of models to keep, all when omitted
 */
export const distinctModels = <T extends ModelProduct>(
  products: readonly T[],
  limit = Number.POSITIVE_INFINITY
): T[] => {
  const seen = new Set<unknown>()
  const distinct: T[] = []
  for (const product of products) {
    if (distinct.length >= limit) {
      break
    }
    const key = modelKey(product)
    if (!seen.has(key)) {
      seen.add(key)
      distinct.push(product)
    }
  }
  return distinct
}
