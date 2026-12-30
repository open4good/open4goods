import {
  mockNuxtImport,
  mountSuspended,
  registerEndpoint,
} from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import type { BrandDto } from '~~/shared/api-client'
import { renderedHeadTags } from '~/tests/head-tags'

// Brand page of GOU-3433 lot 1 (GOU-3475): indexable
// since GOU-4662, one block per vertical with the score or "Données insuffisantes".
const brandFetch = vi.hoisted(() => vi.fn())
const routeMock = vi.hoisted(() => ({
  params: { slug: 'samsung' } as Record<string, string>,
  path: '/marques/samsung',
  query: {} as Record<string, string>,
}))
const navigateToMock = vi.hoisted(() => vi.fn())

mockNuxtImport('useRoute', () => () => routeMock)
mockNuxtImport('navigateTo', () => navigateToMock)

// front-api normalizes the slug since GOU-4747 and answers with the canonical one.
registerEndpoint('/api/brands/samsung', () => brandFetch())
registerEndpoint('/api/brands/SAMSUNG', () => brandFetch())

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
      topProducts: [
        {
          name: 'Samsung QE55S95D',
          fullSlug: '/televiseurs/8806095123456-samsung-qe55s95d',
          impactScore: 16.4,
        },
        {
          name: 'Samsung UE43DU7175',
          fullSlug: '/televiseurs/8806095654321-samsung-ue43du7175',
          impactScore: 14.05,
        },
      ],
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
    brandFetch.mockReset()
    navigateToMock.mockReset()
    brandFetch.mockReturnValue(SAMSUNG)
  })
  afterEach(async () => {
    clearNuxtData()
    await clearError()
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
    expect(tv.get('[data-test="brand-score"]').text()).toContain('12,37')
    expect(tv.get('[data-test="brand-rank"]').text()).toBe('3e sur 17')
    expect(tv.get('[data-test="brand-vertical-average"]').text()).toBe(
      '11,84/20'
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

  it('links the best rated product pages in plain HTML, no block without them', async () => {
    // GOU-5589: <a href> to the canonical product paths, in the front-api order.
    const wrapper = await mountBrandPage()
    const [tv, wineCooler] = wrapper.findAll('[data-test="brand-vertical"]')

    const block = tv!.get('[data-test="brand-top-products"]')
    expect(block.get('h3').text()).toBe('Les mieux classés')
    const links = block.findAll('[data-test="brand-top-product-link"]')
    expect(links.map(link => link.element.tagName)).toEqual(['A', 'A'])
    expect(links.map(link => link.attributes('href'))).toEqual([
      '/televiseurs/8806095123456-samsung-qe55s95d',
      '/televiseurs/8806095654321-samsung-ue43du7175',
    ])
    expect(links[0]!.text()).toBe('Samsung QE55S95D')
    // The score is read by its hidden label, not by "16,40/20".
    const item = block.get('li')
    expect(item.get('[aria-hidden="true"]').text()).toBe('16,40/20')
    expect(item.get('.d-sr-only').text()).toBe('Impact Score 16,40 sur 20')
    expect(item.find('[aria-label]').exists()).toBe(false)
    // The filtered category link stays.
    expect(
      tv!.get('[data-test="brand-products-link"]').attributes('href')
    ).toMatch(/^\/televiseurs#state-/)

    expect(wineCooler!.find('[data-test="brand-top-products"]').exists()).toBe(
      false
    )
    expect(wineCooler!.text()).not.toContain('Les mieux classés')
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

  it('is indexable, with an i18n title and a single h1 before the h2', async () => {
    const wrapper = await mountBrandPage()

    const headings = wrapper
      .findAll('h1, h2')
      .map(heading => heading.element.tagName)
    expect(headings[0]).toBe('H1')
    expect(headings.filter(tag => tag === 'H1')).toHaveLength(1)

    const tags = await renderedHeadTags()
    expect(tags.find(tag => tag.tag === 'title')?.textContent).toBe(
      'SAMSUNG : score environnemental par catégorie'
    )
    const robots = tags.find(
      tag => tag.tag === 'meta' && tag.props.name === 'robots'
    )?.props.content
    expect(robots ?? '').not.toContain('noindex')
    expect(robots ?? '').not.toContain('nofollow')
  })

  it('declares the canonical URL from the slug, without redirect', async () => {
    await mountBrandPage()

    expect(navigateToMock).not.toHaveBeenCalled()
    const tags = await renderedHeadTags()
    const canonicals = tags.filter(
      tag => tag.tag === 'link' && tag.props.rel === 'canonical'
    )
    expect(canonicals).toHaveLength(1)
    const href = new URL(String(canonicals[0]!.props.href))
    expect(href.pathname).toBe('/marques/samsung')
    expect(href.search).toBe('')
    expect(
      tags.find(tag => tag.tag === 'meta' && tag.props.property === 'og:url')
        ?.props.content
    ).toBe(href.toString())
  })

  it('redirects (301) a slug in another case to the canonical slug, query kept', async () => {
    // GOU-4747: /marques/SAMSUNG?ref=x, front-api answers with slug "samsung".
    routeMock.params = { slug: 'SAMSUNG' }
    routeMock.path = '/marques/SAMSUNG'
    routeMock.query = { ref: 'x' }
    try {
      await mountBrandPage()

      expect(navigateToMock).toHaveBeenCalledWith(
        { path: '/marques/samsung', query: { ref: 'x' } },
        { redirectCode: 301, replace: true }
      )
    } finally {
      routeMock.params = { slug: 'samsung' }
      routeMock.path = '/marques/samsung'
      routeMock.query = {}
    }
  })

  it('renders a Brand JSON-LD limited to the name and the canonical URL', async () => {
    await mountBrandPage()

    const tags = await renderedHeadTags()
    const brand = tags
      .filter(
        tag => tag.tag === 'script' && tag.props.type === 'application/ld+json'
      )
      .map(tag => JSON.parse(String(tag.innerHTML)) as Record<string, unknown>)
      .find(jsonLd => jsonLd['@type'] === 'Brand')
    const canonical = tags.find(
      tag => tag.tag === 'link' && tag.props.rel === 'canonical'
    )?.props.href

    expect(brand).toEqual({
      '@context': 'https://schema.org',
      '@type': 'Brand',
      name: 'SAMSUNG',
      url: canonical,
    })
    expect(new URL(String(canonical)).pathname).toBe('/marques/samsung')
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
    brandFetch.mockReset()
    navigateToMock.mockReset()
  })
  afterEach(async () => {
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

// "Dans la presse" (GOU-4475): press articles reviewed by Nudger, apart from the
// score, the commitments and the recalls. seenAt comes as an ISO instant string,
// as $fetch hands it over.
const SAMSUNG_WITH_NEWS = {
  ...SAMSUNG_WITH_INFO,
  news: [
    {
      title: 'Article de test numéro un sur la marque',
      url: 'https://www.journal-exemple.fr/economie/article/2026/12/10/samsung.html',
      domain: 'journal-exemple.fr',
      seenAt: '2026-12-10T08:15:00.000Z',
    },
    {
      title: 'Article de test numéro deux sur la marque',
      url: 'https://www.quotidien-exemple.fr/economie/samsung-reparation',
      domain: 'quotidien-exemple.fr',
      seenAt: '2026-11-02T09:00:00.000Z',
    },
  ],
} as unknown as BrandDto

describe('/marques/[slug] page, in the press', () => {
  beforeEach(() => {
    brandFetch.mockReset()
    navigateToMock.mockReset()
  })
  afterEach(async () => {
    clearNuxtData()
    await clearError()
  })

  it('renders the press articles after the recalls, apart from the score blocks', async () => {
    brandFetch.mockReturnValue(SAMSUNG_WITH_NEWS)
    const wrapper = await mountBrandPage()

    const section = wrapper.get('[data-test="brand-news"]')
    expect(section.get('h2').text()).toBe('Dans la presse')
    const articles = section.findAll('[data-test="brand-news-article"]')
    expect(
      articles.map(article => [
        article.get('[data-test="brand-news-link"]').text(),
        article.get('[data-test="brand-news-domain"]').text(),
        article.get('[data-test="brand-news-date"]').text(),
      ])
    ).toEqual([
      [
        'Article de test numéro un sur la marque',
        'journal-exemple.fr',
        '10 déc. 2026',
      ],
      [
        'Article de test numéro deux sur la marque',
        'quotidien-exemple.fr',
        '2 nov. 2026',
      ],
    ])
    expect(section.get('[data-test="brand-news-notice"]').text()).toContain(
      'Ce ne sont ni des controverses ni des faits vérifiés.'
    )

    // Last block, after the recalls; never inside a score, commitment or recall block.
    const html = wrapper.html()
    expect(html.indexOf('data-test="brand-news"')).toBeGreaterThan(
      html.indexOf('data-test="brand-recalls"')
    )
    for (const selector of [
      '[data-test="brand-vertical"]',
      '[data-test="brand-commitments"]',
      '[data-test="brand-recalls"]',
    ]) {
      for (const block of wrapper.findAll(selector)) {
        expect(block.find('[data-test="brand-news-article"]').exists()).toBe(
          false
        )
      }
    }
  })

  it('renders no press section when the list is empty or missing', async () => {
    brandFetch.mockReturnValue({ ...SAMSUNG_WITH_INFO, news: [] })
    const empty = await mountBrandPage()
    expect(empty.find('[data-test="brand-news"]').exists()).toBe(false)
    expect(empty.text()).not.toContain('Dans la presse')
    expect(empty.find('[data-test="brand-recalls"]').exists()).toBe(true)
    expect(empty.findAll('[data-test="brand-vertical"]')).toHaveLength(2)

    clearNuxtData()
    brandFetch.mockReturnValue(SAMSUNG_WITH_INFO)
    const missing = await mountBrandPage()
    expect(missing.find('[data-test="brand-news"]').exists()).toBe(false)
    expect(missing.find('[data-test="brand-recalls"]').exists()).toBe(true)
  })

  it('leaves the recalls section unchanged', async () => {
    brandFetch.mockReturnValue(SAMSUNG_WITH_INFO)
    const withoutNews = await mountBrandPage()
    const recallsWithoutNews = withoutNews
      .get('[data-test="brand-recalls"]')
      .html()

    clearNuxtData()
    brandFetch.mockReturnValue(SAMSUNG_WITH_NEWS)
    const withNews = await mountBrandPage()

    expect(withNews.find('[data-test="brand-news"]').exists()).toBe(true)
    expect(withNews.get('[data-test="brand-recalls"]').html()).toBe(
      recallsWithoutNews
    )
    expect(withNews.findAll('[data-test="brand-recall"]')).toHaveLength(2)
  })
})

// Baromètre SAV Fnac Darty (GOU-4001): one entry per edition and family, most
// recent edition first, apart from the score blocks. Dates as ISO strings.
const BAROMETER_2026 = {
  edition: '2026',
  editionNumber: 9,
  publishedAt: '2026-10-08',
}

const SAMSUNG_WITH_BAROMETER = {
  ...SAMSUNG_WITH_INFO,
  serviceBarometer: [
    {
      ...BAROMETER_2026,
      family: 'lave-linge-hublot',
      verticalIds: ['washing-machine'],
      reliability: 160,
      repairability: 142,
      durability: 151,
      url: 'https://www.darty.com/barometre-sav/lave-linge-hublot',
      retrievedAt: '2026-12-09',
    },
    {
      ...BAROMETER_2026,
      family: 'televiseur',
      verticalIds: ['tv'],
      reliability: 155,
      repairability: null,
      durability: 120,
      url: 'https://www.darty.com/barometre-sav/televiseur',
      retrievedAt: '2026-12-09',
    },
    {
      edition: '2025',
      editionNumber: 8,
      publishedAt: '2025-10-09',
      family: 'lave-linge-hublot',
      verticalIds: ['washing-machine'],
      reliability: 150,
      repairability: 130,
      durability: 140,
      url: 'https://www.darty.com/barometre-sav/2025/lave-linge-hublot',
      retrievedAt: null,
    },
  ],
  barometerPublisherBrand: false,
} as unknown as BrandDto

describe('/marques/[slug] page, Baromètre SAV Fnac Darty', () => {
  beforeEach(() => {
    brandFetch.mockReset()
    navigateToMock.mockReset()
  })
  afterEach(async () => {
    clearNuxtData()
    await clearError()
  })

  it('renders the notes of two families, by edition, below the score blocks', async () => {
    brandFetch.mockReturnValue(SAMSUNG_WITH_BAROMETER)
    const wrapper = await mountBrandPage()

    const section = wrapper.get('[data-test="brand-barometer"]')
    expect(section.get('h2').text()).toBe('Baromètre SAV Fnac Darty')
    expect(
      section.get('[data-test="brand-barometer-notice"]').text()
    ).toContain("ne modifient ni l'ImpactScore ni le score de la marque")
    expect(
      section.find('[data-test="brand-barometer-publisher"]').exists()
    ).toBe(false)

    // Below the score blocks, never inside one, before the other information blocks.
    const html = wrapper.html()
    const position = html.indexOf('data-test="brand-barometer"')
    expect(position).toBeGreaterThan(
      html.lastIndexOf('data-test="brand-vertical"')
    )
    expect(position).toBeLessThan(html.indexOf('data-test="brand-commitments"'))
    for (const block of wrapper.findAll('[data-test="brand-vertical"]')) {
      expect(block.find('[data-test="brand-barometer-family"]').exists()).toBe(
        false
      )
    }
    // No Nudger score look on these notes.
    expect(section.find('.impact-score-badge').exists()).toBe(false)
    expect(section.find('.v-chip').exists()).toBe(false)
    expect(section.find('.v-icon').exists()).toBe(false)

    const editions = section.findAll('[data-test="brand-barometer-edition"]')
    expect(
      editions.map(edition =>
        edition.get('[data-test="brand-barometer-edition-label"]').text()
      )
    ).toEqual(['9ᵉ édition, 2026', '8ᵉ édition, 2025'])
    const published = editions[0]!.get(
      '[data-test="brand-barometer-published-at"]'
    )
    expect(published.text()).toBe('8 octobre 2026')
    expect(published.attributes('datetime')).toBe('2026-10-08')

    const families = editions[0]!.findAll(
      '[data-test="brand-barometer-family"]'
    )
    expect(
      families.map(family =>
        family.get('[data-test="brand-barometer-family-name"]').text()
      )
    ).toEqual(['Lave-linge hublot', 'Téléviseur'])

    const notesOf = (index: number) =>
      ['reliability', 'repairability', 'durability'].map(key => {
        const note = families[index]!.get(
          `[data-test="brand-barometer-${key}"]`
        )
        return `${note.get('dt').text()} ${note.get('dd').text()}`
      })
    expect(notesOf(0)).toEqual([
      'Fiabilité : 160/200',
      'Réparabilité : 142/200',
      'Durabilité : 151/200',
    ])
    // A note the barometer does not publish stays absent, never 0.
    expect(notesOf(1)).toEqual([
      'Fiabilité : 155/200',
      'Réparabilité : non publiée',
      'Durabilité : 120/200',
    ])
    expect(
      families[0]!.get('[data-test="brand-barometer-retrieved-at"]').text()
    ).toBe('9 décembre 2026')

    // One source link per family, external and explicit.
    const links = section.findAll('[data-test="brand-barometer-source"]')
    expect(links.map(link => link.attributes('href'))).toEqual([
      'https://www.darty.com/barometre-sav/lave-linge-hublot',
      'https://www.darty.com/barometre-sav/televiseur',
      'https://www.darty.com/barometre-sav/2025/lave-linge-hublot',
    ])
    for (const link of links) {
      expect(link.attributes('rel')).toContain('noopener')
      expect(link.attributes('target')).toBe('_blank')
      expect(link.text()).toMatch(/^Voir la source Fnac Darty \(.+\)$/)
    }
    expect(
      editions[1]!.find('[data-test="brand-barometer-retrieved-at"]').exists()
    ).toBe(false)
  })

  it('mentions a brand of the distributor that publishes the barometer', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG_WITH_BAROMETER,
      name: 'PROLINE',
      barometerPublisherBrand: true,
    })
    const wrapper = await mountBrandPage()

    expect(wrapper.get('[data-test="brand-barometer-publisher"]').text()).toBe(
      'PROLINE est une marque du distributeur qui publie le baromètre.'
    )
  })

  it('renders no block without barometer notes', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG,
      serviceBarometer: [],
      barometerPublisherBrand: true,
    })
    const empty = await mountBrandPage()
    expect(empty.find('[data-test="brand-barometer"]').exists()).toBe(false)
    expect(empty.text()).not.toContain('Baromètre SAV')
    expect(empty.findAll('[data-test="brand-vertical"]')).toHaveLength(2)

    clearNuxtData()
    brandFetch.mockReturnValue(SAMSUNG)
    const missing = await mountBrandPage()
    expect(missing.find('[data-test="brand-barometer"]').exists()).toBe(false)
  })

  it('drops an entry without http(s) source or note, and labels any family and edition', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG,
      serviceBarometer: [
        {
          edition: '2026',
          editionNumber: null,
          publishedAt: null,
          family: 'seche-linge-pompe-a-chaleur',
          reliability: 170,
          url: 'https://www.darty.com/barometre-sav/seche-linge',
        },
        {
          edition: '2026',
          family: 'four-encastrable',
          reliability: 140,
          url: 'javascript:alert(1)',
        },
        {
          edition: '2026',
          family: 'cave-a-vin',
          reliability: null,
          repairability: null,
          durability: null,
          url: 'https://www.darty.com/barometre-sav/cave-a-vin',
        },
        {
          edition: '2018',
          editionNumber: 1,
          family: 'smartphone',
          durability: 90,
          url: 'https://www.darty.com/barometre-sav/2018/smartphone',
        },
      ],
    })
    const wrapper = await mountBrandPage()

    expect(wrapper.html()).not.toContain('javascript:')
    expect(wrapper.text()).not.toContain('Four encastrable')
    expect(wrapper.text()).not.toContain('Cave à vin')
    expect(
      wrapper
        .findAll('[data-test="brand-barometer-edition-label"]')
        .map(label => label.text())
    ).toEqual(['Édition 2026', '1ʳᵉ édition, 2018'])
    expect(
      wrapper
        .findAll('[data-test="brand-barometer-family-name"]')
        .map(name => name.text())
    ).toEqual(['Seche linge pompe a chaleur', 'Smartphone'])
    expect(
      wrapper.find('[data-test="brand-barometer-published-at"]').exists()
    ).toBe(false)
  })
})

