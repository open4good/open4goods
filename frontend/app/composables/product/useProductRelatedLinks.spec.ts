import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import type { ProductDto, VerticalConfigFullDto } from '~~/shared/api-client'
import {
  useProductRelatedLinks,
  type ProductRelatedLinks,
} from './useProductRelatedLinks'

const equals = (attribute: string, value: string) => ({
  field: `attributes.indexed.${attribute}.value`,
  operator: 'EQUALS' as const,
  value,
})

// front-api gives verticalHomeUrl without its leading slash.
const vertical: VerticalConfigFullDto = {
  id: 'tv',
  verticalHomeUrl: 'televiseurs',
  subCategories: [
    {
      slug: 'televiseur-120-hz',
      h1Title: 'Téléviseurs 120 Hz',
      activatedFilters: [equals('FREQUENCY_RATE', '120')],
    },
    {
      slug: 'televiseur-65-pouces',
      h1Title: 'Téléviseurs 65 pouces (165 cm)',
      activatedFilters: [equals('DIAGONALE_POUCES', '65')],
    },
  ],
}

const tv = (gtin: number, diagonal: string, frequency: string): ProductDto => ({
  gtin,
  attributes: {
    indexedAttributes: {
      DIAGONALE_POUCES: { value: diagonal, numericValue: Number(diagonal) },
      FREQUENCY_RATE: { value: frequency, numericValue: Number(frequency) },
    },
  },
})

type SearchBody = {
  filters?: { filters?: { field?: string; terms?: string[] }[] }
}

const search = vi.fn(
  async (
    _url: string,
    options: { body: SearchBody }
  ): Promise<{ products: { data: ProductDto[] } }> => {
    // As the index does: no product has a `gtin` field, `id` carries it.
    const onGtin = options.body.filters?.filters?.some(
      ({ field }) => field === 'gtin'
    )
    return {
      products: {
        data: onGtin ? [] : [{ gtin: 2, fullSlug: '/televiseurs/2-tv' }],
      },
    }
  }
)

const resolve = async (product: ProductDto) => {
  let links: { value: ProductRelatedLinks } | undefined
  await mountSuspended(
    defineComponent({
      async setup() {
        links = await useProductRelatedLinks(ref(product), ref(vertical))
        return () => h('div')
      },
    })
  )
  return links!.value
}

describe('useProductRelatedLinks', () => {
  let originalFetch: ReturnType<typeof useNuxtApp>['$fetch']

  beforeEach(() => {
    const nuxtApp = useNuxtApp()
    originalFetch = nuxtApp.$fetch
    search.mockClear()
    nuxtApp.$fetch = search as unknown as typeof nuxtApp.$fetch
  })
  afterEach(() => {
    useNuxtApp().$fetch = originalFetch
  })

  it('resolves the sub-category from the loaded attributes, with one search for its products (GOU-5106)', async () => {
    const links = await resolve(tv(6976454834765, '65', '120'))

    expect(links.subCategory).toEqual({
      title: 'Téléviseurs 65 pouces (165 cm)',
      href: '/televiseurs/televiseur-65-pouces',
    })
    expect(links.products.map(link => link.fullSlug)).toEqual([
      '/televiseurs/2-tv',
    ])
    expect(search).toHaveBeenCalledTimes(1)
    expect(search.mock.calls[0]?.[1].body.filters?.filters).toEqual([
      {
        field: 'attributes.indexed.DIAGONALE_POUCES.value',
        operator: 'term',
        terms: ['65'],
      },
    ])
  })

  it('has no sub-category when none matches', async () => {
    const links = await resolve(tv(11, '40', '60'))

    expect(links.subCategory).toBeNull()
    expect(links.products).toHaveLength(1)
    expect(search).toHaveBeenCalledTimes(1)
  })

  it('keeps the sub-category when the search of its products fails', async () => {
    const consoleError = vi.spyOn(console, 'error').mockReturnValue()
    search.mockRejectedValueOnce(new Error('front-api down'))

    const links = await resolve(tv(12, '65', '60'))

    expect(links.subCategory?.href).toBe('/televiseurs/televiseur-65-pouces')
    expect(links.products).toEqual([])
    consoleError.mockRestore()
  })
})
