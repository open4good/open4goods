import {
  mockNuxtImport,
  mountSuspended,
  registerEndpoint,
} from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { BrandDto } from '~~/shared/api-client'

// Brand page of GOU-3433 lot 1 (GOU-3475): hidden behind brandPagesEnabled,
// noindex, one block per vertical with the score or "Données insuffisantes".
const brandFetch = vi.hoisted(() => vi.fn())

mockNuxtImport('useRoute', () => () => ({
  params: { slug: 'samsung' },
  path: '/marques/samsung',
}))

registerEndpoint('/api/brands/samsung', () => brandFetch())

const SAMSUNG: BrandDto = {
  slug: 'samsung',
  name: 'SAMSUNG',
  verticals: [
    {
      verticalId: 'tv',
      verticalName: 'Téléviseurs',
      verticalHomeUrl: 'televiseurs',
      manufacturer: {
        companyId: 'samsung-electronics',
        name: 'Samsung Electronics',
      },
      group: { companyId: 'samsung-group', name: 'Samsung Group' },
      productCount: 412,
      brandValues: ['SAMSUNG', 'Samsung'],
      score: {
        average: 12.37,
        productCount: 412,
        rank: 3,
        rankedBrandCount: 17,
      },
      verticalAverage: 11.84,
      minRatedProducts: 5,
    },
    {
      verticalId: 'wine-cooler',
      verticalName: 'Caves à vin',
      verticalHomeUrl: 'caves-a-vin',
      manufacturer: {
        companyId: 'samsung-electronics',
        name: 'Samsung Electronics',
      },
      group: null as unknown as undefined,
      productCount: 3,
      score: undefined,
      verticalAverage: 9.5,
      minRatedProducts: 5,
    },
  ],
}

const mountBrandPage = async () => {
  const component = (await import('./[slug].vue')).default
  return mountSuspended(component)
}

describe('/marques/[slug] page', () => {
  beforeEach(() => {
    useRuntimeConfig().public.brandPagesEnabled = true
    brandFetch.mockReset()
    brandFetch.mockReturnValue(SAMSUNG)
  })
  afterEach(async () => {
    useRuntimeConfig().public.brandPagesEnabled = false
    clearNuxtData()
    await clearError()
  })

  it('answers 404 without calling the API while the flag is off', async () => {
    useRuntimeConfig().public.brandPagesEnabled = false

    // The fatal error becomes the app error: Nuxt renders its 404 page.
    const wrapper = await mountBrandPage()

    expect(useError().value).toMatchObject({ statusCode: 404 })
    expect(wrapper.find('h1').exists()).toBe(false)
    expect(brandFetch).not.toHaveBeenCalled()
  })

  const brandFilterOf = async (href: string | undefined) => {
    const { deserializeCategoryHashState } =
      await import('~/utils/_category-filter-state')
    return deserializeCategoryHashState(href!.split('#')[1])?.filters
  }

  it('renders one block per vertical, with score, rank and links', async () => {
    const wrapper = await mountBrandPage()

    expect(wrapper.get('h1').text()).toBe('SAMSUNG')
    const blocks = wrapper.findAll('[data-test="brand-vertical"]')
    expect(blocks).toHaveLength(2)

    const tv = blocks[0]!
    expect(tv.get('h2').text()).toBe('Téléviseurs')
    expect(tv.get('[data-test="brand-manufacturer"]').text()).toBe(
      'Samsung Electronics'
    )
    expect(tv.get('[data-test="brand-group"]').text()).toBe('Samsung Group')
    expect(tv.get('[data-test="brand-score"]').text()).toContain('12,4')
    expect(tv.get('[data-test="brand-rank"]').text()).toBe('3e sur 17')
    expect(tv.get('[data-test="brand-vertical-average"]').text()).toBe(
      '11,8/20'
    )
    expect(tv.get('[data-test="brand-product-count"]').text()).toBe('412')
    expect(tv.get('[data-test="brand-method-link"]').attributes('href')).toBe(
      '/impact-score'
    )

    const productsHref = tv
      .get('[data-test="brand-products-link"]')
      .attributes('href')
    expect(productsHref).toMatch(/^\/televiseurs#state-/)
    // Every raw BRAND value merged into the brand, so that the category lists its 412 products (GOU-3501).
    expect(await brandFilterOf(productsHref)).toEqual({
      filters: [
        {
          field: 'attributes.referentielAttributes.BRAND',
          operator: 'term',
          terms: ['SAMSUNG', 'Samsung'],
        },
      ],
    })
  })

  it('falls back on the canonical name when the brand values are missing', async () => {
    const wrapper = await mountBrandPage()
    const wineCooler = wrapper.findAll('[data-test="brand-vertical"]')[1]!

    const productsHref = wineCooler
      .get('[data-test="brand-products-link"]')
      .attributes('href')
    expect(productsHref).toMatch(/^\/caves-a-vin#state-/)
    expect(await brandFilterOf(productsHref)).toEqual({
      filters: [
        {
          field: 'attributes.referentielAttributes.BRAND',
          operator: 'term',
          terms: ['SAMSUNG'],
        },
      ],
    })
  })

  it('shows "Données insuffisantes" without value or rank under the threshold', async () => {
    const wrapper = await mountBrandPage()
    const wineCooler = wrapper.findAll('[data-test="brand-vertical"]')[1]!

    const score = wineCooler.get('[data-test="brand-score"]').text()
    expect(score).toContain('Données insuffisantes')
    expect(score).toContain('au moins 5 produits notés')
    expect(wineCooler.find('[data-test="brand-rank"]').exists()).toBe(false)
    expect(wineCooler.find('[data-test="brand-group"]').exists()).toBe(false)
    expect(wineCooler.find('.impact-score-badge').exists()).toBe(false)
    expect(wineCooler.get('[data-test="brand-product-count"]').text()).toBe('3')
    expect(
      wineCooler.get('[data-test="brand-products-link"]').text()
    ).toContain('Voir les 3 produits SAMSUNG')
  })

  it('is noindex, with an i18n title and a single h1 before the h2', async () => {
    const wrapper = await mountBrandPage()

    const headings = wrapper
      .findAll('h1, h2')
      .map(heading => heading.element.tagName)
    expect(headings[0]).toBe('H1')
    expect(headings.filter(tag => tag === 'H1')).toHaveLength(1)

    const tags = await injectHead().resolveTags()
    expect(tags.find(tag => tag.tag === 'title')?.textContent).toBe(
      'SAMSUNG : score environnemental par catégorie'
    )
    expect(
      tags.find(tag => tag.tag === 'meta' && tag.props.name === 'robots')?.props
        .content
    ).toContain('noindex')
  })
})

describe('/marques/[slug] page, unknown brand', () => {
  afterEach(async () => {
    useRuntimeConfig().public.brandPagesEnabled = false
    clearNuxtData()
    await clearError()
  })

  it('answers 404 when front-api does not know the brand', async () => {
    useRuntimeConfig().public.brandPagesEnabled = true
    brandFetch.mockImplementation(() => {
      throw createError({ statusCode: 404, statusMessage: 'Not Found' })
    })

    const wrapper = await mountBrandPage()

    expect(useError().value).toMatchObject({ statusCode: 404 })
    expect(wrapper.find('h1').exists()).toBe(false)
  })
})