describe('/marques/[slug] page, unknown brand', () => {
  afterEach(async () => {
    clearNuxtData()
    await clearError()
  })

  it('answers 404 when front-api does not know the brand', async () => {
    brandFetch.mockImplementation(() => {
      throw createError({ statusCode: 404, statusMessage: 'Not Found' })
    })

    const wrapper = await mountBrandPage()

    expect(useError().value).toMatchObject({ statusCode: 404 })
    expect(wrapper.find('h1').exists()).toBe(false)
  })

  it('answers 404 without redirect for an unknown brand in another case', async () => {
    routeMock.params = { slug: 'SAMSUNG' }
    routeMock.path = '/marques/SAMSUNG'
    navigateToMock.mockReset()
    brandFetch.mockImplementation(() => {
      throw createError({ statusCode: 404, statusMessage: 'Not Found' })
    })
    try {
      const wrapper = await mountBrandPage()

      expect(useError().value).toMatchObject({ statusCode: 404 })
      expect(wrapper.find('h1').exists()).toBe(false)
      expect(navigateToMock).not.toHaveBeenCalled()
    } finally {
      routeMock.params = { slug: 'samsung' }
      routeMock.path = '/marques/samsung'
    }
  })
})

// Lot 3 (GOU-4413): manufacturing sites per vertical, apart from the score.
// retrievedAt comes as an ISO string, as $fetch hands it over.
const SAMSUNG_WITH_SITES = {
  ...SAMSUNG,
  verticals: [
    {
      ...SAMSUNG.verticals![0]!,
      manufacturing: [
        {
          country: 'kr',
          city: 'Suwon',
          type: 'factory',
          confidence: 'group_factory',
          sources: [
            {
              label: 'Samsung Sustainability Report 2026',
              url: 'https://www.samsung.com/global/sustainability/report',
              license: 'CC BY 4.0',
              licenseUrl: 'https://creativecommons.org/licenses/by/4.0/',
              retrievedAt: '2026-12-10',
            },
            {
              label: 'Sans licence',
              url: 'https://example.org/no-license',
            },
          ],
        },
        {
          country: 'HU',
          city: 'Jászfényszaru',
          type: 'unknown',
          confidence: 'merchant_declared_country',
          sources: [
            {
              label: 'Fiche marchand',
              url: 'https://merchant.example/fiche',
              license: 'Licence Ouverte 2.0',
              licenseUrl: null,
              retrievedAt: null,
            },
          ],
        },
        {
          country: 'CN',
          confidence: 'group_factory',
          sources: [
            {
              label: 'Piégé',
              url: 'javascript:alert(1)',
              license: 'CC0',
            },
          ],
        },
      ],
    },
    { ...SAMSUNG.verticals![1]!, manufacturing: [] },
  ],
} as unknown as BrandDto

