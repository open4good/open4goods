import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'

import CategoryResultsToolbar from './CategoryResultsToolbar.vue'

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => key,
    locale: ref('fr-FR'),
  }),
}))

const resolveClassList = (value: unknown): string => {
  if (!value) {
    return ''
  }

  if (typeof value === 'string') {
    return value
  }

  if (Array.isArray(value)) {
    return value
      .map(entry => resolveClassList(entry))
      .filter(Boolean)
      .join(' ')
  }

  if (typeof value === 'object') {
    return Object.entries(value as Record<string, unknown>)
      .filter(([, active]) => Boolean(active))
      .map(([name]) => name)
      .join(' ')
  }

  return String(value)
}

const VBtnStub = defineComponent({
  name: 'VBtn',
  emits: ['click'],
  setup(_, { attrs, slots, emit }) {
    return () =>
      h(
        'button',
        {
          ...attrs,
          class: [
            'v-btn-stub',
            resolveClassList((attrs as Record<string, unknown>).class),
          ].join(' '),
          type: 'button',
          onClick: () => emit('click'),
        },
        slots.default?.()
      )
  },
})

const VBtnToggleStub = defineComponent({
  name: 'VBtnToggle',
  emits: ['update:modelValue'],
  setup(_, { attrs, slots }) {
    return () =>
      h(
        'div',
        {
          ...attrs,
          class: [
            'v-btn-toggle-stub',
            resolveClassList((attrs as Record<string, unknown>).class),
          ].join(' '),
        },
        slots.default?.()
      )
  },
})

const VSelectStub = defineComponent({
  name: 'VSelect',
  props: {
    modelValue: { type: String, default: null },
  },
  emits: ['update:modelValue'],
  setup(props, { attrs, emit }) {
    return () =>
      h('div', {
        ...attrs,
        class: [
          'v-select-stub',
          resolveClassList((attrs as Record<string, unknown>).class),
        ].join(' '),
        'data-model': props.modelValue ?? '',
        onClick: () => emit('update:modelValue', 'offersCount'),
      })
  },
})

const VTextFieldStub = defineComponent({
  name: 'VTextField',
  props: {
    modelValue: { type: String, default: '' },
  },
  emits: ['update:modelValue'],
  setup(props, { attrs, emit }) {
    return () =>
      h('input', {
        ...attrs,
        class: [
          'v-text-field-stub',
          resolveClassList((attrs as Record<string, unknown>).class),
        ].join(' '),
        value: props.modelValue,
        onInput: () => emit('update:modelValue', 'query'),
      })
  },
})

const VTooltipStub = defineComponent({
  name: 'VTooltip',
  setup(_, { slots }) {
    return () =>
      h('div', { class: 'v-tooltip-stub' }, slots.activator?.({ props: {} }))
  },
})

const VIconStub = defineComponent({
  name: 'VIcon',
  setup(_, { attrs }) {
    return () => h('span', { ...attrs, class: 'v-icon-stub' })
  },
})

const VBadgeStub = defineComponent({
  name: 'VBadge',
  setup(_, { attrs, slots }) {
    return () =>
      h('span', { ...attrs, class: 'v-badge-stub' }, slots.default?.())
  },
})

const VChipStub = defineComponent({
  name: 'VChip',
  setup(_, { attrs, slots }) {
    return () =>
      h('span', { ...attrs, class: 'v-chip-stub' }, slots.default?.())
  },
})

