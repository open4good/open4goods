import { afterEach, describe, expect, it } from 'vitest'
import {
  formatOfferCheckedAt,
  isBestPriceUnderOtherBarcode,
  resolveOfferAvailability,
} from './_offer-mentions'

describe('formatOfferCheckedAt', () => {
  const initialZone = process.env.TZ
  afterEach(() => {
    process.env.TZ = initialZone
  })

  it.each(['UTC', 'Europe/Paris', 'America/New_York'])(
    'writes the Paris day and time around midnight in %s',
    zone => {
      process.env.TZ = zone
      // 23:05 UTC on the 23rd is 00:05 on the 24th in Paris.
      expect(
        formatOfferCheckedAt(Date.UTC(2026, 11, 23, 23, 5), 'fr-FR')
      ).toEqual({ date: '24 déc.', time: '00:05' })
      expect(
        formatOfferCheckedAt(Date.UTC(2026, 11, 23, 22, 59), 'fr-FR')
      ).toEqual({ date: '23 déc.', time: '23:59' })
      expect(
        formatOfferCheckedAt(Date.UTC(2026, 11, 23, 23, 5), 'en-US')
      ).toEqual({ date: 'Dec 24', time: '00:05' })
    }
  )

  it('follows summer time and writes "1er" in French', () => {
    expect(
      formatOfferCheckedAt(Date.UTC(2026, 5, 30, 22, 30), 'fr-FR')
    ).toEqual({ date: '1er juil.', time: '00:30' })
  })

  it.each([undefined, null, 0, -1, Number.NaN, Infinity])(
    'returns null for %s',
    timeStamp => {
      expect(formatOfferCheckedAt(timeStamp, 'fr-FR')).toBeNull()
    }
  )
})

describe('isBestPriceUnderOtherBarcode (GOU-5504)', () => {
  const twin = { price: 479, twinGtin: '4000000000002' }

  it.each([
    ['an offer of the page', { price: 479 }, [{ price: 479 }], false],
    ['the only offer, under another barcode', twin, [twin], true],
    ['a dearer offer of the page', twin, [twin, { price: 499 }], true],
    [
      'an offer of the page at the same price',
      twin,
      [twin, { price: 479 }],
      false,
    ],
    [
      'an out-of-stock offer of the page at the same price',
      twin,
      [twin, { price: 479, quantityInStock: 0 }],
      true,
    ],
    ['another barcode at the same price', twin, [twin, { ...twin }], true],
    ['an out-of-stock offer', { ...twin, quantityInStock: 0 }, [twin], false],
  ])('%s', (_, offer, sameStateOffers, expected) => {
    expect(isBestPriceUnderOtherBarcode(offer, sameStateOffers)).toBe(expected)
  })
})

describe('resolveOfferAvailability', () => {
  it.each([
    [undefined, 'unknown'],
    [null, 'unknown'],
    [0, 'outOfStock'],
    [1, null],
  ])('reads a quantity of %s as %s', (quantityInStock, expected) => {
    expect(resolveOfferAvailability({ quantityInStock })).toBe(expected)
  })
})
