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

const mountBanner = (searchQuery = '') =>
  mountSuspended(HomeBannerSection, {
    props: { searchQuery, minSuggestionQueryLength: 2, verticals },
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