const VProgressLinearStub = defineComponent({
  name: 'VProgressLinear',
  setup(_, { attrs }) {
    return () => h('div', { ...attrs, class: 'v-progress-linear-stub' })
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: {
    to: { type: String, default: '' },
  },
  setup(props, { attrs, slots }) {
    return () => h('a', { ...attrs, href: props.to }, slots.default?.())
  },
})

const CategoryResultsCountStub = defineComponent({
  name: 'CategoryResultsCount',
  props: {
    count: { type: Number, default: 0 },
  },
  setup(props) {
    return () =>
      h('span', { class: 'category-results-count-stub' }, `${props.count}`)
  },
})

describe('CategoryResultsToolbar', () => {
  const mountComponent = (slots: Record<string, () => unknown> = {}) =>
    mount(CategoryResultsToolbar, {
      slots,
      props: {
        resultsCount: 12,
        viewMode: 'cards',
        sortItems: [
          { title: 'Price', value: 'price.minPrice.price' },
          { title: 'Offers', value: 'offersCount' },
        ],
        sortField: 'price.minPrice.price',
        sortOrder: 'desc',
        searchTerm: 'phone',
        showFiltersButton: true,
        filtersCount: 2,
        activeFiltersCount: 2,
      },
      global: {
        stubs: {
          VBtn: VBtnStub,
          VBtnToggle: VBtnToggleStub,
          VSelect: VSelectStub,
          VTextField: VTextFieldStub,
          VTooltip: VTooltipStub,
          VIcon: VIconStub,
          VBadge: VBadgeStub,
          VChip: VChipStub,
          VProgressLinear: VProgressLinearStub,
          CategoryResultsCount: CategoryResultsCountStub,
          NuxtLink: NuxtLinkStub,
        },
      },
    })

  it('emits filter toggle when the mobile filters button is clicked', async () => {
    const wrapper = mountComponent()

    await wrapper
      .find('[data-testid="results-toolbar-filter-button"]')
      .trigger('click')

    expect(wrapper.emitted('toggle-filters')).toHaveLength(1)
  })

  it('emits search, sort, and view updates', async () => {
    const wrapper = mountComponent()

    await wrapper.find('.v-text-field-stub').trigger('input')
    expect(wrapper.emitted('update:searchTerm')?.[0]).toEqual(['query'])

    await wrapper.find('.v-select-stub').trigger('click')
    expect(wrapper.emitted('update:sortField')?.[0]).toEqual(['offersCount'])

    const toggleButtons = wrapper.findAllComponents(VBtnToggleStub)
    const viewToggle = toggleButtons.find(
      toggle =>
        toggle.attributes()['data-testid'] === 'results-toolbar-view-toggle'
    )
    viewToggle?.vm.$emit('update:modelValue', 'table')
    expect(wrapper.emitted('update:viewMode')?.[0]).toEqual(['table'])

    const sortToggle = toggleButtons.find(
      toggle =>
        toggle.attributes()['data-testid'] === 'results-toolbar-sort-order'
    )
    sortToggle?.vm.$emit('update:modelValue', 'asc')
    expect(wrapper.emitted('update:sortOrder')?.[0]).toEqual(['asc'])
  })

  it('renders the mobile and desktop controls alike, the breakpoint shows one (GOU-3204)', async () => {
    const wrapper = mountComponent()
    const classesOf = (selector: string) =>
      wrapper
        .find(selector)
        .classes()
        .filter(name => name.startsWith('d-'))

    expect(classesOf('[data-testid="results-toolbar-filter-button"]')).toEqual([
      'd-lg-none',
    ])
    expect(classesOf('[data-testid="results-toolbar-view-toggle"]')).toEqual([
      'd-none',
      'd-lg-inline-flex',
    ])
    expect(classesOf('.category-results-toolbar__section--right')).toEqual([
      'd-none',
      'd-lg-flex',
    ])

    await wrapper.setProps({ desktopBreakpoint: 'md' })

    expect(classesOf('[data-testid="results-toolbar-filter-button"]')).toEqual([
      'd-md-none',
    ])
    expect(classesOf('[data-testid="results-toolbar-view-toggle"]')).toEqual([
      'd-none',
      'd-md-inline-flex',
    ])
  })

  it('keeps the right section on mobile when it holds the active filters', () => {
    const wrapper = mountComponent({
      activeFilters: () => h('span', { class: 'active-filters-stub' }),
    })
    const section = wrapper.find('.category-results-toolbar__section--right')

    expect(section.classes()).not.toContain('d-none')
    expect(section.find('.active-filters-stub').exists()).toBe(true)
  })

  it('links the sort control to the ranking and listing page (GOU-1995)', async () => {
    const wrapper = mountComponent()
    const link = wrapper.find('[data-testid="results-toolbar-ranking-link"]')

    expect(link.exists()).toBe(true)
    expect(link.attributes('href')).toBe('/classement-et-referencement')
    expect(link.text()).toContain('category.products.rankingPolicyLink')

    await wrapper.setProps({ showSort: false })

    expect(
      wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
    ).toBe(false)
  })

  it('renders active filter count and loading state', async () => {
    const wrapper = mountComponent()

    expect(
      wrapper.find('[data-testid="results-toolbar-active-count"]').text()
    ).toBe('2')

    expect(
      wrapper.find('[data-testid="results-toolbar-loading"]').exists()
    ).toBe(false)

    await wrapper.setProps({ loading: true })

    expect(
      wrapper.find('[data-testid="results-toolbar-loading"]').exists()
    ).toBe(true)
  })

  it('renders the default bar with its search field and ranking link', () => {
    const wrapper = mountComponent()

    expect(wrapper.classes()).not.toContain('category-results-toolbar--compact')
    expect(
      wrapper.find('[data-testid="results-toolbar-search-input"]').exists()
    ).toBe(true)
    expect(
      wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
    ).toBe(true)
  })

  it('renders the compact bar on one line without search nor ranking link (GOU-4708)', async () => {
    const wrapper = mountComponent()
    await wrapper.setProps({ compact: true })

    expect(wrapper.classes()).toContain('category-results-toolbar--compact')
    expect(
      wrapper.find('[data-testid="results-toolbar-search-input"]').exists()
    ).toBe(false)
    expect(
      wrapper.find('.category-results-toolbar__section--center').exists()
    ).toBe(false)
    expect(
      wrapper.find('[data-testid="results-toolbar-ranking-link"]').exists()
    ).toBe(false)

    const left = wrapper.find('.category-results-toolbar__section--left')
    expect(
      left.find('[data-testid="results-toolbar-filter-button"]').exists()
    ).toBe(true)
    expect(left.find('.category-results-count-stub').text()).toBe('12')
    expect(
      left.find('[data-testid="results-toolbar-sort-select"]').exists()
    ).toBe(true)
  })
})
