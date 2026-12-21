import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { clearNuxtData, useNuxtApp, useRuntimeConfig } from '#imports'
import { describe, it, expect, vi } from 'vitest'
import SearchPage from './index.vue'
import SearchResultGroup from '~/components/search/SearchResultGroup.vue'

const product = (gtin: number, name: string) => ({
  gtin,
  names: { h1Title: name, pageTitle: name },
})

const NOT_RATED = [{ product: product(1, 'Téléviseur LG'), score: 1 }]

const respond = (
  accessories: unknown[],
  verticalGroups: unknown[] = [],
  missing: unknown[] = NOT_RATED
) => ({
  verticalGroups,
  missingVerticalResults: missing,
  missingVerticalPage: { totalElements: missing.length, totalPages: 1 },
  accessoryResults: accessories,
})

const WASHING_MACHINE = {
  id: 'washing-machine',
  verticalHomeTitle: 'Lave-linge',
  verticalHomeUrl: 'lave-linge',
}

interface MountOptions {
  /** Answer of the searches without a query (latest products), when the page lists them. */
  latest?: unknown[]
  stats?: object
  verticals?: object[]
  /** The searches answer 500. */
  failing?: boolean
}

const mountWith = async (
  query: string,
  accessories: unknown[],
  verticalGroups: unknown[] = [],
  missing: unknown[] = NOT_RATED,
  {
    latest,
    stats = {},
    verticals = [WASHING_MACHINE],
    failing = false,
  }: MountOptions = {}
) => {
  const calls: unknown[] = []
  registerEndpoint('/api/products/search', {
    method: 'POST',
    handler: async event => {
      const { createError, readBody } = await import('h3')
      const body = await readBody(event)
      calls.push(body)
      if (failing) {
        throw createError({ statusCode: 500 })
      }
      if (latest && !(body as { query?: string }).query) {
        return {
          products: {
            data: latest,
            page: { totalElements: latest.length, totalPages: 1 },
          },
        }
      }
      return respond(accessories, verticalGroups, missing)
    },
  })
  registerEndpoint('/api/stats/categories', () => stats)
  registerEndpoint('/api/categories', () => verticals)
  // The verticals are fetched once per key: a test that changes them must not read the previous ones.
  clearNuxtData(['search-verticals', 'search-verticals-v2'])
  const wrapper = await mountSuspended(SearchPage, {
    route: { path: '/rechercher', query: { q: query } },
    global: {
      stubs: {
        VNavigationDrawer: { template: '<div><slot /></div>' },
      },
    },
  })
  await new Promise(resolve => setTimeout(resolve, 50))
  return { wrapper, calls }
}

