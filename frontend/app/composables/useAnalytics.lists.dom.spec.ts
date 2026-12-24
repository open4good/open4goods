import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useAnalytics } from './useAnalytics'

const { trackEvent } = vi.hoisted(() => ({ trackEvent: vi.fn() }))

mockNuxtImport('useNuxtApp', () => () => ({
  $plausible: { trackEvent },
}))
mockNuxtImport('useRuntimeConfig', () => () => ({
  public: { plausible: { enabled: true } },
}))
vi.mock('~/utils/do-not-track', () => ({ isDoNotTrackEnabled: () => false }))

// GOU-5125: Plausible silently drops array and object properties.
describe('listes envoyées à Plausible', () => {
  beforeEach(() => {
    trackEvent.mockClear()
  })

  // As in the request body: JSON leaves the undefined properties out.
  const lastProps = (): Record<string, unknown> => {
    expect(trackEvent).toHaveBeenCalledTimes(1)
    const props = JSON.parse(JSON.stringify(trackEvent.mock.calls[0]![1].props))
    expect(
      Object.values(props).filter(value => typeof value === 'object')
    ).toEqual([])
    return props
  }

  it('trie, dédoublonne et joint les filtres et les choix rapides', () => {
    useAnalytics().trackFilterChange({
      categoryId: 'tv',
      categorySlug: 'televiseurs',
      action: 'manual-updated',
      source: 'sidebar',
      filtersCount: 2,
      filterFields: ['price.minPrice.price', 'brand', 'brand'],
      subsetIds: ['screen_large', 'price_lower_500'],
    })

    expect(lastProps()).toEqual({
      categoryId: 'tv',
      categorySlug: 'televiseurs',
      action: 'manual-updated',
      source: 'sidebar',
      filtersCount: 2,
      filterFields: 'brand,price.minPrice.price',
      subsetIds: 'price_lower_500,screen_large',
    })
  })

  it('n’envoie rien pour une liste vide', () => {
    useAnalytics().trackFilterChange({
      action: 'cleared',
      source: 'toolbar',
      filterFields: [],
      subsetIds: [],
    })

    expect(lastProps()).toEqual({ action: 'cleared', source: 'toolbar' })
  })

  it('joint aussi les options de tri, sans dépasser la limite de Plausible', () => {
    const advancedOptions = Array.from(
      { length: 100 },
      (_, index) => `attributes.indexed.ATTRIBUTE_${100 + index}.numericValue`
    )
    useAnalytics().trackSortUsage({
      action: 'exposed',
      primaryOptions: ['scores.ECOSCORE.value', 'price.minPrice.price'],
      advancedOptions,
    })

    const props = lastProps()
    expect(props.primaryOptions).toBe(
      'price.minPrice.price,scores.ECOSCORE.value'
    )
    const sent = props.advancedOptions as string
    expect(sent.length).toBeLessThanOrEqual(2000)
    // Whole names only.
    expect(advancedOptions).toEqual(expect.arrayContaining(sent.split(',')))
  })
})
