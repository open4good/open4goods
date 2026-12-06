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

// Lot 2 (GOU-3733): commitments and recalls, apart from the score blocks.
// Dates come as ISO strings, as $fetch hands them over.
const SAMSUNG_WITH_INFO = {
  ...SAMSUNG,
  commitments: [
    {
      companyId: 'samsung-electronics',
      companyName: 'Samsung Electronics',
      type: 'sbti_validated',
      value: true,
      url: 'https://sciencebasedtargets.org/target-dashboard',
      retrievedAt: '2026-11-20',
    },
    {
      companyId: 'samsung-electronics',
      companyName: 'Samsung Electronics',
      type: 'cdp_score',
      value: true,
      detail: 'A-',
      url: 'https://www.cdp.net/en/responses',
      retrievedAt: '2026-11-21',
    },
    {
      companyId: 'samsung-group',
      companyName: 'Samsung Group',
      type: 'bcorp',
      value: false,
      url: 'https://www.bcorporation.net/en-us/find-a-b-corp/',
      retrievedAt: null,
    },
    {
      companyId: 'samsung-group',
      companyName: 'Samsung Group',
      type: 'future_label',
      value: true,
      url: 'https://example.org/unknown',
    },
  ],
  recalls: [
    {
      source: 'RAPPELCONSO',
      reference: '2026-11-0042',
      date: '2026-11-03',
      productLabel: 'Lave-linge WW90',
      url: 'https://rappel.conso.gouv.fr/fiche-rappel/42/Interne',
    },
    {
      source: 'SAFETY_GATE',
      reference: 'A12/00123/26',
      date: '2026-09-15T00:00:00Z',
      productLabel: 'Chargeur EP-TA800',
      url: 'https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/123',
    },
  ],
  recallCount: 7,
} as unknown as BrandDto

