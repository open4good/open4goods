import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import type { VerticalConfigDto } from '~~/shared/api-client'
import HomeBannerSection from './HomeBannerSection.vue'

const verticals = [
  {
    id: 'tv',
    enabled: true,
    order: 1,
    verticalHomeUrl: 'televiseurs',
    verticalHomeTitle: 'Téléviseurs',
  },
] as VerticalConfigDto[]

const mountBanner = (searchQuery = '', rated = verticals) =>
  mountSuspended(HomeBannerSection, {
    props: { searchQuery, minSuggestionQueryLength: 2, verticals: rated },
    attachTo: document.body,
  })

// Home banner of the DA phase 4, lot 7a (GOU-4978).
describe('HomeBannerSection', () => {
  it('shows the slogan, one sentence, the search with scan, then the rated categories', async () => {
    const wrapper = await mountBanner()

    expect(wrapper.get('h1').text()).toBe('Acheter mieux. Sans dépenser plus.')
    expect(wrapper.findAll('p').map(text => text.text())).toEqual([
      "Le comparateur qui note l'impact environnemental de l'électroménager et de la tech.",
    ])
    const order = wrapper
      .findAll('h1, form[role="search"], h2, .category-illustrated-grid')
      .map(node => node.element.tagName)
    expect(order).toEqual(['H1', 'FORM', 'H2', 'NAV'])
    expect(
      wrapper.find('form [data-test="search-scanner-button"]').exists()
    ).toBe(true)
    expect(wrapper.get('.category-illustrated-grid a').text()).toBe(
      'Téléviseurs'
    )

    wrapper.unmount()
  })

  it.each<[string, VerticalConfigDto[]]>([
    ['an empty list', []],
    [
      'only categories the grid leaves out',
      [
        { ...verticals[0]!, enabled: false },
        { ...verticals[0]!, verticalHomeUrl: ' / ' },
        { ...verticals[0]!, verticalHomeTitle: ' ' },
      ],
    ],
  ])('shows neither the card nor its heading with %s', async (_, rated) => {
    const wrapper = await mountBanner('', rated)

    expect(wrapper.find('form[role="search"]').exists()).toBe(true)
    expect(wrapper.find('h2').exists()).toBe(false)
    expect(wrapper.find('.home-banner__categories').exists()).toBe(false)

    wrapper.unmount()
  })

  // Same trap as the current hero: VField cancels the click of a button inside it (GOU-4146).
  it('submits the search from its named button', async () => {
    const wrapper = await mountBanner('four')
    const fieldClick = vi.fn()
    wrapper.get('.v-field').element.addEventListener('click', fieldClick)

    const button = wrapper.get('button.home-banner__submit')
    expect(button.attributes('type')).toBe('submit')
    expect(button.attributes('aria-label')).toBe('Lancer la recherche')
    await button.trigger('click')

    expect(fieldClick).not.toHaveBeenCalled()
    expect(wrapper.emitted('submit')).toHaveLength(1)

    wrapper.unmount()
  })
})
