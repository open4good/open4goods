import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { clearNuxtData, useNuxtApp, useRuntimeConfig } from '#imports'
import { flushPromises } from '@vue/test-utils'
import { beforeAll, afterEach, beforeEach, describe, expect, it } from 'vitest'
import enUS from '../../../i18n/locales/en-US'
import CategoriesPage from './index.vue'

// GOU-4715: /categories of the DA phase 4, lot 4a, behind categoryPagesV2Enabled.
const vertical = (
  id: string,
  verticalHomeUrl: string | undefined,
  verticalHomeTitle: string,
  order: number,
  enabled = true
) => ({
  googleCategoryId: order,
  title: verticalHomeTitle,
  slug: id,
  path: `maison/${id}`,
  hasVertical: true,
  vertical: { id, enabled, order, verticalHomeUrl, verticalHomeTitle },
})

const NAVIGATION = {
  category: { googleCategoryId: 0, title: 'root', slug: '', path: '' },
  breadcrumbs: [],
  childCategories: [
    {
      googleCategoryId: 536,
      title: 'Maison et jardin',
      slug: 'maison-et-jardin',
      path: 'maison-et-jardin',
      hasVerticals: true,
    },
  ],
  descendantVerticals: [
    vertical('oven', 'fours', 'Fours', 2),
    vertical('tv', 'televiseurs', 'Téléviseurs', 1),
    // Hidden launch, and a vertical without home page: neither is a rated category of the grid.
    vertical('wine-cooler', 'caves-a-vin', 'Caves à vin', 3, false),
    vertical('printer', undefined, 'Imprimantes', 4),
  ],
}

const mounted: Array<{ unmount: () => void }> = []

const mountPage = async (enabled: boolean, navigation = NAVIGATION) => {
  const config = useRuntimeConfig().public
  const previous = config.categoryPagesV2Enabled
  config.categoryPagesV2Enabled = enabled
  registerEndpoint('/api/categories/navigation', () => navigation)
  clearNuxtData(['category-navigation-root'])
  try {
    const wrapper = await mountSuspended(CategoriesPage, {
      route: '/categories',
    })
    await flushPromises()
    mounted.push(wrapper)
    return wrapper
  } finally {
    config.categoryPagesV2Enabled = previous
  }
}

const gridLinks = (wrapper: Awaited<ReturnType<typeof mountPage>>) =>
  wrapper
    .findAll('[data-testid="categories-rated"] a')
    .map(link => link.attributes('href'))

afterEach(() => {
  mounted.splice(0).forEach(wrapper => wrapper.unmount())
})

describe('/categories, categoryPagesV2Enabled (GOU-4715)', () => {
  it('renders the white banner with the count of the rated categories, then their grid over the browse grid', async () => {
    const wrapper = await mountPage(true)

    const banner = wrapper.find('[data-testid="page-banner"]')
    expect(banner.classes()).toContain('page-banner--plain')
    expect(banner.find('h1').text()).toBe('Catégories de produits')
    const meta = banner.find('.page-banner__meta')
    expect(meta.text()).toBe('2 catégories notées')
    expect(meta.attributes('aria-live')).toBe('polite')
    expect(banner.find('[role="search"] input').exists()).toBe(true)
    expect(wrapper.find('.category-navigation-hero').exists()).toBe(false)

    const rated = wrapper.find('[data-testid="categories-rated"]')
    expect(rated.find('h2').text()).toBe('Catégories notées')
    expect(gridLinks(wrapper)).toEqual(['/televiseurs', '/fours'])
    // "Parcourir les catégories" follows the grid, unchanged.
    const html = wrapper.html()
    expect(html.indexOf('data-testid="categories-rated"')).toBeLessThan(
      html.indexOf('category-navigation-grid')
    )
    expect(wrapper.find('.category-navigation-grid h2').text()).toBe(
      'Parcourir les catégories'
    )
  })

  it('filters the grid with the category search of the banner', async () => {
    const wrapper = await mountPage(true)
    const input = wrapper.find('[data-testid="page-banner"] input')

    await input.setValue('four')
    await flushPromises()
    expect(gridLinks(wrapper)).toEqual(['/fours'])

    await input.setValue('zzqxwvk')
    await flushPromises()
    expect(wrapper.find('[data-testid="categories-rated"]').exists()).toBe(
      false
    )
  })

  // GOU-4833: the rated categories without search, else every category the search finds, each counted once.
  describe.each([
    {
      locale: 'fr-FR',
      rated: '2 catégories notées',
      oneRated: '1 catégorie notée',
      one: '1 résultat',
      many: '3 résultats',
      none: 'Aucun résultat',
    },
    {
      locale: 'en-US',
      rated: '2 rated categories',
      oneRated: '1 rated category',
      one: '1 result',
      many: '3 results',
      none: 'No results',
    },
  ] as const)(
    'announced meta ($locale)',
    ({ locale, rated, oneRated, one, many, none }) => {
      // The app starts in a hook of the test environment: not available before it.
      let i18n: {
        locale: { value: string }
        setLocaleMessage: (locale: string, messages: unknown) => void
      }
      let previous: string

      beforeAll(() => {
        i18n = useNuxtApp().$i18n as unknown as typeof i18n
        previous = i18n.locale.value
      })

      beforeEach(() => {
        i18n.setLocaleMessage('en-US', enUS)
        i18n.locale.value = locale
      })
      afterEach(() => {
        i18n.locale.value = previous
      })

      it('counts the rated categories without search, what the search finds otherwise', async () => {
        const wrapper = await mountPage(true)
        const input = wrapper.find('[data-testid="page-banner"] input')
        const meta = () => wrapper.find('.page-banner__meta').text()
        const search = async (term: string) => {
          await input.setValue(term)
          await flushPromises()
          return meta()
        }

        expect(meta()).toBe(rated)
        // A rated category, in the grid and in the highlights: one category.
        expect(await search('four')).toBe(one)
        // Only a category that is not rated.
        expect(await search('maison et jardin')).toBe(one)
        expect(gridLinks(wrapper)).toEqual([])
        expect(wrapper.findAll('.category-navigation-grid__card')).toHaveLength(
          1
        )
        // Two rated and one not ("Fours", "Téléviseurs", "Caves à vin").
        expect(await search('v')).toBe(many)
        // A vertical without home page is shown nowhere.
        expect(await search('imprimantes')).toBe(none)
        expect(await search('zzqxwvk')).toBe(none)
        // Spaces alone are no search.
        expect(await search('  ')).toBe(rated)
      })

      it('agrees with a single rated category', async () => {
        const wrapper = await mountPage(true, {
          ...NAVIGATION,
          descendantVerticals: NAVIGATION.descendantVerticals.slice(0, 1),
        })

        expect(wrapper.find('.page-banner__meta').text()).toBe(oneRated)
      })
    }
  )

  it('keeps the current page with the flag off', async () => {
    const wrapper = await mountPage(false)

    expect(wrapper.find('.category-navigation-hero').exists()).toBe(true)
    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="categories-rated"]').exists()).toBe(
      false
    )
    expect(wrapper.find('.category-navigation-grid').exists()).toBe(true)
  })
})
