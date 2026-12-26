import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import type { VerticalConfigDto } from '~~/shared/api-client'
import enUS from '../../../../i18n/locales/en-US.json'
import frFR from '../../../../i18n/locales/fr-FR.json'
import CategoryIllustratedGrid from './CategoryIllustratedGrid.vue'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': frFR },
})

const verticals = [
  {
    id: 'oven',
    enabled: true,
    order: 2,
    verticalHomeUrl: 'fours',
    verticalHomeTitle: 'Fours',
    mdiIcon: 'mdi-stove',
  },
  {
    id: 'tv',
    enabled: true,
    order: 1,
    verticalHomeUrl: 'televiseurs',
    verticalHomeTitle: 'Téléviseurs',
    imageSmall: '/images/verticals/tv-small.webp',
  },
  // Hidden launch: not rated yet.
  {
    id: 'smartphone',
    enabled: false,
    order: 0,
    verticalHomeUrl: 'smartphones',
    verticalHomeTitle: 'Smartphones',
  },
  // No home page: nothing to link to.
  { id: 'printer', enabled: true, verticalHomeTitle: 'Imprimantes' },
  // Fields trimmed by the search payload (`enabled` dropped): kept, last.
  {
    id: 'dishwasher',
    verticalHomeUrl: '/lave-vaisselle',
    verticalHomeTitle: 'Lave-vaisselle',
  },
] as VerticalConfigDto[]

const mountGrid = (props: {
  verticals: VerticalConfigDto[]
  ariaLabel?: string
  toMethodPages?: boolean
}) =>
  mountSuspended(CategoryIllustratedGrid, {
    props,
    global: { plugins: [i18n] },
  })

describe('CategoryIllustratedGrid', () => {
  it('renders one link per rated category, in the vertical order', async () => {
    const wrapper = await mountGrid({ verticals })

    const links = wrapper.findAll('a.category-illustrated-grid__card')
    expect(links.map(link => [link.attributes('href'), link.text()])).toEqual([
      ['/televiseurs', 'Téléviseurs'],
      ['/fours', 'Fours'],
      ['/lave-vaisselle', 'Lave-vaisselle'],
    ])
    expect(wrapper.findAll('li')).toHaveLength(3)
  })

  it('leaves out the categories that are not rated or have no page', async () => {
    const wrapper = await mountGrid({ verticals })

    expect(wrapper.text()).not.toContain('Smartphones')
    expect(wrapper.text()).not.toContain('Imprimantes')
    expect(wrapper.find('a[href="/smartphones"]').exists()).toBe(false)
  })

  it('shows the illustration, or the vertical icon without one, hidden from assistive technologies', async () => {
    const wrapper = await mountGrid({ verticals })

    const [tv, oven] = wrapper.findAll('.category-illustrated-grid__media')
    expect(tv!.attributes('aria-hidden')).toBe('true')
    const image = tv!.find('img')
    expect(image.attributes('src')).toBe('/images/verticals/tv-small.webp')
    expect(image.attributes('alt')).toBe('')
    expect(image.attributes('width')).toBe('72')
    expect(image.attributes('height')).toBe('72')
    expect(oven!.find('img').exists()).toBe(false)
    expect(oven!.find('.v-icon').exists()).toBe(true)
  })

  it('names the navigation landmark from the locale, or from the page', async () => {
    const wrapper = await mountGrid({ verticals })
    expect(wrapper.find('nav').attributes('aria-label')).toBe(
      'Catégories notées'
    )
    expect(enUS.components.categoryIllustratedGrid.ariaLabel).toBe(
      'Rated categories'
    )

    const labelled = await mountGrid({
      verticals,
      ariaLabel: 'Choisir une catégorie',
    })
    expect(labelled.find('nav').attributes('aria-label')).toBe(
      'Choisir une catégorie'
    )
  })

  it('links the method pages on request (GOU-5335)', async () => {
    const wrapper = await mountGrid({ verticals, toMethodPages: true })

    expect(wrapper.findAll('a').map(link => link.attributes('href'))).toEqual([
      '/televiseurs/ecoscore',
      '/fours/ecoscore',
      '/lave-vaisselle/ecoscore',
    ])
  })

  it('renders nothing without a rated category', async () => {
    const wrapper = await mountGrid({
      verticals: [verticals[2]!, verticals[3]!],
    })

    expect(wrapper.find('nav').exists()).toBe(false)
  })
})
