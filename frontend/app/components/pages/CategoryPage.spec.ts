import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { VLayout } from 'vuetify/components'
import { flushPromises } from '@vue/test-utils'
import { useNuxtApp, useRouter, useRuntimeConfig } from '#app'
import CategoryPage from './CategoryPage.vue'
import { CATEGORY_DEFAULT_VIEW_MODE } from '~/constants/category'
import { buildCategoryHash } from '~/utils/_category-filter-state'
import { renderedHeadTags } from '~/tests/head-tags'

// GOU-4714: category and sub-category pages of the DA phase 4, lot 4b.
const csrfFetchMock = vi.hoisted(() => vi.fn())

const category = {
  id: 'tv',
  verticalHomeUrl: 'televiseurs',
  verticalHomeTitle: 'Téléviseurs',
  verticalHomeDescription: 'Bienvenue dans notre rubrique téléviseurs.',
  guides: ['quelle-dalle', 'ports-hdmi'],
  comparisonCriteria: "le prix, la consommation et l'Impact Score",
  subsets: [
    { id: 'price_lower_500', group: 'price', caption: '< 500 €' },
    { id: 'price_greater_1000', group: 'price', caption: '> 1000 €' },
  ],
  subCategories: [
    {
      id: 'tv-55',
      slug: 'televiseur-55-pouces',
      h1Title: 'Téléviseurs 55 pouces',
      heroBlock: {
        title: 'La taille polyvalente',
        body: 'Le bon compromis pour la plupart des salons.',
      },
    },
  ],
}
// Texts with links, added by its own test only: the others count the sub-categories.
const linkedSubCategory = {
  id: 'tv-32',
  slug: 'televiseur-32-pouces',
  h1Title: 'Téléviseurs 32 pouces',
  description: 'Description : [guide A](/blog/a).',
  readMore: {
    shortText: 'Court : [guide B](/blog/b) et [catégorie](/televiseurs).',
    longText: 'Long : [guide C](/blog/c).',
  },
}
const products = {
  products: {
    data: [1, 2].map(gtin => ({
      gtin,
      fullSlug: `/televiseurs/${gtin}`,
      scores: { impactScore: { currentMethodologyVersion: 2 } },
    })),
    // Two pages: the note goes under the pagination (GOU-4817).
    page: { totalElements: 40, totalPages: 2 },
  },
  aggregations: [],
}
const filterOptions = { global: [], impact: [], technical: [] }
const NO_SORT_OPTIONS = { global: [], impact: [], technical: [] }
let sortOptions: object = NO_SORT_OPTIONS

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({
    currentCategory: ref(category),
    error: ref(null),
    selectCategoryBySlug: vi.fn(),
  }),
}))
vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () =>
    ref([
      {
        id: 'tv',
        title: 'Téléviseurs',
        href: '/televiseurs',
        subCategories: [],
        guides: [
          {
            slug: 'quelle-dalle',
            title: 'Quelle dalle préférer ?',
            href: '/televiseurs/quelle-dalle',
          },
          { slug: 'ports-hdmi', href: '/televiseurs/ports-hdmi' },
        ],
      },
    ]),
}))
let initialProducts: object | null = products
let asyncDataCategory: object = category
const asyncData = (key: string) => {
  if (key.startsWith('category-products')) return initialProducts
  if (key.startsWith('category-hub')) return null
  return asyncDataCategory
}
mockNuxtImport('useAsyncData', () => async (key: string) => ({
  data: ref(asyncData(key)),
  error: ref(null),
}))
mockNuxtImport('useLazyAsyncData', () => (key: string) => ({
  data: ref(
    key.startsWith('category-sort-options') ? sortOptions : filterOptions
  ),
  execute: vi.fn().mockResolvedValue(undefined),
  status: ref('success'),
}))

const NOTE = '[data-testid="results-note-ranking-link"]'
const mounted: Array<{ unmount: () => void }> = []

