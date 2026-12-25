import { describe, expect, it } from 'vitest'

import type { VerticalConfigFullDto } from '~~/shared/api-client'
import { RefineGroupDtoLayoutEnum } from '~~/shared/api-client/models/RefineGroupDto'

import type { RefineState } from './_category-refine'
import { buildRefineColumn } from './_category-refine'

const equals = (key: string, value: string) => ({
  field: `attributes.indexed.${key}.value`,
  operator: 'EQUALS' as const,
  value,
})
const atLeast = (key: string, value: string) => ({
  field: `attributes.indexed.${key}.numericValue`,
  operator: 'GREATER_THAN_OR_EQUAL' as const,
  value,
})
const term = (key: string, value: string) => ({
  field: `attributes.indexed.${key}.value`,
  operator: 'term' as const,
  terms: [value],
})

const tv = {
  verticalHomeUrl: 'televiseurs',
  subCategories: [
    {
      id: 'tv_55',
      slug: 'televiseur-55-pouces',
      activatedFilters: [equals('DIAGONALE_POUCES', '55')],
    },
    {
      id: 'tv_65',
      slug: 'televiseur-65-pouces',
      activatedFilters: [equals('DIAGONALE_POUCES', '65')],
    },
    {
      id: 'tv_oled',
      slug: 'televiseur-oled',
      activatedFilters: [equals('DISPLAY_TECHNOLOGY', 'OLED')],
    },
  ],
  subsets: [
    {
      id: 'price_lower_500',
      group: 'price',
      criterias: [
        { field: 'price.minPrice.price', operator: 'LOWER_THAN', value: '500' },
      ],
    },
    {
      id: 'price_500_1000',
      group: 'price',
      criterias: [
        {
          field: 'price.minPrice.price',
          operator: 'GREATER_THAN',
          value: '500',
        },
      ],
    },
    {
      id: 'small_screens',
      group: 'screen_size',
      criterias: [atLeast('DIAGONALE_POUCES', '20')],
    },
  ],
  refineGroups: [
    {
      id: 'size',
      type: 'options',
      title: 'Taille d’écran',
      layout: 'tiles',
      helpLink: { label: 'Quelle taille choisir ?', url: '/blog/taille' },
      options: [
        { subCategory: 'tv_55', label: '55″', hint: '140 cm' },
        { subCategory: 'tv_65', label: '65″' },
        { subCategory: 'tv_closed', label: '98″' },
      ],
      other: { label: 'Autre taille', field: 'DIAGONALE_POUCES' },
    },
    {
      id: 'budget',
      type: 'options',
      title: 'Budget',
      layout: 'rows',
      options: [
        { subset: 'price_lower_500', label: '< 500 €' },
        { subset: 'price_500_1000', label: '500 à 1 000 €' },
      ],
    },
    { id: 'condition', type: 'condition', title: 'État', layout: 'tiles' },
    {
      id: 'panel',
      type: 'options',
      title: 'Dalle',
      layout: 'rows',
      options: [{ subCategory: 'tv_oled', label: 'OLED' }],
      other: { label: 'Autre dalle', field: 'DISPLAY_TECHNOLOGY' },
    },
    {
      id: 'gone',
      type: 'options',
      title: 'Vide',
      options: [{ subset: 'unknown', label: 'Rien' }],
    },
  ],
} as unknown as VerticalConfigFullDto

const build = (
  state: Partial<RefineState> = {},
  activeSubCategoryId: string | null = null,
  category = tv
) => {
  const column = buildRefineColumn({
    category,
    activeSubCategoryId,
    state: { filters: [], subsetIds: [], ...state },
    conditionLabels: { new: 'Neuf', used: 'Occasion' },
  })
  const group = (id: string) => column.groups.find(entry => entry.id === id)!
  const choice = (key: string) =>
    column.groups.flatMap(({ choices }) => choices).find(c => c.key === key)!
  return { column, group, choice }
}

