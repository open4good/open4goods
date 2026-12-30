/**
 * GTIN helpers for the product barcode (GOU-4131).
 *
 * The API serialises the GTIN as a number, so a GTIN starting with 0 (UPC-A
 * read as EAN-13, e.g. 0042420096072) arrives without its leading zeros.
 * `normalizeGtin` restores the full code and picks the symbology;
 * `buildGtinBarcode` draws it without any library nor third party (GOU-5636).
 */

export type GtinBarcodeType = 'ean13' | 'ean8'

export interface NormalizedGtin {
  digits: string
  type: GtinBarcodeType
}

/** Drawing in modules, the width of the thinnest bar; `path` holds the dark bars. */
export interface GtinBarcode {
  width: number
  height: number
  path: string
}

const BARCODE_HEIGHT = 40

/** Light margins (left, right) that a reader needs around the bars, in modules. */
const QUIET_ZONES: Record<GtinBarcodeType, [number, number]> = {
  ean13: [11, 7],
  ean8: [7, 7],
}

/** Set A (odd parity) of each digit, 1 for a dark module. Sets B and C derive from it. */
const SET_A = [
  '0001101',
  '0011001',
  '0010011',
  '0111101',
  '0100011',
  '0110001',
  '0101111',
  '0111011',
  '0110111',
  '0001011',
]

/** Sets of the six left digits of an EAN-13: they carry its first digit, which has no bars. */
const EAN13_LEFT_SETS = [
  'AAAAAA',
  'AABABB',
  'AABBAB',
  'AABBBA',
  'ABAABB',
  'ABBAAB',
  'ABBBAA',
  'ABABAB',
  'ABABBA',
  'ABBABA',
]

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
    normalized = { digits, type: 'ean8' }
  } else if (digits.length > 8 && digits.length <= 13) {
    normalized = { digits: digits.padStart(13, '0'), type: 'ean13' }
  }

  return normalized && hasValidCheckDigit(normalized.digits) ? normalized : null
}

const encodeDigit = (digit: string, set: string): string => {
  const setA = SET_A[Number(digit)]!
  if (set === 'A') {
    return setA
  }

  const setC = [...setA].map(module => (module === '1' ? '0' : '1'))
  return (set === 'B' ? setC.reverse() : setC).join('')
}

/** Modules of the symbol from the left guard to the right one, 1 for a dark module. */
export const encodeGtinModules = ({ digits, type }: NormalizedGtin): string => {
  const leftSets =
    type === 'ean13' ? EAN13_LEFT_SETS[Number(digits[0])]! : 'AAAA'
  const encoded = type === 'ean13' ? digits.slice(1) : digits
  const half = encoded.length / 2
  const left = [...encoded.slice(0, half)].map((digit, index) =>
    encodeDigit(digit, leftSets[index]!)
  )
  const right = [...encoded.slice(half)].map(digit => encodeDigit(digit, 'C'))

  return ['101', ...left, '01010', ...right, '101'].join('')
}

/** Returns the barcode of a GTIN, quiet zones included, or null when it has none. */
export const buildGtinBarcode = (value: unknown): GtinBarcode | null => {
  const normalized = normalizeGtin(value)
  if (!normalized) {
    return null
  }

  const modules = encodeGtinModules(normalized)
  const [before, after] = QUIET_ZONES[normalized.type]
  const path = [...modules.matchAll(/1+/g)]
    .map(
      ({ index, 0: { length } }) =>
        `M${before + index} 0h${length}v${BARCODE_HEIGHT}h-${length}z`
    )
    .join('')

  return {
    width: before + modules.length + after,
    height: BARCODE_HEIGHT,
    path,
  }
}
