import { describe, expect, it } from 'vitest'
import { isPlausibleMpn, selectPublishableMpn } from './product-mpn'

describe('product-mpn (GOU-3843)', () => {
  it.each([
    'CA8406038',
    '65RP630KX7',
    'MTP03ZD/A',
    'QE55Q60DAUXXC',
    '65pus8808/12',
    '01928',
  ])('accepts the part number %s', value => {
    expect(isPlausibleMpn(value)).toBe(true)
  })

  it.each([
    'TV LED/LCD',
    '65RP630 164 cm Reconditionné',
    'TV LED HD CELED32HD26B7 32 pouces Noir',
    'Stock Electronique',
    'Super10count',
    '123consommables',
    'OCStore',
    'Arboremedia',
    'AB',
    '',
  ])('rejects the label or seller name "%s"', value => {
    expect(isPlausibleMpn(value)).toBe(false)
  })

  it('omits the mpn when every candidate is a label or a seller name', () => {
    expect(
      selectPublishableMpn(
        ['TV LED/LCD', '65RP630 164 cm Reconditionné'],
        '65RP630KX7'
      )
    ).toBeUndefined()
    expect(
      selectPublishableMpn(
        [
          'TV LED HD CELED32HD26B7 32 pouces Noir',
          'Super10count',
          '123consommables',
          'OCStore',
        ],
        'CELED32HD26B7'
      )
    ).toBeUndefined()
  })

  it('keeps the plausible candidate after the labels', () => {
    expect(selectPublishableMpn(['CA8406038'], '32A3G')).toBe('CA8406038')
    expect(selectPublishableMpn(['TV LED/LCD', ' CA8406038 '], null)).toBe(
      'CA8406038'
    )
  })

  it('prefers the candidate equal to the model, spaces and punctuation ignored', () => {
    expect(
      selectPublishableMpn(
        ['Stock Electronique', 'X1234', 'MD 840101'],
        'MD840101'
      )
    ).toBe('MD 840101')
  })

  it('returns undefined without candidate', () => {
    expect(selectPublishableMpn([], 'MD840101')).toBeUndefined()
  })
})
