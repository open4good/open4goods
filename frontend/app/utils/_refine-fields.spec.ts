import { describe, expect, it } from 'vitest'

import type { VerticalConfigFullDto } from '~~/shared/api-client'

import {
  buildAttributeFieldMap,
  buildRefineFields,
  refineFieldKey,
} from './_refine-fields'

const category = {
  refineFilters: ['BRAND', 'FREQUENCY_RATE', 'NOT_CONFIGURED'],
  refineGroups: [
    { id: 'size', other: { label: 'Autre taille', field: 'DIAGONALE_POUCES' } },
    { id: 'panel', other: { label: 'Autre', field: 'DISPLAY_TECHNOLOGY' } },
    { id: 'budget' },
  ],
  attributesConfig: {
    configs: [
      { key: 'FREQUENCY_RATE', name: 'Fréquence', filteringType: 'NUMERIC' },
      { key: 'DIAGONALE_POUCES', name: 'Diagonale', filteringType: 'NUMERIC' },
      { key: 'DISPLAY_TECHNOLOGY', name: 'Dalle', filteringType: 'TEXT' },
    ],
  },
} as unknown as VerticalConfigFullDto

describe('refineFieldKey', () => {
  it.each([
    ['attributes.indexed.DIAGONALE_POUCES.value', 'DIAGONALE_POUCES'],
    ['attributes.indexed.DIAGONALE_POUCES.numericValue', 'DIAGONALE_POUCES'],
    ['scores.DIAGONALE_POUCES.value', 'DIAGONALE_POUCES'],
    ['attributes.referentielAttributes.BRAND', 'BRAND'],
    ['price.conditions', 'price.conditions'],
    [undefined, ''],
  ])('reads %s as %s', (mapping, key) => {
    expect(refineFieldKey(mapping)).toBe(key)
  })
})

describe('buildRefineFields', () => {
  it('builds the filters the API leaves out and skips the unknown ones', () => {
    expect(
      buildRefineFields(category, null).map(({ key, field }) => [
        key,
        field.mapping,
        field.valueType,
      ])
    ).toEqual([
      ['BRAND', 'attributes.referentielAttributes.BRAND', 'text'],
      [
        'FREQUENCY_RATE',
        'attributes.indexed.FREQUENCY_RATE.numericValue',
        'numeric',
      ],
      [
        'DIAGONALE_POUCES',
        'attributes.indexed.DIAGONALE_POUCES.numericValue',
        'numeric',
      ],
      [
        'DISPLAY_TECHNOLOGY',
        'attributes.indexed.DISPLAY_TECHNOLOGY.value',
        'text',
      ],
    ])
  })

  it('takes the settings of the API when it knows the field', () => {
    const [size] = buildRefineFields(
      { ...category, refineFilters: ['DIAGONALE_POUCES'], refineGroups: [] },
      {
        technical: [
          {
            mapping: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
            title: 'Diagonale (en pouces)',
            aggregationConfiguration: { buckets: 12 },
          },
        ],
      } as never
    )

    expect(size?.field).toMatchObject({
      title: 'Diagonale (en pouces)',
      valueType: 'numeric',
      aggregationConfiguration: { buckets: 12 },
    })
  })
})

describe('buildAttributeFieldMap', () => {
  it('names an attribute under both its mappings', () => {
    const map = buildAttributeFieldMap(category)
    expect(map['attributes.indexed.DIAGONALE_POUCES.value']?.title).toBe(
      'Diagonale'
    )
    expect(map['attributes.indexed.DIAGONALE_POUCES.numericValue']?.title).toBe(
      'Diagonale'
    )
  })
})
