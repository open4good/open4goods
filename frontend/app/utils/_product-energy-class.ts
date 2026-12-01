import type { ProductDto } from '~~/shared/api-client'
import { resolveAttributeRawValueByKey } from '~/utils/_product-attributes'

/** Letter of the EU energy scale, used to pick the arrow colour token. */
export type EnergyClassTone = 'a' | 'b' | 'c' | 'd' | 'e' | 'f' | 'g'

const ENERGY_CLASS_PATTERN = /^([A-G])(\+{0,3})$/

/**
 * Normalises an energy class value ("e", " A++ ") to its label ("E", "A++").
 *
 * @param value raw attribute or EPREL value
 * @returns the label, or null when the value is not an EU energy class
 */
export const normalizeEnergyClass = (value: unknown): string | null => {
  if (typeof value !== 'string') {
    return null
  }
  const label = value.trim().toUpperCase()
  return ENERGY_CLASS_PATTERN.test(label) ? label : null
}

/**
 * Energy class shown in the product hero: the aggregated `CLASSE_ENERGY`
 * attribute, else the EPREL record.
 *
 * @param product product of the page
 * @returns the class label ("E", "A+++"), or null when unknown
 */
export const resolveEnergyClass = (
  product: ProductDto | null | undefined
): string | null => {
  if (!product) {
    return null
  }
  return (
    normalizeEnergyClass(
      resolveAttributeRawValueByKey(product, 'CLASSE_ENERGY')
    ) ?? normalizeEnergyClass(product.eprel?.energyClass)
  )
}

/**
 * Colour tone of an energy class arrow. The pre-2021 "A+" classes share the
 * colour of their letter.
 *
 * @param label energy class label
 * @returns the tone, or null when the label is not an energy class
 */
export const resolveEnergyClassTone = (
  label: string | null | undefined
): EnergyClassTone | null => {
  const match = normalizeEnergyClass(label)?.match(ENERGY_CLASS_PATTERN)
  return match ? (match[1]!.toLowerCase() as EnergyClassTone) : null
}
