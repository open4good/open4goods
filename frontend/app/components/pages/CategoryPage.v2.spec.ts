import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { VLayout } from 'vuetify/components'
import { flushPromises } from '@vue/test-utils'
import { useNuxtApp, useRouter, useRuntimeConfig } from '#app'
import CategoryPage from './CategoryPage.vue'
import { buildCategoryHash } from '~/utils/_category-filter-state'
import { renderedHeadTags } from '~/tests/head-tags'

// GOU-4714: category and sub-category pages of the DA phase 4, lot 4b, behind categoryPagesV2Enabled.
const csrfFetchMock = vi.hoisted(() => vi.fn())

const category = {
  id: 'tv',
  verticalHomeUrl: 'televiseurs',
  verticalHomeTitle: 'Téléviseurs',
  verticalHomeDescription: 'Bienvenue dans notre rubrique téléviseurs.',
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
const asyncData = (key: string) => {
  if (key.startsWith('category-products')) return products
  if (key.startsWith('category-hub')) return null
  return category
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

const mountPage = async (
  enabled: boolean,
  subCategorySlug: string | null = null,
  hash = ''
) => {
  const config = useRuntimeConfig().public
  config.categoryPagesV2Enabled = enabled
  try {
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
  } finally {
    config.categoryPagesV2Enabled = false
  }
}

// The Impact Score sort shows the "not rated" notice; it refetches the products after a 250 ms debounce.
const sortByImpactScore = async (wrapper: { vm: unknown }) => {
  ;(wrapper.vm as { sortField: string }).sortField = 'scores.ECOSCORE.value'
  await new Promise(resolve => setTimeout(resolve, 300))
  await flushPromises()
}

describe('CategoryPage, categoryPagesV2Enabled (GOU-4714)', () => {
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

  it('éteint, garde la barre, les filtres rapides et l’avis de la DA v1', async () => {
    const wrapper = await mountPage(false)

    expect(wrapper.find('.category-page--v2').exists()).toBe(false)
    expect(wrapper.find('.category-fast-filters--compact').exists()).toBe(false)
    expect(
      wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
    ).toBe(true)
    expect(wrapper.find(NOTE).exists()).toBe(false)

    await sortByImpactScore(wrapper)
    expect(wrapper.find('.category-page__not-rated-notice').exists()).toBe(true)
  })

  it('allumé, compacte la barre et les filtres rapides, et met la note de classement et l’avis « non notés » sous la liste', async () => {
    const wrapper = await mountPage(true)

    expect(wrapper.find('.category-page--v2').exists()).toBe(true)
    expect(wrapper.find('.category-results-toolbar--compact').exists()).toBe(
      true
    )
    // Choice of 20/12: no list search, on mobile and desktop.
    expect(
      wrapper.find('[data-testid="results-toolbar-search-input"]').exists()
    ).toBe(false)
    expect(
      wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
    ).toBe(false)
    expect(wrapper.find('.category-fast-filters--compact').exists()).toBe(true)
    // The intro stays in the banner (MDC renders it from the mocked async data: its slot only is checked here).
    expect(wrapper.find('.page-banner__intro').exists()).toBe(true)

    expect(wrapper.get(NOTE).attributes('href')).toBe(
      '/classement-et-referencement'
    )
    // As on the search page v2: list, pagination, then the note (GOU-4817).
    const order = wrapper
      .findAll(`.list-product-grid, .category-pagination, ${NOTE}`)
      .map(element =>
        element.classes('list-product-grid')
          ? 'grid'
          : element.classes('category-pagination')
            ? 'pagination'
            : 'note'
      )
    expect(order).toEqual(['grid', 'pagination', 'note'])

    await sortByImpactScore(wrapper)
    expect(wrapper.find('.category-page__not-rated-notice').exists()).toBe(
      false
    )
    expect(wrapper.get('.category-results-note__notice').text()).toBe(
      'Les produits non notés sont affichés après les produits notés.'
    )
  })

  // GOU-4817: v2 has no list search, the term of an older link is dropped; the rest of the hash still applies.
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

    it('éteint, le reprend', async () => {
      const wrapper = await mountPage(false, null, hash)
      const vm = wrapper.vm as unknown as {
        searchTerm: string
        viewMode: string
      }

      expect(vm.viewMode).toBe('table')
      expect(vm.searchTerm).toBe('oled')
      expect(await searchQueries()).toContain('oled')
    })

    it('allumé, l’ignore et ne filtre pas la liste', async () => {
      const wrapper = await mountPage(true, null, hash)
      const vm = wrapper.vm as unknown as {
        searchTerm: string
        viewMode: string
      }

      expect(vm.viewMode).toBe('table')
      expect(vm.searchTerm).toBe('')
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
      const wrapper = await mountPage(false, null, sortHash(MODEL))
      const sorts = await sentSorts()

      expect((wrapper.vm as unknown as { viewMode: string }).viewMode).toBe(
        'table'
      )
      expect(sorts.length).toBeGreaterThan(0)
      sorts.forEach(sort => expect(sort).toEqual(DEFAULT_SORT))
    })

    it('y revient aussi quand le lien est ouvert dans la page, sans ajouter d’entrée à l’historique', async () => {
      await mountPage(false)
      await sentSorts()
      csrfFetchMock.mockClear()
      const push = vi.spyOn(useRouter(), 'push')
      const replace = vi.spyOn(useRouter(), 'replace')

      window.location.hash = sortHash(MODEL)
      window.dispatchEvent(new Event('hashchange'))
      await vi.waitFor(() => expect(csrfFetchMock).toHaveBeenCalled(), 2000)
      const sorts = await sentSorts()

      expect(sorts.length).toBeGreaterThan(0)
      sorts.forEach(sort => expect(sort).toEqual(DEFAULT_SORT))
      expect(replace).toHaveBeenCalled()
      expect(push).not.toHaveBeenCalled()
      push.mockRestore()
      replace.mockRestore()
    })

    it('garde un champ triable', async () => {
      await mountPage(false, null, sortHash(PRICE))

      expect(await sentSorts()).toContainEqual([{ field: PRICE, order: 'asc' }])
    })
  })

  it('allumé, sur une sous-catégorie, garde tout le fil d’Ariane dans la page et dans le JSON-LD', async () => {
    const wrapper = await mountPage(true, 'televiseur-55-pouces')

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

  // GOU-4915: the block was rendered twice under 1280 px, and closing a chip removed every value of the field.
  it('affiche un seul bloc de filtres actifs et ne retire que la valeur fermée', async () => {
    const BRAND = 'attributes.referentielAttributes.BRAND'
    const wrapper = await mountPage(
      false,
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

    it('se ferme par « Retour » et par un lien vers une autre page', async () => {
      const wrapper = await openDrawer()
      window.dispatchEvent(new PopStateEvent('popstate'))
      await flushPromises()
      expect(drawerOpen(wrapper)).toBe(false)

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
