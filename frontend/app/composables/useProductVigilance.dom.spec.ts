import { describe, expect, it } from 'vitest'
import { ref } from 'vue'
import type { ProductDto } from '~~/shared/api-client'
import { useProductVigilance } from './useProductVigilance'

describe('useProductVigilance', () => {
  it('identifies end of life warning', () => {
    const product = ref<ProductDto>({
      eprel: {
        onMarketEndDate: Date.parse('2020-01-01T00:00:00Z'),
      },
    } as ProductDto)

    const { isEndOfLife, alerts } = useProductVigilance(product)
    expect(isEndOfLife.value).toBe(true)
    expect(alerts.value.some(a => a.key === 'eol')).toBe(true)
  })

  it('identifies conflicting attributes warning', () => {
    const product = ref<ProductDto>({
      attributes: {
        allAttributes: {
          attr1: {
            sourcing: {
              conflicts: true,
            },
          },
        },
      },
    } as ProductDto)

    const { hasConflictingAttributes, alerts } = useProductVigilance(product)
    expect(hasConflictingAttributes.value).toBe(true)
    expect(alerts.value.some(a => a.key === 'conflicts')).toBe(true)
  })

  it('identifies a conflict carried only by an indexed attribute', () => {
    const product = ref<ProductDto>({
      attributes: {
        indexedAttributes: {
          REPAIRABILITY_INDEX: { value: '3.2', sourcing: { conflicts: true } },
        },
        allAttributes: {
          'REPAIRABILITY INDEX': { sourcing: { conflicts: false } },
        },
      },
    } as ProductDto)

    const { hasConflictingAttributes, alerts } = useProductVigilance(product)
    expect(hasConflictingAttributes.value).toBe(true)
    expect(alerts.value.some(a => a.key === 'conflicts')).toBe(true)
  })

  it('identifies low data quality warning', () => {
    const product = ref<ProductDto>({
      scores: {
        scores: {
          DATA_QUALITY: {
            value: 12,
            relativ: {
              value: 2.0,
              avg: 3.0,
            },
          },
        },
      },
    } as ProductDto)

    const { isLowDataQuality, alerts } = useProductVigilance(product)
    expect(isLowDataQuality.value).toBe(true)
    expect(alerts.value.some(a => a.key === 'quality')).toBe(true)
  })

  it('compares data quality with the category, not the raw criteria count', () => {
    const product = ref<ProductDto>({
      scores: {
        scores: {
          DATA_QUALITY: {
            value: 2,
            relativ: {
              value: 4.5,
              avg: 3.0,
            },
          },
        },
      },
    } as ProductDto)

    const { isLowDataQuality } = useProductVigilance(product)
    expect(isLowDataQuality.value).toBe(false)
  })

  it('identifies low competition warning', () => {
    const product = ref<ProductDto>({
      offers: {
        offersByCondition: {
          NEW: [{ price: 10 }],
        },
      },
    } as ProductDto)

    const { isLowCompetition, alerts } = useProductVigilance(product)
    expect(isLowCompetition.value).toBe(true)
    expect(alerts.value.some(a => a.key === 'competition')).toBe(true)
  })

  it('adds one alert for a similar model, whatever the verdict (GOU-5754)', () => {
    const alertKeys = (nearModel: object | undefined) =>
      useProductVigilance(
        ref({ base: { nearModel } } as ProductDto)
      ).alerts.value.map(({ key }) => key)
    const other = { gtin: 2, bestName: 'ACME B', fullSlug: '/lave-linge/2-b' }

    expect(alertKeys({ ...other, confidence: 'CONTRADICTED' })).toEqual([
      'nearModel',
    ])
    expect(alertKeys({ ...other, confidence: 'UNPROVEN' })).toEqual([
      'nearModel',
    ])
    expect(alertKeys(undefined)).toEqual([])
    // No page to link, or a verdict added later to the contract.
    expect(
      alertKeys({ ...other, confidence: 'UNPROVEN', fullSlug: ' ' })
    ).toEqual([])
    expect(alertKeys({ ...other, confidence: 'OTHER' })).toEqual([])
  })
})
