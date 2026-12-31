import type {
  AttributeConfigDto,
  ProductCardDto,
  ProductDto,
} from '~~/shared/api-client'
import { endsWithUnit, resolveOptionalPlural } from './_optional-plural-unit'

type TranslateFn = (key: string, params?: Record<string, unknown>) => string
type NumberFormatFn = (
  value: number,
  options?: Intl.NumberFormatOptions
) => string

export interface ResolvedProductAttribute {
  key: string
  label: string
  rawValue: unknown
  unit?: string | null
  icon?: string | null
  suffix?: string | null
  mappings?: Record<string, string> | null
  /** Label of the value code in the page language, from front-api (ADR 0025, section 10). */
  valueLabel?: string | null
}

const hasMeaningfulValue = (value: unknown): boolean => {
  if (value == null) {
    return false
  }

  if (Array.isArray(value)) {
    return value.some(entry => hasMeaningfulValue(entry))
  }

  if (typeof value === 'string') {
    return value.trim().length > 0
  }

  if (typeof value === 'number') {
    return Number.isFinite(value)
  }

  return true
}

const readValueFromIndexedAttribute = (attribute: unknown): unknown => {
  if (!attribute || typeof attribute !== 'object') {
    return null
  }

  const record = attribute as Record<string, unknown>

  if (hasMeaningfulValue(record.value)) {
    return record.value
  }

  if (hasMeaningfulValue(record.numericValue)) {
    return record.numericValue
  }

  if (record.booleanValue != null) {
    return record.booleanValue
  }

  return null
}

/**
 * Label front-api gives to the code of an indexed attribute, when the shown value is that code.
 */
const readLabelFromIndexedAttribute = (
  attribute: unknown,
  rawValue: unknown
): string | null => {
  if (!attribute || typeof attribute !== 'object') {
    return null
  }

  const record = attribute as Record<string, unknown>
  if (
    typeof record.label !== 'string' ||
    !record.label.trim().length ||
    record.value !== rawValue
  ) {
    return null
  }

  return record.label.trim()
}

const getValueByPath = (
  product: ProductDto | ProductCardDto,
  path: string | undefined
): unknown => {
  if (!path) {
    return undefined
  }

  return path.split('.').reduce<unknown>((accumulator, segment) => {
    if (
      accumulator == null ||
      typeof accumulator !== 'object' ||
      Array.isArray(accumulator)
    ) {
      return undefined
    }

    const record = accumulator as Record<string, unknown>

    if (!(segment in record)) {
      return undefined
    }

    return record[segment]
  }, product as unknown)
}

const resolveAttributeRawValue = (
  product: ProductDto | ProductCardDto,
  key: string
): unknown => {
  if (!key) {
    return null
  }

  const directValue = getValueByPath(product, key)
  if (hasMeaningfulValue(directValue)) {
    return directValue
  }

  const referential = product.attributes?.referentialAttributes?.[key]
  if (hasMeaningfulValue(referential)) {
    return referential
  }

  const indexed = product.attributes?.indexedAttributes?.[key]
  const indexedValue = readValueFromIndexedAttribute(indexed)
  if (hasMeaningfulValue(indexedValue)) {
    return indexedValue
  }

  const nestedIndexed = getValueByPath(
    product,
    `attributes.indexedAttributes.${key}`
  )
  const nestedValue = readValueFromIndexedAttribute(nestedIndexed)
  if (hasMeaningfulValue(nestedValue)) {
    return nestedValue
  }

  const nestedReferential = getValueByPath(
    product,
    `attributes.referentialAttributes.${key}`
  )
  if (hasMeaningfulValue(nestedReferential)) {
    return nestedReferential
  }

  return null
}

export const resolveAttributeRawValueByKey = (
  product: ProductDto | ProductCardDto,
  key: string
): unknown => {
  return resolveAttributeRawValue(product, key)
}

/**
 * Label of the value code of an indexed attribute in the page language (ADR 0025, section 10), or null when
 * front-api gives none: the value is then shown as before.
 *
 * @param product product holding the attribute
 * @param key attribute key
 * @param rawValue value shown, from {@link resolveAttributeRawValueByKey}
 */
export const resolveAttributeValueLabelByKey = (
  product: {
    attributes?: { indexedAttributes?: Record<string, unknown> | null } | null
  },
  key: string,
  rawValue: unknown
): string | null => {
  return readLabelFromIndexedAttribute(
    product.attributes?.indexedAttributes?.[key],
    rawValue
  )
}

export const resolvePopularAttributes = (
  product: ProductDto | ProductCardDto,
  configs: AttributeConfigDto[] | null | undefined
): ResolvedProductAttribute[] => {
  if (!configs?.length) {
    return []
  }

  return configs.reduce<ResolvedProductAttribute[]>((accumulator, config) => {
    const key = config.key ?? ''
    if (!key) {
      return accumulator
    }

    const rawValue = resolveAttributeRawValue(product, key)
    if (!hasMeaningfulValue(rawValue)) {
      return accumulator
    }

    accumulator.push({
      key,
      label: config.name ?? key,
      rawValue,
      unit: config.unit,
      icon: config.icon,
      suffix: config.suffix ?? null,
      mappings: config.mappings ?? null,
      valueLabel: resolveAttributeValueLabelByKey(product, key, rawValue),
    })

    return accumulator
  }, [])
}

