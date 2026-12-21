import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { useNuxtApp, useRuntimeConfig } from '#imports'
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

const mountWith = async (
  query: string,
  accessories: unknown[],
  verticalGroups: unknown[] = [],
  missing: unknown[] = NOT_RATED
) => {
  const calls: unknown[] = []
  registerEndpoint('/api/products/search', {
    method: 'POST',
    handler: async event => {
      const { readBody } = await import('h3')
      calls.push(await readBody(event))
      return respond(accessories, verticalGroups, missing)
    },
  })
  registerEndpoint('/api/stats/categories', () => ({}))
  registerEndpoint('/api/categories', () => [
    {
      id: 'washing-machine',
      verticalHomeTitle: 'Lave-linge',
      verticalHomeUrl: 'lave-linge',
    },
  ])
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

  // GOU-4709: search results of the DA phase 4, lot 5a, behind searchPageV2Enabled.
  describe('searchPageV2Enabled', () => {
    const mountV2 = async (...args: Parameters<typeof mountWith>) => {
      const config = useRuntimeConfig().public
      config.searchPageV2Enabled = true
      try {
        return (await mountWith(...args)).wrapper
      } finally {
        config.searchPageV2Enabled = false
      }
    }
    const notes = '[data-testid="results-note-ranking-link"]'

    it('éteint, garde le bandeau, les panneaux et la barre de la DA v1', async () => {
      const { wrapper } = await mountWith('lave-linge', [], [group(2)])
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

    it('allumé, sans résultat, n’affiche pas de compte dans le bandeau', async () => {
      const wrapper = await mountV2('zzqxwvk', [], [], [])
      expect(wrapper.find('.page-banner__meta').exists()).toBe(false)
      expect(wrapper.find('.search-page__no-results').exists()).toBe(true)
    })
  })
})
