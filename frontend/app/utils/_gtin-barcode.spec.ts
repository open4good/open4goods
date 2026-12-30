import {
  BarcodeFormat,
  BinaryBitmap,
  HybridBinarizer,
  MultiFormatOneDReader,
  RGBLuminanceSource,
} from '@zxing/library'
import { describe, expect, it } from 'vitest'
import {
  buildGtinBarcode,
  encodeGtinModules,
  normalizeGtin,
} from './_gtin-barcode'

/** Paints the path of the barcode and reads it with ZXing, a real barcode reader. */
const scan = (value: unknown) => {
  const { width, height, path } = buildGtinBarcode(value)!
  const scale = 3
  const pixels = new Uint8ClampedArray(width * scale * height * scale).fill(255)
  for (const [, x, bar] of path.matchAll(/M(\d+) 0h(\d+)v40h-\d+z/g)) {
    for (let row = 0; row < height * scale; row++) {
      const start = row * width * scale + Number(x) * scale
      pixels.fill(0, start, start + Number(bar) * scale)
    }
  }
  const source = new RGBLuminanceSource(pixels, width * scale, height * scale)
  const result = new MultiFormatOneDReader(new Map()).decode(
    new BinaryBitmap(new HybridBinarizer(source))
  )
  const format = BarcodeFormat[result.getBarcodeFormat()]
  // UPC-A is the EAN-13 with a leading 0, same bars: ZXing drops that 0.
  return format === 'UPC_A'
    ? { text: `0${result.getText()}`, format: 'EAN_13' }
    : { text: result.getText(), format }
}

describe('gtin barcode helpers', () => {
  it.each([
    // Numeric GTINs that lost their leading zeros.
    [42420096072, '0042420096072', 'ean13'],
    [633690243244, '0633690243244', 'ean13'],
    ['840493601595', '0840493601595', 'ean13'],
    [3017620422003, '3017620422003', 'ean13'],
    [' 3017620422003 ', '3017620422003', 'ean13'],
    // GTIN-14 with a leading zero.
    ['03017620422003', '3017620422003', 'ean13'],
    [96385074, '96385074', 'ean8'],
  ])('normalizes %s to %s (%s)', (value, digits, type) => {
    expect(normalizeGtin(value)).toEqual({ digits, type })
  })

  it('encodes the published EAN-13 and EAN-8 examples', () => {
    // 4003994155486 and 55123457: worked examples of the EAN article of Wikipedia.
    expect(encodeGtinModules({ digits: '4003994155486', type: 'ean13' })).toBe(
      [
        '101',
        '0001101 0100111 0111101 0001011 0010111 0011101',
        '01010',
        '1100110 1001110 1001110 1011100 1001000 1010000',
        '101',
      ]
        .join('')
        .replaceAll(' ', '')
    )
    expect(encodeGtinModules({ digits: '55123457', type: 'ean8' })).toBe(
      [
        '101',
        '0110001 0110001 0011001 0010011',
        '01010',
        '1000010 1011100 1001110 1000100',
        '101',
      ]
        .join('')
        .replaceAll(' ', '')
    )
  })

  // One EAN-13 per first digit: it selects the sets of the left half.
  it.each(Array.from({ length: 10 }, (_, digit) => digit))(
    'draws an EAN-13 starting with %i that a reader decodes',
    first => {
      const digits = Array.from({ length: 10 }, (_, check) =>
        normalizeGtin(`${first}12345678906`.slice(0, 12) + check)
      ).find(Boolean)!.digits
      expect(scan(digits)).toEqual({ text: digits, format: 'EAN_13' })
    }
  )

  it.each(['96385074', '55123457', '12345670'])(
    'draws the EAN-8 %s that a reader decodes',
    digits => {
      expect(scan(digits)).toEqual({ text: digits, format: 'EAN_8' })
    }
  )

  it('keeps the quiet zones in the drawing', () => {
    expect(buildGtinBarcode('3017620422003')).toMatchObject({
      width: 113,
      height: 40,
      path: expect.stringMatching(/^M11 0h1v40h-1z.*M105 0h1v40h-1z$/),
    })
    expect(buildGtinBarcode('96385074')).toMatchObject({
      width: 81,
      path: expect.stringMatching(/^M7 0h1v40h-1z.*M73 0h1v40h-1z$/),
    })
  })

  it.each([
    null,
    undefined,
    '',
    0,
    -42420096072,
    1.5,
    'abc',
    '30176204220a3',
    '123456789012345',
    '13017620422003',
    1234567,
    3017620422004,
  ])('returns no barcode for %s', value => {
    expect(normalizeGtin(value)).toBeNull()
    expect(buildGtinBarcode(value)).toBeNull()
  })
})