describe('search page', () => {
  it.each(['tv', 'lg'])(
    'lance la recherche pour « %s » (2 caractères)',
    async q => {
      const { wrapper, calls } = await mountWith(q, [])
      expect(calls.length).toBeGreaterThan(0)
      expect((calls[0] as { query: string }).query).toBe(q)
      expect(wrapper.html()).toContain('GTIN: 1')
    }
  )

  it('masque le bloc accessoires quand la liste est vide', async () => {
    const { wrapper } = await mountWith('lg oled55c3', [])
    expect(wrapper.find('[data-test="search-accessories"]').exists()).toBe(
      false
    )
  })

  it('affiche le bloc accessoires quand la liste est non vide', async () => {
    const { wrapper } = await mountWith('lg oled55c3', [
      { product: product(2, 'Support mural LG'), score: 1 },
    ])
    const block = wrapper.find('[data-test="search-accessories"]')
    expect(block.exists()).toBe(true)
    expect(block.text()).toContain('Accessoires et pièces détachées')
    expect(block.text()).toContain('1 produit')
  })

  const group = (count: number, id = 'washing-machine') => ({
    verticalId: id,
    results: Array.from({ length: count }, (_, i) => ({
      product: product(100 + i, `Lave-linge ${id} ${i}`),
      score: 1,
    })),
  })

  it('affiche 8 produits pour un seul groupe de verticale', async () => {
    const { wrapper } = await mountWith('lave-linge', [], [group(8)])
    const html = wrapper.html()
    for (let i = 0; i < 8; i++) {
      expect(html).toContain(`GTIN: ${100 + i}`)
    }
  })

  it('garde 4 produits par groupe pour une requête multi-catégories', async () => {
    const { wrapper } = await mountWith(
      'samsung',
      [],
      [group(8, 'tv'), group(8, 'phone')]
    )
    const html = wrapper.html()
    expect(html).toContain('GTIN: 103')
    expect(html).not.toContain('GTIN: 104')
  })

  // GOU-4305: real useAnalytics, Plausible stubbed.
  it('envoie list-product-click avec le rang et la verticale de chaque liste', async () => {
    const plausibleTrack = vi.fn()
    const app = useNuxtApp() as unknown as { $plausible: unknown }
    const config = useRuntimeConfig().public as { plausible?: object }
    const original = [app.$plausible, config.plausible] as const
    app.$plausible = { trackEvent: plausibleTrack }
    config.plausible = { ...original[1], enabled: true }
    try {
      const linked = (gtin: number) => ({
        product: { ...product(gtin, `P${gtin}`), fullSlug: `/p/${gtin}` },
        score: 1,
      })
      const { wrapper } = await mountWith(
        'lave-linge',
        [linked(2)],
        [{ verticalId: 'washing-machine', results: [101, 102].map(linked) }]
      )
      const clicks = [
        '.search-page [data-list-position="2"] [data-list-product-link]',
        '[data-test="search-accessories"] [data-list-product-link]',
      ]
      for (const selector of clicks) {
        await wrapper.find(selector).trigger('click')
      }
      expect(plausibleTrack.mock.calls).toEqual([
        [
          'list-product-click',
          {
            props: {
              pageType: 'search',
              position: 2,
              vertical: 'washing-machine',
            },
          },
        ],
        ['list-product-click', { props: { pageType: 'search', position: 1 } }],
      ])
    } finally {
      app.$plausible = original[0]
      config.plausible = original[1]
    }
  })

  // GOU-4544: the table view stays for the global results; the groups keep their list cards.
  it('garde le mode tableau des résultats globaux', async () => {
    const { wrapper } = await mountWith('lave-linge', [], [group(2)])
    ;(wrapper.vm as unknown as { viewMode: string }).viewMode = 'table'
    await vi.waitFor(() =>
      expect(wrapper.find('.category-product-table').exists()).toBe(true)
    )
    expect(wrapper.findAll('.list-product-grid')).toHaveLength(1)
  })

  // GOU-4358, GOU-4544: list card B in the groups, the global results and the accessories.
  it('rend la carte de liste partout, accessoires compris', async () => {
    const plausibleTrack = vi.fn()
    const app = useNuxtApp() as unknown as { $plausible: unknown }
    const config = useRuntimeConfig().public as { plausible?: object }
    const original = [app.$plausible, config.plausible] as const
    app.$plausible = { trackEvent: plausibleTrack }
    config.plausible = { ...original[1], enabled: true }
    try {
      const linked = (gtin: number) => ({
        product: { ...product(gtin, `P${gtin}`), fullSlug: `/p/${gtin}` },
        score: 1,
      })
      const { wrapper } = await mountWith(
        'lave-linge',
        [linked(2), linked(3)],
        [{ verticalId: 'washing-machine', results: [101, 102].map(linked) }]
      )
      await vi.waitFor(() =>
        expect(wrapper.find('.list-product-card').exists()).toBe(true)
      )
      // Groups, global results and accessories render the grid; the props of the old views must not fall through
      // as HTML attributes (sortField, fieldMetadata).
      const grids = wrapper.findAll('.list-product-grid')
      expect(grids).toHaveLength(3)
      expect(
        wrapper.findAll(
          '[data-test="search-accessories"] .list-product-grid .list-product-card'
        )
      ).toHaveLength(2)
      for (const grid of grids) {
        const names = Object.keys(grid.attributes()).map(name =>
          name.toLowerCase()
        )
        expect(names).not.toContain('sortfield')
        expect(names).not.toContain('fieldmetadata')
      }
      await wrapper
        .find('.search-page [data-list-position="2"] [data-list-product-link]')
        .trigger('click')
      await wrapper
        .find(
          '[data-test="search-accessories"] [data-list-position="2"] [data-list-product-link]'
        )
        .trigger('click')
      expect(plausibleTrack.mock.calls).toEqual([
        [
          'list-product-click',
          {
            props: {
              pageType: 'search',
              position: 2,
              vertical: 'washing-machine',
            },
          },
        ],
        ['list-product-click', { props: { pageType: 'search', position: 2 } }],
      ])
    } finally {
      app.$plausible = original[0]
      config.plausible = original[1]
    }
  })

  // GOU-4709: search results of the DA phase 4, lot 5a, behind searchPageV2Enabled, on by default since GOU-4820.
  describe('searchPageV2Enabled', () => {
    /** Mounts the page with the flag set, then puts back the value of the configuration. */
    const mountFlagged =
      (enabled: boolean) =>
      async (...args: Parameters<typeof mountWith>) => {
        const config = useRuntimeConfig().public
        const configured = config.searchPageV2Enabled
        config.searchPageV2Enabled = enabled
        try {
          return (await mountWith(...args)).wrapper
        } finally {
          config.searchPageV2Enabled = configured
        }
      }
    const mountV1 = mountFlagged(false)
    const mountV2 = mountFlagged(true)
    const notes = '[data-testid="results-note-ranking-link"]'

    // GOU-4820: the default configuration renders the v2, without NUXT_PUBLIC_SEARCH_PAGE_V2_ENABLED.
    it('allumé par défaut', async () => {
      expect(useRuntimeConfig().public.searchPageV2Enabled).toBe(true)
      const { wrapper } = await mountWith('zzqxwvk', [], [], [])
      expect(wrapper.get('h1').text()).toBe(
        'Aucun résultat pour \u00AB\u00A0zzqxwvk\u00A0\u00BB'
      )
      expect(wrapper.find('[data-test="search-empty-state"]').exists()).toBe(
        true
      )
    })

    // GOU-4820: a failed search shows the error alert, never « Aucun résultat » above it.
    it('allumé, la recherche en erreur ne dit pas « aucun résultat »', async () => {
      const wrapper = await mountV2('zzqxwvk', [], [], [], { failing: true })
      expect(wrapper.get('.search-page__alert-title').text()).toBe(
        'Impossible de charger les résultats'
      )
      expect(wrapper.get('h1').text()).toBe(
        'Résultats pour \u00AB\u00A0zzqxwvk\u00A0\u00BB'
      )
      expect(wrapper.text()).not.toContain('Aucun résultat')
      expect(wrapper.find('[data-test="search-empty-state"]').exists()).toBe(
        false
      )
    })

    it('éteint, garde le bandeau, les panneaux et la barre de la DA v1', async () => {
      const wrapper = await mountV1('lave-linge', [], [group(2)])
      expect(wrapper.get('h1').text()).toBe('Résultats pour "lave-linge"')
      expect(wrapper.find('.search-page--v2').exists()).toBe(false)
      expect(wrapper.find('.search-page__panels').exists()).toBe(true)
      expect(wrapper.find('.search-result-group--compact').exists()).toBe(false)
      expect(wrapper.find('.category-results-toolbar--compact').exists()).toBe(
        false
      )
      expect(wrapper.find(notes).exists()).toBe(false)
    })

    it('allumé, réduit le bandeau et met les groupes en en-têtes d’une ligne', async () => {
      const wrapper = await mountV2('lave-linge', [], [group(2)])
      expect(wrapper.find('.search-page--v2').exists()).toBe(true)
      // French quotes and no-break spaces, from the literal interpolation of the message.
      expect(wrapper.get('h1').text()).toBe(
        'Résultats pour \u00AB\u00A0lave-linge\u00A0\u00BB'
      )
      expect(wrapper.get('.page-banner__meta').text()).toBe(
        '2 produits notés · 1 non noté'
      )
      // One header per group, without column title nor expansion panel.
      expect(wrapper.find('.search-page__panels').exists()).toBe(false)
      expect(wrapper.text()).not.toContain('Produits évalués')
      const groups = wrapper.findAllComponents(SearchResultGroup)
      expect(groups.map(group => group.props())).toEqual([
        expect.objectContaining({
          compact: true,
          title: 'Lave-linge',
          countLabel: '2 produits',
          verticalHomeUrl: '/lave-linge',
          vertical: 'washing-machine',
          categoryLinkLabel: 'Voir la catégorie',
          categoryLinkAria: 'Voir la catégorie Lave-linge',
        }),
      ])
      // Compact bar: no list search nor ranking link, which moves under the last list.
      expect(wrapper.find('.category-results-toolbar--compact').exists()).toBe(
        true
      )
      expect(
        wrapper.find('[data-testid="results-toolbar-search-input"]').exists()
      ).toBe(false)
      expect(
        wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
      ).toBe(false)
      expect(wrapper.get(notes).attributes('href')).toBe(
        '/classement-et-referencement'
      )
      const order = wrapper
        .findAll(`.list-product-grid, ${notes}`)
        .map(element =>
          element.classes('list-product-grid') ? 'grid' : 'note'
        )
      expect(order).toEqual(['grid', 'grid', 'note'])
    })

    it('allumé, met la note de classement sous les groupes sans produit non noté', async () => {
      const wrapper = await mountV2('lave-linge', [], [group(2)], [])
      expect(wrapper.get('.page-banner__meta').text()).toBe('2 produits notés')
      expect(wrapper.find('.category-results-toolbar').exists()).toBe(false)
      expect(wrapper.findAll(`.search-page__column ${notes}`)).toHaveLength(1)
    })

    // GOU-4710: the empty state names the query in the h1, gives one tip, then the grid of the rated categories.
    it('allumé, sans résultat, dit « aucun résultat » dans le h1 et montre les catégories notées', async () => {
      const wrapper = await mountV2('zzqxwvk', [], [], [], {
        verticals: [
          { ...WASHING_MACHINE, enabled: true, order: 5, mdiIcon: 'mdi-x' },
          {
            id: 'tv',
            verticalHomeTitle: 'Téléviseurs',
            verticalHomeUrl: 'televiseurs',
            enabled: true,
            order: 1,
            imageSmall: 'https://static.nudger.fr/images/verticals/tv-100.webp',
          },
          {
            id: 'freezer',
            verticalHomeTitle: 'Congélateurs',
            verticalHomeUrl: 'congelateurs',
            enabled: false,
            order: 2,
          },
        ],
      })
      expect(wrapper.get('h1').text()).toBe(
        'Aucun résultat pour \u00AB\u00A0zzqxwvk\u00A0\u00BB'
      )
      expect(wrapper.find('.page-banner__meta').exists()).toBe(false)
      expect(wrapper.find('.search-page__no-results').exists()).toBe(false)
      const empty = wrapper.get('[data-test="search-empty-state"]')
      expect(empty.text()).toContain(
        "Vérifiez l'orthographe, essayez une marque ou une référence, ou partez d'une catégorie notée."
      )
      // One link per rated category, in their order; the disabled one is left out.
      expect(
        empty
          .findAll('.category-illustrated-grid a')
          .map(link => [link.attributes('href'), link.text()])
      ).toEqual([
        ['/televiseurs', 'Téléviseurs'],
        ['/lave-linge', 'Lave-linge'],
      ])
      expect(empty.find('img').attributes('src')).toBe(
        'https://static.nudger.fr/images/verticals/tv-100.webp'
      )
    })

    it('éteint, garde l’état vide de la DA v1', async () => {
      const wrapper = await mountV1('zzqxwvk', [], [], [])
      expect(wrapper.get('h1').text()).toBe('Résultats pour "zzqxwvk"')
      expect(wrapper.find('.search-page__no-results').exists()).toBe(true)
      expect(wrapper.find('[data-test="search-empty-state"]').exists()).toBe(
        false
      )
      expect(wrapper.find('.category-illustrated-grid').exists()).toBe(false)
    })

    // GOU-4710: front-api returns GLOBAL_SEARCH_RATED_LIMIT (20) rated products at most.
    it.each([
      [19, '19 produits notés · 1 non noté', NOT_RATED],
      [20, 'plus de 20 produits notés · 1 non noté', NOT_RATED],
      [0, '1 produit non noté', NOT_RATED],
      [0, '3 produits non notés', [...NOT_RATED, ...NOT_RATED, ...NOT_RATED]],
    ])(
      'allumé, %i produits notés : « %s » en méta',
      async (rated, meta, missing) => {
        const wrapper = await mountV2(
          'lave-linge',
          [],
          rated ? [group(rated)] : [],
          missing
        )
        expect(wrapper.get('.page-banner__meta').text()).toBe(meta)
      }
    )

    it('allumé, le nombre d’un groupe compte ses produits affichés, sous la limite', async () => {
      const wrapper = await mountV2('lave-linge', [], [group(20)])
      expect(
        wrapper.findAllComponents(SearchResultGroup)[0]!.props('countLabel')
      ).toBe('8 produits')
    })

    it('allumé, met les accessoires en en-tête d’une ligne', async () => {
      const wrapper = await mountV2('lg oled55c3', [
        { product: product(2, 'Support mural LG'), score: 1 },
      ])
      const block = wrapper.get('[data-test="search-accessories"]')
      expect(block.classes()).toContain('search-result-group--compact')
      expect(block.get('.search-result-group__bar').text()).toContain(
        'Accessoires et pièces détachées'
      )
      expect(
        block.find('[data-test="search-result-group-link"]').exists()
      ).toBe(false)
    })

    const noQuery: MountOptions = {
      latest: [product(7, 'Lave-linge Bosch')],
      stats: {
        impactScoreProductsCount: 11876,
        productsWithoutVerticalCount: 37018941,
      },
    }

    it('éteint, sans requête, garde les textes de la DA v1', async () => {
      const wrapper = await mountV1('', [], [], [], noQuery)
      expect(wrapper.get('h1').text()).toBe(
        'Recherchez un produit, comparez les prix des marchands partenaires'
      )
      expect(wrapper.get('.page-banner__meta').text()).toBe(
        'Recherchez parmi 11\u202F876 produits évalués... et 37\u202F018\u202F941 autres !'
      )
      expect(wrapper.get('.search-page__column h2').text()).toBe(
        'Produits non évalués (1)'
      )
    })

    it('allumé, sans requête, titre court, comptes du catalogue et produits les plus proposés', async () => {
      const wrapper = await mountV2('', [], [], [], noQuery)
      expect(wrapper.get('h1').text()).toBe('Rechercher un produit')
      expect(wrapper.get('.page-banner__meta').text()).toBe(
        '11\u202F876 produits notés · 37\u202F018\u202F941 non notés'
      )
      const column = wrapper.get('.search-page__column')
      expect(column.get('h2').text()).toBe('Produits les plus proposés')
      expect(column.text()).toContain(
        "Classés par nombre d'offres, notés ou non."
      )
    })

    it('allumé, sans requête ni produit du catalogue, montre les catégories sans le conseil de recherche', async () => {
      const wrapper = await mountV2('', [], [], [])
      const empty = wrapper.get('[data-test="search-empty-state"]')
      expect(empty.text()).not.toContain("Vérifiez l'orthographe")
      expect(empty.findAll('.category-illustrated-grid a')).toHaveLength(1)
    })
  })
})
