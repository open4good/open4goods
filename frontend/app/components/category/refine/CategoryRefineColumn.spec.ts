import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { useNuxtApp } from '#app'
import type { VerticalConfigFullDto } from '~~/shared/api-client'
import type { RefineField } from '~/utils/_refine-fields'

import CategoryRefineColumn from './CategoryRefineColumn.vue'

const SIZE = 'attributes.indexed.DIAGONALE_POUCES.numericValue'
const BRAND = 'attributes.referentielAttributes.BRAND'
const HDMI = 'attributes.indexed.HDMI.numericValue'

const category = {
  id: 'tv',
  verticalHomeUrl: 'televiseurs',
  subCategories: [
    {
      id: 'tv_55',
      slug: 'televiseur-55-pouces',
      activatedFilters: [{ field: SIZE, operator: 'EQUALS', value: '55' }],
    },
  ],
  subsets: ['500', '1000'].map(value => ({
    id: `under_${value}`,
    group: 'price',
    criterias: [
      { field: 'price.minPrice.price', operator: 'LOWER_THAN', value },
    ],
  })),
  refineFilters: ['BRAND', 'HDMI'],
  refineGroups: [
    {
      id: 'size',
      type: 'options',
      title: 'Taille d’écran',
      layout: 'tiles',
      helpLink: { label: 'Quelle taille choisir ?', url: '/blog/taille' },
      options: [{ subCategory: 'tv_55', label: '55″', hint: '140 cm' }],
      other: { label: 'Autre taille', field: 'DIAGONALE_POUCES' },
    },
    {
      id: 'budget',
      type: 'options',
      title: 'Budget',
      layout: 'rows',
      options: [
        { subset: 'under_500', label: '< 500 €' },
        { subset: 'under_1000', label: '500 à 1 000 €' },
      ],
    },
  ],
} as unknown as VerticalConfigFullDto

const field = (key: string, mapping: string, title: string): RefineField => ({
  key,
  field: { mapping, title, valueType: 'text' },
})
const fields = [
  field('BRAND', BRAND, 'Marque'),
  field('HDMI', HDMI, 'Prises HDMI'),
  field('DIAGONALE_POUCES', SIZE, 'Diagonale'),
]
const values = (mapping: string) => ({
  name: mapping,
  field: mapping,
  buckets: [{ key: 'a', count: 3 }],
})

const csrfFetch = vi.fn()
let mounted: { unmount: () => void } | null = null

const mountColumn = async (props: object = {}) => {
  const wrapper = await mountSuspended(CategoryRefineColumn, {
    attachTo: document.body,
    props: {
      category,
      activeSubCategoryId: null,
      state: { filters: [], subsetIds: [] },
      fields,
      visible: true,
      filterOptions: null,
      aggregations: [values(BRAND), values(SIZE)],
      baselineAggregations: [],
      ...props,
    },
  })
  await flushPromises()
  mounted = wrapper
  const choice = (key: string) =>
    wrapper.get(`[data-testid="refine-choice-${key}"]`)
  return { wrapper, choice }
}

describe('CategoryRefineColumn (GOU-5128)', () => {
  beforeEach(() => {
    csrfFetch.mockReset()
    csrfFetch.mockResolvedValue({ 'size:tv_55': 12, 'budget:under_500': 0 })
    ;(useNuxtApp() as unknown as { $fetch: unknown }).$fetch = csrfFetch
  })
  afterEach(() => {
    mounted?.unmount()
    mounted = null
  })

  it('renders a sub-category as a bare link and the other choices as toggles', async () => {
    const { wrapper, choice } = await mountColumn({
      state: { filters: [], subsetIds: ['under_1000'] },
    })

    const size = choice('size:tv_55')
    expect(size.element.tagName).toBe('A')
    expect(size.attributes('href')).toBe('/televiseurs/televiseur-55-pouces')
    expect(size.attributes('aria-current')).toBeUndefined()
    const budget = choice('budget:under_1000')
    expect(budget.attributes('aria-pressed')).toBe('true')
    // An amount never breaks inside.
    expect(budget.text()).toContain('500 à 1\u00a0000\u00a0€')

    await size.trigger('click')
    expect(wrapper.emitted('open')?.[0]?.[0]).toMatchObject({
      subCategoryId: 'tv_55',
      state: { filters: [], subsetIds: ['under_1000'] },
    })
    await budget.trigger('click')
    expect(wrapper.emitted('toggle')).toEqual([
      [{ filters: [], subsetIds: [] }],
    ])
  })

  it('asks the numbers of every choice in one call; a choice at 0 stays and does nothing', async () => {
    const { wrapper, choice } = await mountColumn()

    expect(csrfFetch).toHaveBeenCalledTimes(1)
    const [url, { body }] = csrfFetch.mock.calls[0]!
    expect(url).toBe('/api/products/counts')
    expect(body.verticalId).toBe('tv')
    expect(body.counts.map(({ key }: { key: string }) => key)).toEqual([
      'size:tv_55',
      'budget:under_500',
      'budget:under_1000',
    ])

    const empty = choice('budget:under_500')
    expect(empty.attributes('aria-disabled')).toBe('true')
    await empty.trigger('click')
    expect(wrapper.emitted('toggle')).toBeUndefined()
    // Without a number, a choice is not taken for an empty one.
    expect(
      choice('budget:under_1000').attributes('aria-disabled')
    ).toBeUndefined()
  })

  it('asks no number while hidden, and keeps the choices when the call fails', async () => {
    const error = vi.spyOn(console, 'error').mockImplementation(() => {})
    csrfFetch.mockRejectedValue(new Error('502'))
    const { wrapper, choice } = await mountColumn({ visible: false })
    expect(csrfFetch).not.toHaveBeenCalled()

    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(csrfFetch).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.refine-choice__count').exists()).toBe(false)
    expect(choice('size:tv_55').attributes('aria-disabled')).toBeUndefined()
    error.mockRestore()
  })

  it('folds the filters that have values, and « Autre taille » opens its own with the focus', async () => {
    const { wrapper } = await mountColumn()

    expect(wrapper.find('[data-testid="refine-fold-BRAND"]').exists()).toBe(
      true
    )
    // Neither an empty block nor a button without effect for a field the answer leaves out.
    expect(wrapper.find('[data-testid="refine-fold-HDMI"]').exists()).toBe(
      false
    )
    await wrapper.setProps({ aggregations: [values(BRAND)] })
    expect(wrapper.find('[data-testid="refine-other-size"]').exists()).toBe(
      false
    )

    await wrapper.setProps({ aggregations: [values(BRAND), values(SIZE)] })
    await wrapper.get('[data-testid="refine-other-size"]').trigger('click')
    await flushPromises()
    const fold = wrapper.get('[data-testid="refine-fold-DIAGONALE_POUCES"]')
    expect(fold.attributes('aria-expanded')).toBe('true')
    expect(document.activeElement).toBe(fold.element)
  })

  it('marks the page of a sub-category and links back to its parent', async () => {
    const { wrapper, choice } = await mountColumn({
      activeSubCategoryId: 'tv_55',
    })

    expect(choice('size:tv_55').attributes('aria-current')).toBe('page')
    const all = wrapper.get('[data-testid="refine-all-size"]')
    expect(all.attributes('href')).toBe('/televiseurs')
    expect(all.text()).toBe('Toutes les tailles')
    await all.trigger('click')
    expect(wrapper.emitted('open')?.[0]?.[0]).toMatchObject({
      href: '/televiseurs',
      subCategoryId: null,
    })
  })
})
