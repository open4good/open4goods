import { describe, expect, it, vi } from 'vitest'
import type { AggregationResponseDto } from '~~/shared/api-client'
import {
  logFacetQualityIssues,
  sanitizeFacetAggregations,
} from './facet-quality'

describe('sanitizeFacetAggregations', () => {
  it('drops empty labels and merges duplicated normalized labels', () => {
    const aggregations: AggregationResponseDto[] = [
      {
        field: 'datasource',
        buckets: [
          { key: ' Amazon ', count: 2 },
          { key: 'amazon', count: 1 },
          { key: ' ', count: 5 },
        ],
      },
    ]

    const sanitized = sanitizeFacetAggregations(aggregations)

    expect(sanitized[0]?.buckets).toEqual([{ key: ' Amazon ', count: 3 }])
  })

  it('keeps the label of a value code, and adds none to a value without label', () => {
    const sanitized = sanitizeFacetAggregations([
      {
        field: 'attributes.indexed.COLD_TYPE.value',
        buckets: [
          { key: 'FAN_COOLED', label: 'Froid ventilé', count: 4 },
          { key: 'OTHER', count: 1 },
        ],
      },
    ])

    expect(sanitized[0]?.buckets).toEqual([
      { key: 'FAN_COOLED', label: 'Froid ventilé', count: 4 },
      { key: 'OTHER', count: 1 },
    ])
  })

  it.each([
    ['only the second value has one', undefined, 'Oui', 'Oui'],
    ['the label of the first value is blank', ' ', 'Oui', 'Oui'],
    ['both values have one', 'Oui', 'Avec', 'Oui'],
    ['only the first value has one', 'Oui', undefined, 'Oui'],
  ])(
    'keeps the first non-empty label of merged values when %s',
    (_case, first, second, expected) => {
      const sanitized = sanitizeFacetAggregations([
        {
          field: 'attributes.indexed.STEAM.value',
          buckets: [
            { key: 'YES', label: first, count: 3 },
            { key: 'yes', label: second, count: 2 },
          ],
        },
      ])

      expect(sanitized[0]?.buckets).toEqual([
        { key: 'YES', label: expected, count: 5 },
      ])
    }
  )

  // The « occasion » toggle reads the OCCASION bucket (GOU-4579).
  it('counts the refurbished offers with the occasion ones, whichever are the most frequent', () => {
    const sanitized = sanitizeFacetAggregations([
      {
        field: 'price.conditions',
        buckets: [
          { key: 'NEW', count: 50 },
          { key: 'REFURBISHED', count: 20 },
          { key: 'OCCASION', count: 5 },
        ],
      },
    ])

    expect(sanitized[0]?.buckets).toEqual([
      { key: 'NEW', count: 50 },
      { key: 'OCCASION', count: 25 },
    ])
  })
})

describe('logFacetQualityIssues', () => {
  it('warns when duplicate taxonomy labels are detected', () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {})

    logFacetQualityIssues([
      {
        field: 'googleTaxonomyId',
        buckets: [
          { key: 'Télévision', count: 1 },
          { key: 'televisions', count: 1 },
        ],
      },
    ])

    expect(warnSpy).toHaveBeenCalled()
    warnSpy.mockRestore()
  })

  it('does not report the second-hand conditions, merged on purpose', () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {})

    logFacetQualityIssues([
      {
        field: 'price.conditions',
        buckets: [
          { key: 'REFURBISHED', count: 20 },
          { key: 'OCCASION', count: 5 },
        ],
      },
    ])

    expect(warnSpy).not.toHaveBeenCalled()
    warnSpy.mockRestore()
  })
})