export const resolveRemainingAttributes = (
  product: ProductDto | ProductCardDto,
  popularKeys: string[] = [],
  limit: number | null = 6
): ResolvedProductAttribute[] => {
  const usedKeys = new Set(popularKeys.filter(Boolean))
  const results: ResolvedProductAttribute[] = []

  const indexed = product.attributes?.indexedAttributes ?? {}
  Object.entries(indexed).forEach(([key, attribute]) => {
    if (usedKeys.has(key)) {
      return
    }

    const rawValue = readValueFromIndexedAttribute(attribute)
    if (!hasMeaningfulValue(rawValue)) {
      return
    }

    const label =
      typeof attribute === 'object' &&
      attribute &&
      'name' in attribute &&
      typeof attribute.name === 'string'
        ? attribute.name
        : key

    results.push({
      key,
      label,
      rawValue,
      valueLabel: readLabelFromIndexedAttribute(attribute, rawValue),
    })
  })

  const referential = product.attributes?.referentialAttributes ?? {}
  Object.entries(referential).forEach(([key, rawValue]) => {
    if (usedKeys.has(key)) {
      return
    }

    if (!hasMeaningfulValue(rawValue)) {
      return
    }

    results.push({ key, label: key, rawValue })
  })

  return limit != null ? results.slice(0, limit) : results
}

const normalizeMappings = (
  mappings?: Record<string, string> | null
): Map<string, string> => {
  const normalized = new Map<string, string>()

  if (!mappings) {
    return normalized
  }

  Object.entries(mappings).forEach(([key, value]) => {
    const normalizedKey = key.trim().toLocaleLowerCase()
    if (!normalizedKey.length) {
      return
    }

    normalized.set(normalizedKey, value)
  })

  return normalized
}

const resolveMappedValue = (
  value: string,
  mappings: Map<string, string>
): string => {
  if (!mappings.size) {
    return value
  }

  const normalized = value.trim().toLocaleLowerCase()
  if (!normalized.length) {
    return value
  }

  const mapped = mappings.get(normalized)
  if (typeof mapped === 'string' && mapped.trim().length) {
    return mapped
  }

  return value
}

const formatRawValue = (
  value: unknown,
  t: TranslateFn,
  n: NumberFormatFn,
  mappings: Map<string, string>
): string | null => {
  if (value == null) {
    return null
  }

  if (Array.isArray(value)) {
    const formatted = value
      .map(entry => formatRawValue(entry, t, n, mappings))
      .filter((entry): entry is string => Boolean(entry))
      .join(', ')

    return formatted || null
  }

  if (typeof value === 'number') {
    if (!Number.isFinite(value)) {
      return null
    }

    return n(value)
  }

  if (typeof value === 'boolean') {
    return t(`common.boolean.${value ? 'true' : 'false'}`)
  }

  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!trimmed.length) {
      return null
    }

    return resolveMappedValue(trimmed, mappings)
  }

  return String(value)
}

const PLAIN_NUMBER_PATTERN = /^-?\d+(?:[.,]\d+)?$/

/**
 * Appends the unit of an attribute to a formatted value, after a no-break space ("60\u00a0cm"). A number
 * written as plain text ("0.6", as indexed) is formatted with the locale ("0,6" in French). A value that
 * already ends with the unit, or an attribute without unit, is returned unchanged. An optional plural is
 * agreed with the number: "2 ans", not "2 an(s)".
 *
 * @param value formatted or raw value of the attribute; a number is formatted with the locale
 * @param unit unit or suffix configured for the attribute, if any
 * @param n locale number formatter
 * @param locale page locale, for the plural of the unit
 */
export const appendAttributeUnit = (
  value: string | number,
  unit: string | null | undefined,
  n: NumberFormatFn,
  locale: string
): string => {
  const trimmedUnit = unit?.trim()
  if (!trimmedUnit) {
    return typeof value === 'number' ? n(value) : value
  }

  const trimmedValue = String(value).trim()
  const text = PLAIN_NUMBER_PATTERN.test(trimmedValue)
    ? n(Number(trimmedValue.replace(',', '.')))
    : trimmedValue

  if (endsWithUnit(text, trimmedUnit)) {
    return text
  }

  return `${text}\u00a0${resolveOptionalPlural(trimmedUnit, trimmedValue, locale)}`
}

/**
 * Unit shown after the values of an attribute: its unit, else its suffix.
 *
 * @param config attribute configuration, if known
 */
export const resolveAttributeUnit = (
  config: { unit?: string | null; suffix?: string | null } | null | undefined
): string | null => {
  const unit = config?.unit?.trim() || config?.suffix?.trim()
  return unit || null
}

/**
 * Value of an attribute in the page language, without its unit.
 */
export const formatAttributeBaseValue = (
  attribute: ResolvedProductAttribute,
  t: TranslateFn,
  n: NumberFormatFn
): string | null =>
  attribute.valueLabel?.trim() ||
  formatRawValue(
    attribute.rawValue,
    t,
    n,
    normalizeMappings(attribute.mappings)
  )

/**
 * Value of an attribute in the page language, followed by its unit.
 */
export const formatAttributeValue = (
  attribute: ResolvedProductAttribute,
  t: TranslateFn,
  n: NumberFormatFn,
  locale: string
): string | null => {
  const base = formatAttributeBaseValue(attribute, t, n)

  if (!base) {
    return null
  }

  // The raw number, not its text: "1 000" is no longer read as a number.
  const value =
    typeof attribute.rawValue === 'number' && !attribute.valueLabel?.trim()
      ? attribute.rawValue
      : base

  return appendAttributeUnit(value, resolveAttributeUnit(attribute), n, locale)
}
