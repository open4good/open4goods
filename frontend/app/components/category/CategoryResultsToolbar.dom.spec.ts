import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

import CategoryResultsToolbar from './CategoryResultsToolbar.vue'

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => key,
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
  const mountComponent = (
    slots: Record<string, () => unknown> = {},
    props: { showReopenButton?: boolean } = {}
  ) =>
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
        showFiltersButton: true,
        filtersCount: 2,
        activeFiltersCount: 2,
        ...props,
      },
      global: {
        stubs: {
          VBtn: VBtnStub,
          VBtnToggle: VBtnToggleStub,
          VSelect: VSelectStub,
          VTooltip: VTooltipStub,
          VIcon: VIconStub,
          VBadge: VBadgeStub,
          VChip: VChipStub,
          VProgressLinear: VProgressLinearStub,
          CategoryResultsCount: CategoryResultsCountStub,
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

  it('offers to reopen the collapsed column, only when asked to (GOU-5128)', async () => {
    const reopen = '[data-testid="results-toolbar-reopen-filters"]'
    expect(mountComponent().find(reopen).exists()).toBe(false)

    const wrapper = mountComponent({}, { showReopenButton: true })
    await wrapper.get(reopen).trigger('click')
    expect(wrapper.emitted('reopen-filters')).toHaveLength(1)
  })

  it('emits sort and view updates', async () => {
    const wrapper = mountComponent()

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

  it('leaves the count to the badge of the filters button while it shows (GOU-5646)', async () => {
    const wrapper = mountComponent()
    const chip = () =>
      wrapper.get('[data-testid="results-toolbar-active-count"]').classes()

    expect(chip()).toEqual(
      expect.arrayContaining(['d-none', 'd-lg-inline-flex'])
    )
    await wrapper.setProps({ desktopBreakpoint: 'md' })
    expect(chip()).toEqual(
      expect.arrayContaining(['d-none', 'd-md-inline-flex'])
    )
    await wrapper.setProps({ showFiltersButton: false })
    expect(chip()).not.toContain('d-none')
  })

  it('keeps the right section on mobile when it holds the active filters', () => {
    const wrapper = mountComponent({
      activeFilters: () => h('span', { class: 'active-filters-stub' }),
    })
    const section = wrapper.find('.category-results-toolbar__section--right')

    expect(section.classes()).not.toContain('d-none')
    expect(section.find('.active-filters-stub').exists()).toBe(true)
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

  it('renders filters, count and sort on one line, without search nor link (GOU-4708)', () => {
    const wrapper = mountComponent()

    expect(wrapper.find('input, a').exists()).toBe(false)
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
