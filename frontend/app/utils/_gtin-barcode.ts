/**
 * GTIN helpers for the product barcode (GOU-4131).
 *
 * The API serialises the GTIN as a number, so a GTIN starting with 0 (UPC-A
 * read as EAN-13, e.g. 0042420096072) arrives without its leading zeros.
 * `normalizeGtin` restores the full code and picks the bwip-js symbology.
 */

export type GtinBarcodeType = 'ean13' | 'ean8'

export interface NormalizedGtin {
  digits: string
  bcid: GtinBarcodeType
}

const BARCODE_API_URL = 'https://bwipjs-api.metafloor.com/'

const toDigits = (value: unknown): string | null => {
  if (typeof value === 'number') {
    return Number.isSafeInteger(value) && value > 0 ? value.toString() : null
  }

  if (typeof value === 'string') {
    const trimmed = value.trim()
    return /^\d+$/.test(trimmed) ? trimmed : null
  }

  return null
}

/** GS1 check digit: weights 3 and 1 from the right, excluding the check digit. */
const hasValidCheckDigit = (digits: string): boolean => {
  const body = digits.slice(0, -1)
  let sum = 0
  for (let index = 0; index < body.length; index++) {
    const digit = Number(body[body.length - 1 - index])
    sum += index % 2 === 0 ? digit * 3 : digit
  }

  return (10 - (sum % 10)) % 10 === Number(digits.at(-1))
}

/**
 * Returns the GTIN as an EAN-13 (9 to 13 digits padded with zeros, GTIN-14
 * with a leading zero) or an EAN-8 (8 digits), or null when it cannot be
 * rendered as a valid barcode.
 */
export const normalizeGtin = (value: unknown): NormalizedGtin | null => {
  let digits = toDigits(value)
  if (!digits) {
    return null
  }

  if (digits.length === 14 && digits.startsWith('0')) {
    digits = digits.slice(1)
  }

  let normalized: NormalizedGtin | null = null
  if (digits.length === 8) {
    normalized = { digits, bcid: 'ean8' }
  } else if (digits.length > 8 && digits.length <= 13) {
    normalized = { digits: digits.padStart(13, '0'), bcid: 'ean13' }
  }

  return normalized && hasValidCheckDigit(normalized.digits) ? normalized : null
}

export const buildGtinBarcodeUrl = (value: unknown): string | null => {
  const normalized = normalizeGtin(value)
  if (!normalized) {
    return null
  }

  return `${BARCODE_API_URL}?bcid=${normalized.bcid}&text=${normalized.digits}&scale=3&height=10&includetext`
}