describe('/marques/[slug] page, manufacturing', () => {
  beforeEach(() => {
    brandFetch.mockReset()
    navigateToMock.mockReset()
    brandFetch.mockReturnValue(SAMSUNG_WITH_SITES)
  })
  afterEach(async () => {
    clearNuxtData()
    await clearError()
  })

  const manufacturingOf = async (index: number) => {
    const wrapper = await mountBrandPage()
    const block = wrapper.findAll('[data-test="brand-vertical"]')[index]!
    return {
      wrapper,
      block,
      section: block.get('[data-test="brand-manufacturing"]'),
    }
  }

  it('shows a group factory with its city, source, licence and date, apart from the score', async () => {
    const { block, section } = await manufacturingOf(0)

    expect(section.get('h3').text()).toBe('Fabrication')
    // After the score facts, never among them.
    expect(
      block
        .get('[data-test="brand-score"]')
        .find('[data-test="brand-manufacturing"]')
        .exists()
    ).toBe(false)
    const html = block.html()
    expect(html.indexOf('data-test="brand-manufacturing"')).toBeGreaterThan(
      html.indexOf('data-test="brand-score"')
    )

    const sites = section.findAll('[data-test="brand-manufacturing-site"]')
    // The site whose only source is not http(s) is left out.
    expect(sites).toHaveLength(2)
    expect(section.text()).not.toContain('Chine')
    expect(html).not.toContain('javascript:')

    const factory = sites[0]!
    expect(factory.get('[data-test="brand-manufacturing-place"]').text()).toBe(
      'Suwon, Corée du Sud'
    )
    expect(
      factory.get('[data-test="brand-manufacturing-confidence"]').text()
    ).toBe('Usine du groupe pour cette catégorie')

    // A source without licence is not shown.
    const sources = factory.findAll('[data-test="brand-manufacturing-source"]')
    expect(sources).toHaveLength(1)
    const source = sources[0]!
    const link = source.get('[data-test="brand-manufacturing-source-link"]')
    expect(link.text()).toBe('Samsung Sustainability Report 2026')
    expect(link.attributes('href')).toBe(
      'https://www.samsung.com/global/sustainability/report'
    )
    expect(link.attributes('rel')).toContain('noopener')
    const license = source.get('[data-test="brand-manufacturing-license"]')
    expect(license.element.tagName).toBe('A')
    expect(license.text()).toBe('CC BY 4.0')
    expect(license.attributes('href')).toBe(
      'https://creativecommons.org/licenses/by/4.0/'
    )
    expect(source.get('[data-test="brand-manufacturing-date"]').text()).toBe(
      '10 décembre 2026'
    )
    expect(source.text()).toMatch(/^Source : .+ · licence : .+ · relevé le .+$/)
  })

  it('shows a merchant-declared country without city, with an unlinked licence', async () => {
    const { section } = await manufacturingOf(0)
    const merchant = section.findAll(
      '[data-test="brand-manufacturing-site"]'
    )[1]!

    expect(merchant.get('[data-test="brand-manufacturing-place"]').text()).toBe(
      'Hongrie'
    )
    expect(merchant.text()).not.toContain('Jászfényszaru')
    expect(
      merchant.get('[data-test="brand-manufacturing-confidence"]').text()
    ).toBe('Pays déclaré par le marchand')
    const license = merchant.get('[data-test="brand-manufacturing-license"]')
    expect(license.element.tagName).toBe('SPAN')
    expect(license.text()).toBe('Licence Ouverte 2.0')
    expect(
      merchant
        .get('[data-test="brand-manufacturing-source-link"]')
        .attributes('href')
    ).toBe('https://merchant.example/fiche')
    expect(
      merchant.find('[data-test="brand-manufacturing-date"]').exists()
    ).toBe(false)
  })

  it('says "inconnu" as is for an empty list', async () => {
    const { section } = await manufacturingOf(1)

    expect(
      section.findAll('[data-test="brand-manufacturing-site"]')
    ).toHaveLength(0)
    expect(
      section.get('[data-test="brand-manufacturing-unknown"]').text()
    ).toBe('Lieu de fabrication : inconnu')
  })

  it('says "inconnu" when no site can be shown, and draws no map', async () => {
    brandFetch.mockReturnValue({
      ...SAMSUNG,
      verticals: [
        {
          ...SAMSUNG.verticals![0]!,
          manufacturing: [
            { country: 'KR', confidence: 'group_factory', sources: [] },
            {
              country: 'KR',
              confidence: 'unknown',
              sources: [
                { url: 'https://example.org', license: 'CC0', label: 'x' },
              ],
            },
          ],
        },
      ],
    })
    const { wrapper, section } = await manufacturingOf(0)

    expect(
      section.get('[data-test="brand-manufacturing-unknown"]').text()
    ).toBe('Lieu de fabrication : inconnu')
    expect(wrapper.find('iframe, canvas, svg.map').exists()).toBe(false)
  })
})

