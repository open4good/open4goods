import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import {
  calculateUsualPrice,
  getDataQualityOn20,
  getPriceVerdict,
  getReliabilityVerdict,
  isDataQualityBelowCategoryAverage,
} from './_product-verdict'
import usualPriceCases from './_usual-price-cases.json'

const withDataQuality = (
  value: number,
  relativ: { value?: number; avg?: number } | undefined
): ProductDto =>
  ({
    scores: { scores: { DATA_QUALITY: { value, relativ } } },
  }) as ProductDto

describe('data quality verdict', () => {
  it('rates the position in the category, not the raw criteria count', () => {
    // 19 filled criteria but the lowest of its category
    const product = withDataQuality(19, { value: 0, avg: 2.5 })

    expect(getDataQualityOn20(product)).toBe(0)
    expect(getReliabilityVerdict(product).level).toBe('insufficient')
  })

  it('rates a well documented product of its category as reliable', () => {
    // 7 filled criteria, the best of a category with fewer criteria
    const product = withDataQuality(7, { value: 4.5, avg: 2.5 })

    expect(getDataQualityOn20(product)).toBe(18)
    expect(getReliabilityVerdict(product).level).toBe('excellent')
  })

  it('has no verdict without a relative data quality score', () => {
    const product = withDataQuality(12, undefined)

    expect(getDataQualityOn20(product)).toBeNull()
    expect(getReliabilityVerdict(product).score).toBeNull()
    expect(isDataQualityBelowCategoryAverage(product)).toBe(false)
  })
})