describe('buildRefineColumn', () => {
  it('keeps the order of the configuration and leaves out what has no target', () => {
    const { column, group } = build()

    expect(column.groups.map(({ id }) => id)).toEqual([
      'size',
      'budget',
      'condition',
      'panel',
    ])
    expect(group('size').choices.map(({ label }) => label)).toEqual([
      '55″',
      '65″',
    ])
    expect(group('budget').layout).toBe(RefineGroupDtoLayoutEnum.Rows)
    expect(column.keys).toEqual([
      'DIAGONALE_POUCES',
      'price.minPrice.price',
      'price.conditions',
      'DISPLAY_TECHNOLOGY',
    ])
  })

  it('opens pages from the category and keeps the other choices', () => {
    const { choice, group } = build({ subsetIds: ['price_lower_500'] })

    expect(choice('size:tv_55')).toMatchObject({
      active: false,
      link: {
        href: '/televiseurs/televiseur-55-pouces',
        subCategoryId: 'tv_55',
        current: false,
      },
      state: { filters: [], subsetIds: ['price_lower_500'] },
    })
    expect(choice('budget:price_lower_500')).toMatchObject({
      active: true,
      link: null,
    })
    expect(group('budget').clearedState.subsetIds).toEqual([])
    expect(group('size')).toMatchObject({
      parentHref: null,
      other: { key: 'DIAGONALE_POUCES' },
    })
  })

  it('filters in place on a sub-category page, except in its own group', () => {
    const { choice, group } = build(
      { filters: [term('DISPLAY_TECHNOLOGY', 'OLED')] },
      'tv_55'
    )

    expect(choice('size:tv_55')).toMatchObject({
      active: true,
      link: { current: true },
    })
    expect(choice('size:tv_65')).toMatchObject({
      active: false,
      link: { href: '/televiseurs/televiseur-65-pouces' },
      state: { filters: [term('DISPLAY_TECHNOLOGY', 'OLED')] },
    })
    expect(group('size')).toMatchObject({
      parentHref: '/televiseurs',
      other: null,
    })
    expect(choice('panel:tv_oled')).toMatchObject({ active: true, link: null })
    expect(group('panel').clearedState.filters).toEqual([])
  })

  it('replaces the choice of the group, older subsets on the same field included', () => {
    const { choice, group } = build({
      filters: [
        {
          field: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
          operator: 'range',
          min: 40,
        },
      ],
      subsetIds: ['small_screens', 'price_lower_500'],
    })

    expect(group('size').clearedState).toEqual({
      filters: [],
      subsetIds: ['price_lower_500'],
    })
    expect(choice('budget:price_500_1000').state.subsetIds).toEqual([
      'small_screens',
      'price_500_1000',
    ])
  })

  it('counts a choice with the page and the other choices', () => {
    const { choice } = build({ subsetIds: ['price_lower_500'] }, 'tv_55')

    expect(choice('size:tv_65').countFilters).toEqual({
      filters: [term('DIAGONALE_POUCES', '65')],
      filterGroups: [
        {
          should: [
            {
              field: 'price.minPrice.price',
              operator: 'range',
              min: undefined,
              max: 500,
              maxExclusive: true,
            },
          ],
        },
      ],
    })
    expect(choice('condition:OCCASION').countFilters?.filters).toEqual([
      term('DIAGONALE_POUCES', '55'),
      { field: 'price.conditions', operator: 'term', terms: ['OCCASION'] },
    ])
  })

  it('keeps a filter another group needs', () => {
    const fridge = {
      verticalHomeUrl: 'refrigerateurs',
      subCategories: [
        {
          id: 'no_frost',
          slug: 'no-frost',
          activatedFilters: [
            equals('COOLING_SYSTEM', 'NO_FROST'),
            atLeast('TOTAL_VOLUME', '100'),
          ],
        },
        {
          id: 'big',
          slug: 'grand',
          activatedFilters: [atLeast('TOTAL_VOLUME', '400')],
        },
        { id: 'page', slug: 'page', activatedFilters: [equals('X', '1')] },
      ],
      refineGroups: [
        {
          id: 'volume',
          type: 'options',
          options: [{ subCategory: 'big', label: 'Grand' }],
          other: { label: 'Autre volume', field: 'TOTAL_VOLUME' },
        },
        {
          id: 'cooling',
          type: 'options',
          options: [{ subCategory: 'no_frost', label: 'No Frost' }],
          other: { label: 'Autre froid', field: 'COOLING_SYSTEM' },
        },
      ],
    } as unknown as VerticalConfigFullDto
    const chosen = build({}, 'page', fridge).choice('cooling:no_frost').state

    const { group, column } = build(chosen, 'page', fridge)
    expect(group('volume').clearedState).toEqual(chosen)
    expect(group('cooling').clearedState.filters).toEqual([])
    expect(column.keys).toEqual(['TOTAL_VOLUME', 'COOLING_SYSTEM'])
  })
})
