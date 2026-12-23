export type NumberFormatter = (
  value: number,
  options?: Intl.NumberFormatOptions
) => string

type FormatNumericRangeValueOptions = {
  isPrice?: boolean
  fallback?: string
}

const DEFAULT_FALLBACK = '–'

/** True when the displayed value is a plain number (not a class such as "A"). */
export const isNumericValue = (
  value: string | number | null | undefined
): boolean => {
  if (typeof value === 'number') return Number.isFinite(value)
  if (typeof value !== 'string') return false
  const text = value.trim().replace(',', '.')
  return text.length > 0 && Number.isFinite(Number(text))
}

/**
 * Raw attribute value ("8.4") as shown to the user: a plain number follows the
 * locale of the formatter, any other text ("A", "2 ans") is only trimmed.
 */
export const formatAttributeText = (
  value: string | number,
  formatter: NumberFormatter
): string => {
  const text = String(value).trim()
  return isNumericValue(text)
    ? formatter(Number(text.replace(',', '.')), { maximumFractionDigits: 2 })
    : text
}

export const formatNumericRangeValue = (
  value: number | string | null | undefined,
  formatter: NumberFormatter,
  {
    isPrice = false,
    fallback = DEFAULT_FALLBACK,
  }: FormatNumericRangeValueOptions = {}
): string => {
  if (value == null || value === '') {
    return fallback
  }

  const numeric = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(numeric)) {
    return typeof value === 'string' ? value : fallback
  }

  const formatOptions: Intl.NumberFormatOptions = isPrice
    ? { maximumFractionDigits: 0, minimumFractionDigits: 0 }
    : { maximumFractionDigits: 1, minimumFractionDigits: 0 }

  return formatter(numeric, formatOptions)
}
