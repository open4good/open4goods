import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { h } from 'vue'
import type { Component } from 'vue'

import SearchResultGroup from './SearchResultGroup.vue'

const createStub = (tag: string): Component => ({
  inheritAttrs: false,
  setup(_props, { attrs, slots }) {
    return () => h(tag, attrs, slots.default?.())
  },
})

const NuxtLinkStub: Component = {
  inheritAttrs: false,
  props: {
    to: {
      type: [String, Object],
      default: '#',
    },
    ariaLabel: {
      type: String,
      default: undefined,
    },
  },
  setup(props, { slots, attrs }) {
    const href = typeof props.to === 'string' ? props.to : '#'

    return () =>
      h(
        'a',
        {
          ...attrs,
          href,
          'aria-label': props.ariaLabel,
        },
        slots.default?.()
      )
  },
}

const ListProductGridStub = createStub('div')

type SearchResultGroupProps = InstanceType<typeof SearchResultGroup>['$props']

const emptyProducts: SearchResultGroupProps['products'] = []

const mountGroup = (props: SearchResultGroupProps) =>
  mount(SearchResultGroup, {
    props,
    global: {
      stubs: {
        ListProductGrid: ListProductGridStub,
        NuxtLink: NuxtLinkStub,
        VIcon: createStub('span'),
      },
    },
  })

describe('SearchResultGroup', () => {
  it('renders the title, count and navigation link', () => {
    const wrapper = mountGroup({
      title: 'Coffee makers',
      products: emptyProducts,
      countLabel: '4 produits',
      verticalHomeUrl: '/cafetieres',
      categoryLinkLabel: 'Accéder à la catégorie',
      categoryLinkAria: 'Accéder à la catégorie Cafetières',
    })

    expect(wrapper.find('h2').text()).toBe('Coffee makers')
    expect(wrapper.find('.search-result-group__count').text()).toBe(
      '4 produits'
    )

    const link = wrapper.get('[data-test="search-result-group-link"]')
    expect(link.attributes('href')).toBe('/cafetieres')
    expect(link.attributes('aria-label')).toBe(
      'Accéder à la catégorie Cafetières'
    )
    expect(link.text()).toContain('Accéder à la catégorie')
  })

  it('does not render the link when no category URL is provided', () => {
    const wrapper = mountGroup({
      title: 'Mixers',
      products: emptyProducts,
      countLabel: '2 produits',
      verticalHomeUrl: null,
      categoryLinkLabel: 'Voir la catégorie',
    })

    expect(
      wrapper.find('[data-test="search-result-group-link"]').exists()
    ).toBe(false)
  })

  // GOU-4544: the accessories render the list cards B and send `list-product-click` like the other groups.
  it('renders the list card grid with the search tracking', () => {
    const products = [
      { gtin: 1 },
      { gtin: 2 },
    ] as SearchResultGroupProps['products']
    const wrapper = mountGroup({ title: 'Accessoires', products })

    const grid = wrapper.findComponent(ListProductGridStub)
    expect(grid.exists()).toBe(true)
    expect(grid.attributes('class')).toContain('search-result-group__grid')
    expect(grid.vm.$attrs.products).toEqual(products)
    expect(grid.vm.$attrs['list-tracking']).toEqual({ pageType: 'search' })
  })

  it('omits the count block when no label is provided', () => {
    const wrapper = mountGroup({
      title: 'Grinders',
      products: emptyProducts,
      verticalHomeUrl: '/grinders',
      categoryLinkLabel: 'Browse this category',
    })

    expect(wrapper.find('.search-result-group__count').exists()).toBe(false)
  })

  // GOU-4709: one-line header of the search results v2, with the category sent by list-product-click.
  it('renders the compact header on one line and tracks the category', () => {
    const wrapper = mountGroup({
      title: 'Lave-linge',
      products: emptyProducts,
      countLabel: '8 produits',
      verticalHomeUrl: '/lave-linge',
      categoryLinkLabel: 'Voir la catégorie',
      categoryLinkAria: 'Voir la catégorie Lave-linge',
      vertical: 'washing-machine',
      compact: true,
    })

    expect(wrapper.classes()).toContain('search-result-group--compact')
    expect(wrapper.find('.search-result-group__header').exists()).toBe(false)
    const bar = wrapper.get('header.search-result-group__bar')
    expect(bar.element.children).toHaveLength(3)
    expect(bar.get('h2').text()).toBe('Lave-linge')
    expect(bar.get('.search-result-group__bar-count').text()).toBe('8 produits')
    const link = bar.get('[data-test="search-result-group-link"]')
    expect(link.text()).toBe('Voir la catégorie')
    expect(link.attributes('href')).toBe('/lave-linge')
    expect(link.attributes('aria-label')).toBe('Voir la catégorie Lave-linge')
    expect(
      wrapper.findComponent(ListProductGridStub).vm.$attrs['list-tracking']
    ).toEqual({ pageType: 'search', vertical: 'washing-machine' })
  })
})