describe('price verdict usual price', () => {
  const day = 86400000
  const history = (records: Array<[number, string | undefined]>) =>
    records.map(([price, datasourceName], index) => ({
      timestamp: index * day,
      price,
      datasourceName,
    }))
  const withShownOffer = (
    price: number,
    datasourceName: string,
    records: Array<[number, string | undefined]>
  ): ProductDto =>
    ({
      offers: {
        bestNewOffer: { price, datasourceName },
        newHistory: { entries: history(records) },
      },
    }) as ProductDto

  // Hisense WF3S8043BB3: e.leclerc around 380 EUR, marketplace days at 1,000+.
  const polluted: Array<[number, string | undefined]> = [
    [370, 'e.leclerc'],
    [1031, 'rueducommerce.fr'],
    [380, 'e.leclerc'],
    [1000, 'fnac.com'],
    [1000, 'fnac.com'],
    [390, 'e.leclerc'],
    [1031, 'rueducommerce.fr'],
  ]

  it("uses the shown merchant's median when it has 3 records", () => {
    expect(calculateUsualPrice(history(polluted), 'e.leclerc')).toBe(380)

    const verdict = getPriceVerdict(withShownOffer(380, 'e.leclerc', polluted))
    expect(verdict.medianPrice).toBe(380)
    expect(verdict.level).toBe('fair')
  })

  it('gives no usual price below 3 merchant records', () => {
    const records = polluted.slice(0, 5)
    expect(calculateUsualPrice(history(records), 'e.leclerc')).toBeNull()
    expect(calculateUsualPrice(history(records), 'e.leclerc', false)).toBe(1000)

    const verdict = getPriceVerdict(withShownOffer(380, 'e.leclerc', records))
    expect(verdict.level).toBe('insufficient')
    expect(verdict.deviationPercent).toBeNull()
    expect(
      getPriceVerdict(withShownOffer(380, 'e.leclerc', records), false).level
    ).toBe('good')
  })

  it("caps the merchant's median by the median of all records", () => {
    // fnac.com is always expensive: its own 1,000 EUR is not usual.
    const records: Array<[number, string | undefined]> = [
      [380, 'e.leclerc'],
      [1000, 'fnac.com'],
      [370, 'e.leclerc'],
      [1000, 'fnac.com'],
      [390, 'e.leclerc'],
      [1000, 'fnac.com'],
      [385, 'e.leclerc'],
    ]
    expect(calculateUsualPrice(history(records), 'fnac.com')).toBe(390)
    expect(
      getPriceVerdict(withShownOffer(1000, 'fnac.com', records)).level
    ).toBe('poor')
  })

  it('gives no usual price for a history without merchants', () => {
    const records: Array<[number, string | undefined]> = [
      [400, undefined],
      [500, undefined],
      [600, undefined],
    ]
    expect(calculateUsualPrice(history(records), 'e.leclerc')).toBeNull()
    expect(calculateUsualPrice(history(records), 'e.leclerc', false)).toBe(500)
  })

  // GOU-3205, Hisense WF3S8043BB3 on beta (30/11): 339.99 EUR at e.leclerc,
  // records without merchant whose median is 902.45 EUR. No "good price -62 %".
  it('has no verdict for the Hisense history without merchants', () => {
    const records: Array<[number, string | undefined]> = [
      [1031.34, undefined],
      [902.45, undefined],
      [499.99, undefined],
      [1086.59, undefined],
      [339.99, undefined],
    ]
    const product = {
      offers: {
        bestNewOffer: { price: 339.99, datasourceName: 'e.leclerc' },
        newHistory: { entries: history(records), average: 760 },
      },
    } as ProductDto

    const verdict = getPriceVerdict(product)
    expect(verdict.level).toBe('insufficient')
    expect(verdict.deviationPercent).toBeNull()
    expect(verdict.medianPrice).toBeNull()
    // Former rule, behind usualPriceMerchantOnly=false.
    expect(getPriceVerdict(product, false).deviationPercent).toBe(-62)
  })

  // GOU-3215: the cases ProductViewMapperTest (mcp-server) also runs.
  it.each(usualPriceCases.cases)('$name', useCase => {
    const toEntries = (records: Array<Array<number | string | null>>) =>
      records.map(([price, datasourceName], index) => ({
        timestamp: index * day,
        price: price as number,
        datasourceName: (datasourceName as string | null) ?? undefined,
      }))
    const usual = calculateUsualPrice(
      toEntries(useCase.history),
      useCase.merchant,
      useCase.merchantOnly,
      toEntries(useCase.merchantHistory)
    )
    if (useCase.usualPrice === null) {
      expect(usual).toBeNull()
    } else {
      expect(usual).toBeCloseTo(useCase.usualPrice, 9)
    }
  })

  it("rates a merchant's price on its merchant history", () => {
    // boulanger.com never held the best price: newHistory has none of its
    // records, newMerchantHistory has three.
    const product = {
      offers: {
        bestNewOffer: { price: 449, datasourceName: 'boulanger.com' },
        newHistory: { entries: history([[399, 'amazon.fr']]) },
        newMerchantHistory: history([
          [479, 'boulanger.com'],
          [399, 'amazon.fr'],
          [469, 'boulanger.com'],
          [469, 'boulanger.com'],
        ]),
      },
    } as ProductDto

    const verdict = getPriceVerdict(product)
    expect(verdict.medianPrice).toBe(469)
    expect(verdict.deviationPercent).toBe(-4)
    expect(verdict.level).toBe('fair')
  })

  // The history is the one of the page's barcode (GOU-5504).
  describe('offer of another barcode', () => {
    const own = { price: 480, datasourceName: 'e.leclerc', condition: 'NEW' }
    const twin = { ...own, price: 300, twinGtin: '4000000000002' }
    const ownUsed = { ...own, price: 310, condition: 'OCCASION' }
    const twinUsed = { ...twin, condition: 'OCCASION' }

    it.each([
      ['new, put forward', { headlineOffer: twin, bestNewOffer: twin }],
      ['only offer, without condition', { headlineOffer: twin }],
      [
        'second-hand, put forward before the new one of the page',
        { headlineOffer: twinUsed, bestNewOffer: own },
      ],
      [
        'new, behind the second-hand one of the page',
        { headlineOffer: ownUsed, bestNewOffer: twin },
      ],
    ])('has no verdict: %s', (_, offers) => {
      const product = {
        offers: {
          ...offers,
          bestPrice: offers.headlineOffer,
          newHistory: { entries: history(polluted) },
        },
      } as unknown as ProductDto
      for (const merchantOnly of [true, false]) {
        expect(getPriceVerdict(product, merchantOnly)).toMatchObject({
          level: 'insufficient',
          deviationPercent: null,
          currentPrice: null,
        })
      }
    })

    it('judges the new offer of the page behind its own second-hand one, as before', () => {
      const product = {
        offers: {
          headlineOffer: ownUsed,
          bestPrice: ownUsed,
          bestNewOffer: own,
          newHistory: { entries: history(polluted) },
        },
      } as unknown as ProductDto
      expect(getPriceVerdict(product)).toMatchObject({
        level: 'poor',
        currentPrice: 480,
        medianPrice: 380,
      })
    })
  })

  it('has no verdict without history', () => {
    const product = withShownOffer(380, 'e.leclerc', [])
    expect(calculateUsualPrice([], 'e.leclerc')).toBeNull()
    expect(getPriceVerdict(product).level).toBe('insufficient')
    expect(getPriceVerdict(product, false).level).toBe('insufficient')
  })
})