// Brand part of the ImpactScore (GOU-4409): one line per active brand criterion,
// linked to the category method, apart from the Baromètre SAV block.
const TV_BRAND_CRITERION = {
  criterion: 'BRAND_RELIABILITY',
  source: 'FNAC_DARTY_SERVICE_BAROMETER',
  edition: '2026',
  publishedAt: '2026-10-08',
  url: 'https://www.darty.com/barometre-sav',
  weight: 0.05,
}

// Brand part active in the TV category only, with the barometer notes given.
const withTvBrandPart = (overrides: Partial<BrandDto>) => ({
  ...SAMSUNG,
  verticals: [
    { ...SAMSUNG.verticals![0]!, brandCriteria: [TV_BRAND_CRITERION] },
    SAMSUNG.verticals![1]!,
  ],
  ...overrides,
})

// 2026 TV note of the brand, as front-api sends it (ISO dates).
const TV_NOTE_2026 = {
  ...BAROMETER_2026,
  family: 'televiseur',
  verticalIds: ['tv'],
  reliability: 155,
  repairability: null,
  durability: 120,
  url: 'https://www.darty.com/barometre-sav/televiseur',
  retrievedAt: '2026-12-09',
}

const NO_BRAND_PART_WEIGHT =
  'Le poids de la part marque va aux critères du produit.'

