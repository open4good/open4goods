import { describe, expect, it } from 'vitest'
import { buildGtinBarcodeUrl, normalizeGtin } from './_gtin-barcode'

const url = (bcid: string, text: string) =>
  `https://bwipjs-api.metafloor.com/?bcid=${bcid}&text=${text}&scale=3&height=10&includetext`

describe('gtin barcode helpers', () => {
  it('pads a numeric GTIN that lost its leading zeros to 13 digits', () => {
    expect(buildGtinBarcodeUrl(42420096072)).toBe(url('ean13', '0042420096072'))
    expect(buildGtinBarcodeUrl(633690243244)).toBe(
      url('ean13', '0633690243244')
    )
    expect(buildGtinBarcodeUrl('840493601595')).toBe(
      url('ean13', '0840493601595')
    )
  })

  it('keeps a 13-digit GTIN without leading zero unchanged', () => {
    expect(buildGtinBarcodeUrl(3017620422003)).toBe(
      url('ean13', '3017620422003')
    )
    expect(buildGtinBarcodeUrl(' 3017620422003 ')).toBe(
      url('ean13', '3017620422003')
    )
  })

  it('brings a GTIN-14 with a leading zero back to 13 digits', () => {
    expect(normalizeGtin('03017620422003')).toEqual({
      digits: '3017620422003',
      bcid: 'ean13',
    })
  })

  it('keeps an 8-digit GTIN as EAN-8', () => {
    expect(buildGtinBarcodeUrl(96385074)).toBe(url('ean8', '96385074'))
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
    expect(buildGtinBarcodeUrl(value)).toBeNull()
  })
})