const mountPage = async (subCategorySlug: string | null = null, hash = '') => {
  const wrapper = await mountSuspended(CategoryPage, {
    props: { slug: 'televiseurs', subCategorySlug },
    // The route replaces the URL: a hash set before the mount would be lost.
    route: `${subCategorySlug ? `/televiseurs/${subCategorySlug}` : '/televiseurs'}${hash}`,
    global: {
      stubs: {
        VNavigationDrawer: { template: '<div><slot /></div>' },
        VBottomSheet: true,
        VDialog: true,
      },
    },
  })
  await flushPromises()
  mounted.push(wrapper)
  return wrapper
}

// The Impact Score sort shows the "not rated" notice; it refetches the products after a 250 ms debounce.
const sortByImpactScore = async (wrapper: { vm: unknown }) => {
  ;(wrapper.vm as { sortField: string }).sortField = 'scores.ECOSCORE.value'
  await new Promise(resolve => setTimeout(resolve, 300))
  await flushPromises()
}

/** Blocks of the list, in the order of the page. */
const listOrder = (wrapper: Awaited<ReturnType<typeof mountPage>>) =>
  wrapper
    .findAll(
      `.category-results-toolbar, [data-testid="results-note-reserved-places"], .list-product-grid, .category-pagination, ${NOTE}`
    )
    .map(element =>
      element.classes('list-product-grid')
        ? 'grid'
        : element.classes('category-pagination')
          ? 'pagination'
          : element.classes('category-results-toolbar')
            ? 'toolbar'
            : element.attributes('data-testid') ===
                'results-note-reserved-places'
              ? 'reserved'
              : 'note'
    )