describe('/marques/[slug] page, brand part of the ImpactScore', () => {
  beforeEach(() => {
    brandFetch.mockReset()
    navigateToMock.mockReset()
  })
  afterEach(async () => {
    clearNuxtData()
    await clearError()
  })

  it('adds the brand part line to the category where the criterion is active', async () => {
    brandFetch.mockReturnValue(
      withTvBrandPart({
        serviceBarometer: [TV_NOTE_2026],
        barometerPublisherBrand: false,
      } as unknown as BrandDto)
    )
    const wrapper = await mountBrandPage()

    const [tv, wineCooler] = wrapper.findAll('[data-test="brand-vertical"]')
    const line = tv!.get('[data-test="brand-part"]')
    expect(line.text().replace(/\s/g, ' ')).toContain(
      "La note de ses produits comprend une part marque : la fiabilité de SAMSUNG publiée par le Baromètre SAV Fnac Darty (édition 2026) compte pour 5 % de la note d'un produit quand la marque y figure."
    )
    expect(tv!.get('[data-test="brand-part-link"]').attributes('href')).toBe(
      '/televiseurs/ecoscore#category-impact-brand-part'
    )
    // The brand score stays the mean ImpactScore: the method sentence no longer
    // says that no brand criterion enters it.
    expect(tv!.text()).not.toContain('Aucun critère propre à la marque')

    // Criterion inactive in the other category: nothing changes there.
    expect(wineCooler!.find('[data-test="brand-part"]').exists()).toBe(false)
    expect(wineCooler!.text()).toContain('Aucun critère propre à la marque')
  })

  // GOU-4469: Proline is a brand of Fnac Darty, the api never gives it a value.
  it('says that a brand of the distributor has no brand part', async () => {
    brandFetch.mockReturnValue(
      withTvBrandPart({
        slug: 'proline',
        name: 'PROLINE',
        serviceBarometer: [TV_NOTE_2026],
        barometerPublisherBrand: true,
      } as unknown as BrandDto)
    )
    const wrapper = await mountBrandPage()

    const tv = wrapper.findAll('[data-test="brand-vertical"]')[0]!
    const line = tv.get('[data-test="brand-part"]').text().replace(/\s/g, ' ')
    expect(line).toContain(
      'La note de ses produits ne comprend pas de part marque : PROLINE est une marque du distributeur qui publie le Baromètre SAV Fnac Darty (édition 2026).'
    )
    expect(line).toContain(NO_BRAND_PART_WEIGHT)
    expect(line).not.toContain('compte pour')
    expect(tv.get('[data-test="brand-part-link"]').attributes('href')).toBe(
      '/televiseurs/ecoscore#category-impact-brand-part'
    )
  })

  it('says that a brand without reliability note for the category has no brand part', async () => {
    const absentCases = [
      [],
      // Another edition, another vertical, or the reliability not published.
      [{ ...TV_NOTE_2026, edition: '2025' }],
      [{ ...TV_NOTE_2026, verticalIds: ['washing-machine'] }],
      [{ ...TV_NOTE_2026, reliability: null }],
    ]
    for (const serviceBarometer of absentCases) {
      clearNuxtData()
      brandFetch.mockReturnValue(
        withTvBrandPart({
          serviceBarometer,
          barometerPublisherBrand: false,
        } as unknown as BrandDto)
      )
      const wrapper = await mountBrandPage()

      const line = wrapper
        .findAll('[data-test="brand-vertical"]')[0]!
        .get('[data-test="brand-part"]')
        .text()
        .replace(/\s/g, ' ')
      expect(line).toContain(
        "La note de ses produits ne comprend pas de part marque : SAMSUNG n'a pas de note de fiabilité dans le Baromètre SAV Fnac Darty (édition 2026) pour cette catégorie."
      )
      expect(line).toContain(NO_BRAND_PART_WEIGHT)
      expect(line).not.toContain('compte pour')
      wrapper.unmount()
    }
  })

  it('keeps the sentence without edition, whatever the brand', async () => {
    brandFetch.mockReturnValue(
      withTvBrandPart({
        verticals: [
          {
            ...SAMSUNG.verticals![0]!,
            brandCriteria: [
              { ...TV_BRAND_CRITERION, edition: null, publishedAt: null },
            ],
          },
        ],
        serviceBarometer: [],
        barometerPublisherBrand: true,
      } as unknown as BrandDto)
    )
    const wrapper = await mountBrandPage()

    expect(
      wrapper.get('[data-test="brand-part"]').text().replace(/\s/g, ' ')
    ).toContain(
      "La part marque de l'ImpactScore est active dans cette catégorie, mais aucune édition en vigueur du Baromètre SAV Fnac Darty ne la couvre."
    )
  })

  it('shows no brand part line while no criterion is active', async () => {
    brandFetch.mockReturnValue(SAMSUNG)
    const wrapper = await mountBrandPage()

    expect(wrapper.find('[data-test="brand-part"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('part marque')
  })
})