describe('/marques/[slug] page, commitments and recalls', () => {
  beforeEach(() => {
    useRuntimeConfig().public.brandPagesEnabled = true
    brandFetch.mockReset()
  })
  afterEach(async () => {
    useRuntimeConfig().public.brandPagesEnabled = false
    clearNuxtData()
    await clearError()
  })

  it('renders sourced commitments per company, below the score blocks', async () => {
    brandFetch.mockReturnValue(SAMSUNG_WITH_INFO)
    const wrapper = await mountBrandPage()

    const section = wrapper.get('[data-test="brand-commitments"]')
    expect(section.get('h2').text()).toBe('Engagements déclarés')
    expect(
      section.get('[data-test="brand-commitments-notice"]').text()
    ).toContain("ne modifient ni l'ImpactScore ni le score de la marque")
    // Below the score blocks, never inside one.
    const html = wrapper.html()
    expect(html.indexOf('data-test="brand-commitments"')).toBeGreaterThan(
      html.lastIndexOf('data-test="brand-vertical"')
    )
    for (const block of wrapper.findAll('[data-test="brand-vertical"]')) {
      expect(block.find('[data-test="brand-commitment"]').exists()).toBe(false)
      expect(block.find('[data-test="brand-recall"]').exists()).toBe(false)
    }

    const companies = section.findAll('[data-test="brand-commitment-company"]')
    expect(companies.map(company => company.get('h3').text())).toEqual([
      'Samsung Electronics',
      'Samsung Group',
    ])

    // The unknown type shows nothing.
    const commitments = section.findAll('[data-test="brand-commitment"]')
    expect(commitments).toHaveLength(3)
    expect(section.text()).not.toContain('future_label')
    expect(html).not.toContain('https://example.org/unknown')

    const [sbti, cdp, bcorp] = commitments
    expect(sbti!.text()).toContain('Objectifs climat validés par la SBTi')
    expect(sbti!.get('[data-test="brand-commitment-value"]').text()).toBe('Oui')
    expect(sbti!.get('[data-test="brand-commitment-date"]').text()).toBe(
      '20 novembre 2026'
    )
    expect(
      sbti!.get('[data-test="brand-commitment-date"]').attributes('datetime')
    ).toBe('2026-11-20')
    expect(cdp!.get('[data-test="brand-commitment-detail"]').text()).toBe(
      'Note publiée : A-'
    )
    expect(bcorp!.get('[data-test="brand-commitment-value"]').text()).toBe(
      'Non'
    )
    expect(bcorp!.find('[data-test="brand-commitment-date"]').exists()).toBe(
      false
    )

    const sources = commitments.map(commitment =>
      commitment.get('[data-test="brand-commitment-source"]')
    )
    expect(sources.map(link => link.attributes('href'))).toEqual([
      'https://sciencebasedtargets.org/target-dashboard',
      'https://www.cdp.net/en/responses',
      'https://www.bcorporation.net/en-us/find-a-b-corp/',
    ])
    for (const link of sources) {
      expect(link.attributes('rel')).toContain('noopener')
      expect(link.attributes('target')).toBe('_blank')
      expect(link.text()).toMatch(/^Voir la source \(.+\)$/)
    }
  })

  it('renders dated recalls with their official page and the total', async () => {
    brandFetch.mockReturnValue(SAMSUNG_WITH_INFO)
    const wrapper = await mountBrandPage()

    const section = wrapper.get('[data-test="brand-recalls"]')
    expect(section.get('h2').text()).toBe('Rappels de produits')
    expect(section.get('[data-test="brand-recalls-notice"]').text()).toContain(
      "ne modifient ni l'ImpactScore ni le score de la marque"
    )
    expect(section.get('[data-test="brand-recalls-total"]').text()).toBe(
      'Les 2 rappels les plus récents sur 7.'
    )
    // No score look: no chip, no icon, no impact score badge.
    expect(section.find('.v-chip').exists()).toBe(false)
    expect(section.find('.v-icon').exists()).toBe(false)
    expect(section.find('.impact-score-badge').exists()).toBe(false)

    const recalls = section.findAll('[data-test="brand-recall"]')
    expect(recalls).toHaveLength(2)
    expect(
      recalls.map(recall => [
        recall.get('[data-test="brand-recall-date"]').text(),
        recall.get('[data-test="brand-recall-product"]').text(),
      ])
    ).toEqual([
      ['3 novembre 2026', 'Lave-linge WW90'],
      ['15 septembre 2026', 'Chargeur EP-TA800'],
    ])
    expect(recalls[0]!.text()).toContain('Source : RappelConso')
    expect(recalls[1]!.text()).toContain('Source : Safety Gate')

    const links = recalls.map(recall =>
      recall.get('[data-test="brand-recall-link"]')
    )
    expect(links.map(link => link.attributes('href'))).toEqual([
      'https://rappel.conso.gouv.fr/fiche-rappel/42/Interne',
      'https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/123',
    ])
    expect(links.map(link => link.text())).toEqual([
      'Voir la fiche officielle RappelConso',
      'Voir la fiche officielle Safety Gate',
    ])
    for (const link of links) {
      expect(link.attributes('rel')).toContain('noopener')
    }
  })

  it('hides the total when every recall is listed', async () => {
    brandFetch.mockReturnValue({ ...SAMSUNG_WITH_INFO, recallCount: 2 })
    const wrapper = await mountBrandPage()

    expect(wrapper.findAll('[data-test="brand-recall"]')).toHaveLength(2)
    expect(wrapper.find('[data-test="brand-recalls-total"]').exists()).toBe(
      false
    )
  })

  it('shows neither a commitment nor a recall whose link is not http(s)', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG_WITH_INFO,
      commitments: [
        ...SAMSUNG_WITH_INFO.commitments!,
        {
          companyId: 'samsung-group',
          companyName: 'Samsung Group',
          type: 'csrd_report',
          value: true,
          url: 'javascript:alert(1)',
        },
      ],
      recalls: [
        ...SAMSUNG_WITH_INFO.recalls!,
        {
          source: 'RAPPELCONSO',
          reference: '2026-08-0007',
          date: '2026-08-01',
          productLabel: 'Four piégé',
          url: ' javascript:alert(1)',
        },
        {
          source: 'SAFETY_GATE',
          reference: 'A12/00999/26',
          date: '2026-07-01',
          productLabel: 'Aspirateur data',
          url: 'data:text/html,<script>alert(1)</script>',
        },
      ],
    })
    const wrapper = await mountBrandPage()

    const html = wrapper.html()
    expect(html).not.toContain('javascript:')
    expect(html).not.toContain('data:text/html')
    expect(wrapper.findAll('[data-test="brand-commitment"]')).toHaveLength(3)
    expect(wrapper.text()).not.toContain('Rapport de durabilité')
    expect(wrapper.findAll('[data-test="brand-recall"]')).toHaveLength(2)
    expect(wrapper.text()).not.toContain('Four piégé')
    expect(wrapper.text()).not.toContain('Aspirateur data')
  })

  it('words the total in the singular when one recall is shown', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG_WITH_INFO,
      recalls: [SAMSUNG_WITH_INFO.recalls![0]],
    })
    const wrapper = await mountBrandPage()

    expect(wrapper.get('[data-test="brand-recalls-total"]').text()).toBe(
      'Le rappel le plus récent sur 7.'
    )
  })

  it('renders neither block when the lists are empty or missing', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG,
      commitments: [],
      recalls: [],
      recallCount: 0,
    })
    const empty = await mountBrandPage()
    expect(empty.find('[data-test="brand-commitments"]').exists()).toBe(false)
    expect(empty.find('[data-test="brand-recalls"]').exists()).toBe(false)
    expect(empty.text()).not.toContain('Engagements déclarés')
    expect(empty.text()).not.toContain('Rappels de produits')
    expect(empty.findAll('[data-test="brand-vertical"]')).toHaveLength(2)

    clearNuxtData()
    brandFetch.mockReturnValue(SAMSUNG)
    const missing = await mountBrandPage()
    expect(missing.find('[data-test="brand-commitments"]').exists()).toBe(false)
    expect(missing.find('[data-test="brand-recalls"]').exists()).toBe(false)
  })

  it('renders no commitment block when every type is unknown', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG,
      commitments: [
        {
          companyName: 'Samsung Group',
          type: 'future_label',
          value: true,
          url: 'https://example.org/unknown',
        },
      ],
    })
    const wrapper = await mountBrandPage()

    expect(wrapper.find('[data-test="brand-commitments"]').exists()).toBe(false)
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