describe('CategoryPage (GOU-4714)', () => {
  beforeEach(() => {
    csrfFetchMock.mockReset()
    csrfFetchMock.mockResolvedValue(products)
    window.location.hash = ''
    ;(useNuxtApp() as unknown as { $fetch: unknown }).$fetch = csrfFetchMock
  })

  afterEach(async () => {
    mounted.splice(0).forEach(wrapper => wrapper.unmount())
    // A sort change writes the list state into the hash, read back by the next mount.
    await useRouter().replace('/')
    window.location.hash = ''
  })

  it('rend la barre et la colonne, et met la note de classement et l’avis « non notés » sous la liste', async () => {
    const wrapper = await mountPage()

    expect(wrapper.find('.category-results-toolbar').exists()).toBe(true)
    expect(wrapper.find('.refine-column').exists()).toBe(true)
    // The intro stays in the banner (MDC renders it from the mocked async data: its slot only is checked here).
    expect(wrapper.find('.page-banner__intro').exists()).toBe(true)

    expect(wrapper.get(NOTE).attributes('href')).toBe(
      '/classement-et-referencement'
    )
    // As on the search page: list, pagination, then the note (GOU-4817).
    expect(listOrder(wrapper)).toEqual([
      'toolbar',
      'grid',
      'pagination',
      'note',
    ])

    await sortByImpactScore(wrapper)
    expect(wrapper.get('.category-results-note__notice').text()).toBe(
      'Les produits non notés sont affichés après les produits notés.'
    )
  })

  it('dit que les premières places sont réservées, dans le seul ordre de l’ImpactScore décroissant', async () => {
    const asIs = asyncDataCategory
    asyncDataCategory = {
      ...category,
      impactScoreConfig: {
        reservedPlaces: { places: 10, minRealWeightCoverage: 0.8 },
      },
    }
    const wrapper = await mountPage().finally(() => {
      asyncDataCategory = asIs
    })
    const reserved = '[data-testid="results-note-reserved-places"]'

    const vm = wrapper.vm as unknown as {
      sortField: string | null
      sortOrder: string
    }
    // The default sort of the page, once mounted: the ImpactScore, best first.
    expect(vm.sortField).toBe('scores.ECOSCORE.value')
    expect(wrapper.findAll(reserved)).toHaveLength(1)
    // Bar, sentence, list, pagination, then the note and its link (GOU-5766).
    expect(listOrder(wrapper)).toEqual([
      'toolbar',
      'reserved',
      'grid',
      'pagination',
      'note',
    ])
    expect(wrapper.get(reserved).text()).toMatch(
      /10 premières places de la catégorie.*80 %/
    )
    vm.sortOrder = 'asc'
    await flushPromises()
    expect(wrapper.find(reserved).exists()).toBe(false)
    vm.sortOrder = 'desc'
    vm.sortField = 'price.minPrice.price'
    await new Promise(resolve => setTimeout(resolve, 300))
    await flushPromises()
    expect(wrapper.find(reserved).exists()).toBe(false)
  })

  // GOU-4817: the page has no list search, the term of an older link is dropped; the rest of the hash still applies.
  // One filters panel at a time: the drawer below the desktop breakpoint, the column above.
  it.each([
    ['le panneau mobile', 1024, false],
    ['la colonne', 1440, true],
  ])(
    'titre les guides dans %s (GOU-5359)',
    async (_, viewportWidth, hasColumn) => {
      const initialWidth = window.innerWidth
      const resizeTo = (width: number) => {
        Object.defineProperty(window, 'innerWidth', {
          value: width,
          configurable: true,
          writable: true,
        })
        window.dispatchEvent(new Event('resize'))
      }
      try {
        resizeTo(viewportWidth)
        const wrapper = await mountPage()

        await vi.waitFor(() => {
          expect(
            wrapper.find('aside.category-page__filters-surface').exists()
          ).toBe(hasColumn)
          expect(
            wrapper
              .findAll('[data-testid="category-doc-rail"] a')
              .map(link => link.text())
          ).toEqual(['Quelle dalle préférer ?', 'Ports Hdmi'])
        })
      } finally {
        resizeTo(initialWidth)
      }
    }
  )

  describe('terme de recherche du hash', () => {
    // The products are refetched after a 250 ms debounce.
    const searchQueries = async () => {
      await new Promise(resolve => setTimeout(resolve, 300))
      await flushPromises()
      return csrfFetchMock.mock.calls
        .filter(([url]) => url === '/api/products/cards')
        .map(([, options]) => (options as { body: { query?: string } }).body)
        .flatMap(body => (body.query ? [body.query] : []))
    }

    // `table` is not the default view: it proves the hash was read.
    const hash = buildCategoryHash({ search: 'oled', view: 'table' })

    it('l’ignore et ne filtre pas la liste', async () => {
      const wrapper = await mountPage(null, hash)
      const vm = wrapper.vm as unknown as { viewMode: string }

      expect(vm.viewMode).toBe('table')
      expect(await searchQueries()).toEqual([])
    })
  })

  // GOU-4871: the API refuses a sort on a field it does not list; an older link must still show the list.
  describe('tri du hash', () => {
    const MODEL = 'attributes.referentielAttributes.MODEL'
    const PRICE = 'price.minPrice.price'
    const DEFAULT_SORT = [{ field: 'scores.ECOSCORE.value', order: 'desc' }]
    const sortHash = (field: string) =>
      buildCategoryHash({
        view: 'table',
        sort: { sorts: [{ field, order: 'asc' }] },
      })
    const sentSorts = async () => {
      await new Promise(resolve => setTimeout(resolve, 300))
      await flushPromises()
      return csrfFetchMock.mock.calls
        .filter(([url]) => url === '/api/products/cards')
        .map(
          ([, options]) =>
            (options as { body: { sort?: { sorts: unknown } } }).body.sort
              ?.sorts
        )
    }

    beforeEach(() => {
      sortOptions = {
        global: [{ mapping: PRICE }],
        impact: [{ mapping: 'scores.ECOSCORE.value' }],
        technical: [],
      }
    })

    afterEach(() => {
      sortOptions = NO_SORT_OPTIONS
    })

    it('revient au tri par défaut quand le champ n’est pas triable', async () => {
      const wrapper = await mountPage(null, sortHash(MODEL))
      const sorts = await sentSorts()

      expect((wrapper.vm as unknown as { viewMode: string }).viewMode).toBe(
        'table'
      )
      expect(sorts.length).toBeGreaterThan(0)
      sorts.forEach(sort => expect(sort).toEqual(DEFAULT_SORT))
    })

    it('y revient aussi quand le lien est ouvert dans la page, sans ajouter d’entrée à l’historique', async () => {
      await mountPage()
      await sentSorts()
      csrfFetchMock.mockClear()
      const push = vi.spyOn(useRouter(), 'push')
      const replace = vi.spyOn(useRouter(), 'replace')

      await useRouter().push(`/televiseurs${sortHash(MODEL)}`)
      await vi.waitFor(() => expect(csrfFetchMock).toHaveBeenCalled(), 2000)
      const sorts = await sentSorts()

      expect(sorts.length).toBeGreaterThan(0)
      sorts.forEach(sort => expect(sort).toEqual(DEFAULT_SORT))
      expect(replace).toHaveBeenCalled()
      // The link itself.
      expect(push).toHaveBeenCalledTimes(1)
      push.mockRestore()
      replace.mockRestore()
    })

    it('garde un champ triable', async () => {
      await mountPage(null, sortHash(PRICE))

      expect(await sentSorts()).toContainEqual([{ field: PRICE, order: 'asc' }])
    })

    // GOU-5082: the address says what the visitor chose, and only a gesture adds a history entry.
    describe('adresse et historique', () => {
      type PageState = {
        viewMode: string
        sortField: string
        sortOrder: string
        impactExpanded: boolean
        pageNumber: number
        manualFilters: { filters?: unknown[] }
      }
      const settle = async () => {
        await new Promise(resolve => setTimeout(resolve, 50))
        await flushPromises()
      }
      const open = async (hash = '', query = '') => {
        const push = vi.spyOn(useRouter(), 'push')
        const replace = vi.spyOn(useRouter(), 'replace')
        const wrapper = await mountPage(null, `${query}${hash}`)
        await settle()
        // The mount goes to the route itself.
        push.mockClear()
        replace.mockClear()
        return { state: wrapper.vm as unknown as PageState, push, replace }
      }
      const address = () => useRouter().currentRoute.value.fullPath
      const expectAddress = (expected: string) =>
        vi.waitFor(() => expect(address()).toBe(expected), 2000)

      afterEach(() => {
        vi.restoreAllMocks()
      })

      it('n’écrit rien à l’ouverture, ni quand un choix revient à l’état par défaut', async () => {
        const { state, push } = await open()
        expect(address()).toBe('/televiseurs')
        expect(state.sortField).toBe('scores.ECOSCORE.value')

        state.viewMode = 'table'
        await expectAddress(
          `/televiseurs${buildCategoryHash({ view: 'table' })}`
        )
        state.viewMode = CATEGORY_DEFAULT_VIEW_MODE
        await expectAddress('/televiseurs')
        await settle()
        expect(push).toHaveBeenCalledTimes(2)
      })

      it('ne réécrit pas un lien, partiel ou complet', async () => {
        for (const hash of [
          buildCategoryHash({ activeSubsets: ['big'] }),
          buildCategoryHash({
            activeSubsets: ['big'],
            view: CATEGORY_DEFAULT_VIEW_MODE,
            sort: {
              sorts: [{ field: 'scores.ECOSCORE.value', order: 'desc' }],
            },
          }),
        ]) {
          const { state, push, replace } = await open(hash, '?page=2')

          expect(address()).toBe(`/televiseurs?page=2${hash}`)
          expect(state.pageNumber).toBe(1)
          expect(push).not.toHaveBeenCalled()
          expect(replace).not.toHaveBeenCalled()
          vi.restoreAllMocks()
        }
      })

      it('replie ou déplie les filtres sans entrée ni changement de page', async () => {
        const { state, push, replace } = await open('', '?page=2')

        state.impactExpanded = true

        await expectAddress(
          `/televiseurs?page=2${buildCategoryHash({ impactExpanded: true })}`
        )
        await settle()
        expect(replace).toHaveBeenCalledTimes(1)
        expect(push).not.toHaveBeenCalled()
      })

      it('écrit la page et le filtre dans la même entrée', async () => {
        const { state, push, replace } = await open('', '?page=3')

        state.sortField = PRICE

        await expectAddress(
          `/televiseurs${buildCategoryHash({ sort: { sorts: [{ field: PRICE, order: 'desc' }] } })}`
        )
        await settle()
        expect(state.pageNumber).toBe(0)
        expect(push).toHaveBeenCalledTimes(1)
        expect(replace).not.toHaveBeenCalled()
      })

      // GOU-5164: the address of the first gesture came after the second one, and applied the filter again.
      it('laisse retiré un filtre manuel coché puis décoché avant la fin de la navigation', async () => {
        const { state } = await open('', '?page=2')
        const filter = { field: PRICE, operator: 'range', max: 500 }
        let release = () => {}
        const held = new Promise<void>(resolve => (release = resolve))
        const removeGuard = useRouter().beforeEach(() => held)

        try {
          state.manualFilters = { filters: [filter] }
          await settle()
          expect(address()).toBe('/televiseurs?page=2')
          state.manualFilters = {}
          await settle()
        } finally {
          release()
          removeGuard()
        }
        await settle()

        expect(state.manualFilters).toEqual({})
        expect(address()).toBe('/televiseurs?page=2')

        // The next gesture writes the address again.
        state.manualFilters = { filters: [filter] }
        await expectAddress(
          `/televiseurs${buildCategoryHash({ filters: { filters: [filter] } } as Parameters<typeof buildCategoryHash>[0])}`
        )
      })
    })
  })

  it('sur une sous-catégorie, garde tout le fil d’Ariane dans la page et dans le JSON-LD', async () => {
    const wrapper = await mountPage('televiseur-55-pouces')

    // Under 600 px, CSS hides the current page of the trail; the server HTML keeps the 3 items.
    expect(wrapper.find('.category-hero--compact').exists()).toBe(true)
    expect(
      wrapper
        .findAll('.page-banner__breadcrumbs li')
        .map(item => item.text().replace(/\s*›$/, ''))
    ).toEqual(['Accueil', 'Téléviseurs', 'Téléviseurs 55 pouces'])

    const tags = await renderedHeadTags()
    const breadcrumb = tags
      .filter(
        tag => tag.tag === 'script' && tag.props.type === 'application/ld+json'
      )
      .map(tag => JSON.parse(String(tag.innerHTML)) as Record<string, unknown>)
      .find(jsonLd => jsonLd['@type'] === 'BreadcrumbList') as {
      itemListElement: Array<{ position: number; name: string; item: string }>
    }
    expect(
      breadcrumb.itemListElement.map(({ position, name, item }) => [
        position,
        name,
        new URL(item).pathname,
      ])
    ).toEqual([
      [1, 'Accueil', '/'],
      [2, 'Téléviseurs', '/televiseurs'],
      [3, 'Téléviseurs 55 pouces', '/televiseurs/televiseur-55-pouces'],
    ])
  })

  describe('bandeau réduit (GOU-5129)', () => {
    const bannerText = async (subCategorySlug: string | null = null) => {
      const wrapper = await mountPage(subCategorySlug)
      return {
        sentence: wrapper
          .findAll('.category-hero__sentence')
          .map(element => element.text()),
        chips: wrapper.findAll('.page-banner__chip').length,
      }
    }

    afterEach(() => {
      initialProducts = products
    })

    it('tient en une phrase, sans puce', async () => {
      expect(await bannerText()).toEqual({
        sentence: [
          "40 produits\u00a0: comparez le prix, la consommation et l'Impact Score.",
        ],
        chips: 0,
      })
    })

    it('commence à « Comparez » sans nombre', async () => {
      initialProducts = null
      expect((await bannerText()).sentence).toEqual([
        "Comparez le prix, la consommation et l'Impact Score.",
      ])
    })

    it('ne change pas une sous-catégorie', async () => {
      expect((await bannerText('televiseur-55-pouces')).sentence).toEqual([])
    })
  })

  // GOU-4915: the block was rendered twice under 1280 px, and closing a chip removed every value of the field.
  it('affiche un seul bloc de filtres actifs et ne retire que la valeur fermée', async () => {
    const BRAND = 'attributes.referentielAttributes.BRAND'
    const wrapper = await mountPage(
      null,
      buildCategoryHash({
        filters: {
          filters: [
            { field: BRAND, operator: 'term', terms: ['CANDY', 'BOSCH'] },
          ],
        },
      })
    )
    const blocks = () =>
      wrapper.findAll('[data-testid="category-active-filters"]')
    const chips = () => wrapper.findAll('.category-active-filters__chip')
    const closeFirstChip = () =>
      chips()[0]!.get('.v-chip__close').trigger('click')

    expect(blocks()).toHaveLength(1)
    expect(chips()).toHaveLength(2)

    await closeFirstChip()
    await vi.waitFor(() => expect(chips()).toHaveLength(1))
    expect(chips()[0]!.text()).toContain('BOSCH')

    await closeFirstChip()
    await vi.waitFor(() => expect(blocks()).toHaveLength(0))
  })

  // GOU-5125: Plausible drops array and object properties.
  it('envoie à Plausible les filtres et les choix de la colonne en chaînes, dans leur état après le geste', async () => {
    const trackEvent = vi.fn()
    const nuxtApp = useNuxtApp() as unknown as { $plausible?: unknown }
    const plausibleConfig = useRuntimeConfig().public.plausible as {
      enabled: boolean
    }
    const previous = {
      tracker: Object.getOwnPropertyDescriptor(nuxtApp, '$plausible'),
      enabled: plausibleConfig.enabled,
    }
    Object.defineProperty(nuxtApp, '$plausible', {
      value: { trackEvent },
      configurable: true,
    })
    plausibleConfig.enabled = true

    try {
      const wrapper = await mountPage()
      const filterEvents = () =>
        trackEvent.mock.calls
          .filter(([name]) => name === 'category-filter-change')
          .map(([, options]) => options.props)

      const filters = [
        {
          field: 'attributes.referentielAttributes.BRAND',
          operator: 'term',
          terms: ['LG'],
        },
      ]
      const sidebar = wrapper.findComponent({
        name: 'CategoryFiltersSidebar',
      })
      sidebar.vm.$emit('update:filters', { filters })
      for (const subsetIds of [
        ['price_lower_500'],
        ['price_greater_1000'],
        [],
      ]) {
        sidebar.vm.$emit('refine-toggle', { filters, subsetIds })
      }

      const BRAND = 'attributes.referentielAttributes.BRAND'
      expect(
        filterEvents().map(({ filterFields, subsetIds }) => [
          filterFields,
          subsetIds,
        ])
      ).toEqual([
        [BRAND, undefined],
        [BRAND, 'price_lower_500'],
        [BRAND, 'price_greater_1000'],
        [BRAND, undefined],
      ])
      // The brand picked by the visitor is not sent, only the field name.
      expect(JSON.stringify(filterEvents())).not.toContain('LG')
    } finally {
      plausibleConfig.enabled = previous.enabled
      if (previous.tracker) {
        Object.defineProperty(nuxtApp, '$plausible', previous.tracker)
      } else {
        delete nuxtApp.$plausible
      }
    }
  })

  // GOU-5368: the blog is in the fr-FR edition only.
  it.each([
    ['fr-BE', []],
    ['fr-FR', ['/blog/a', '/blog/b', '/blog/c']],
  ] as const)(
    'textes éditoriaux en %s : liens vers le blog %j',
    async (edition, blogLinks) => {
      const { locale } = useNuxtApp().$i18n
      const initialLocale = locale.value
      locale.value = edition
      category.subCategories.push(linkedSubCategory as never)
      try {
        const wrapper = await mountPage(linkedSubCategory.slug)
        const values = wrapper
          .findAllComponents({ name: 'MDC' })
          .map(mdc => String(mdc.props('value')))
          .join('\n')

        for (const text of ['guide A', 'guide B', 'guide C']) {
          expect(values).toContain(text)
        }
        expect(values).toContain('[catégorie](/televiseurs)')
        expect(values.match(/\/blog\/\w+/gu) ?? []).toEqual(blogLinks)
      } finally {
        // Unmounted first: the page does not re-render on the locale of the next test.
        mounted.splice(0).forEach(page => page.unmount())
        category.subCategories.pop()
        locale.value = initialLocale
      }
    }
  )

  // GOU-4911: the real drawer of Vuetify, which closes on every route change by default.
  describe('panneau de filtres sur mobile', () => {
    const drawerOpen = (wrapper: {
      find: (selector: string) => { classes: () => string[] }
    }) =>
      wrapper
        .find('.category-page__filters-drawer')
        .classes()
        .includes('v-navigation-drawer--active')

    const openDrawer = async () => {
      const wrapper = await mountSuspended(
        defineComponent(
          () => () => h(VLayout, () => h(CategoryPage, { slug: 'televiseurs' }))
        ),
        {
          route: '/televiseurs',
          global: { stubs: { VBottomSheet: true, VDialog: true } },
        }
      )
      mounted.push(wrapper)
      await flushPromises()
      await wrapper
        .find('[data-testid="results-toolbar-filter-button"]')
        .trigger('click')
      await vi.waitFor(() => expect(drawerOpen(wrapper)).toBe(true))
      return wrapper
    }
    const pickBrand = async (
      wrapper: Awaited<ReturnType<typeof openDrawer>>,
      terms: string[]
    ) => {
      const previousHash = useRouter().currentRoute.value.hash
      wrapper
        .findComponent({ name: 'CategoryFiltersSidebar' })
        .vm.$emit('update:filters', {
          filters: [
            {
              field: 'attributes.referentielAttributes.BRAND',
              operator: 'term',
              terms,
            },
          ],
        })
      // Each filter is a route change.
      await vi.waitFor(() =>
        expect(useRouter().currentRoute.value.hash).not.toBe(previousHash)
      )
      await flushPromises()
    }

    it('reste ouvert à chaque filtre, puis se ferme par « Appliquer les filtres »', async () => {
      const wrapper = await openDrawer()

      for (const terms of [['LG'], ['LG', 'SONY']]) {
        await pickBrand(wrapper, terms)
        expect(drawerOpen(wrapper), terms.join()).toBe(true)
      }

      wrapper
        .findComponent({ name: 'CategoryFiltersSidebar' })
        .vm.$emit('apply-mobile')
      await flushPromises()
      expect(drawerOpen(wrapper)).toBe(false)
    })

    it('se ferme par « Retour », sans changer de page, et par un lien vers une autre page', async () => {
      const wrapper = await openDrawer()
      // happy-dom does not go back: the state and the address of the previous entry, then the event.
      const state = {
        ...window.history.state,
        position: window.history.state.position - 1,
      }
      window.history.replaceState(state, '', '/')
      window.dispatchEvent(new PopStateEvent('popstate', { state }))
      await vi.waitFor(() => expect(drawerOpen(wrapper)).toBe(false))
      // The back only closes the drawer (GOU-5083).
      expect(useRouter().currentRoute.value.path).toBe('/televiseurs')

      await wrapper
        .find('[data-testid="results-toolbar-filter-button"]')
        .trigger('click')
      await vi.waitFor(() => expect(drawerOpen(wrapper)).toBe(true))
      await useRouter().push('/televiseurs/televiseur-55-pouces')
      await flushPromises()
      expect(drawerOpen(wrapper)).toBe(false)
    })
  })
})
