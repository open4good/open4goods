import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { mount } from '@vue/test-utils'
import { defineComponent, h, nextTick } from 'vue'
import type { PropType } from 'vue'
import { createVuetify } from 'vuetify'
import { VRangeSlider } from 'vuetify/components/VRangeSlider'
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  Filter,
} from '~~/shared/api-client'

import CategoryFilterCompetition from './CategoryFilterCompetition.vue'
import CategoryFilterNumeric from './CategoryFilterNumeric.vue'

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: () => '',
  }),
}))

const createI18nPlugin = () =>
  createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: { 'fr-FR': { 'category.filters.rangeAriaSuffix': 'range' } },
  })

const RangeSliderStub = defineComponent({
  name: 'RangeSliderStub',
  props: {
    modelValue: {
      type: Array as PropType<number[]>,
      default: () => [0, 0],
    },
  },
  emits: ['update:modelValue', 'end'],
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'v-range-slider-stub' }, [
        slots['thumb-label']?.({ modelValue: props.modelValue }),
      ])
  },
})

const mountComponent = (filter: Filter) => {
  const aggregation: AggregationResponseDto = {
    min: 0,
    max: 10,
    buckets: [],
  }

  const field: FieldMetadataDto = {
    mapping: 'weight',
    title: 'Weight',
  }

  const i18n = createI18nPlugin()

  return mount(CategoryFilterNumeric, {
    props: {
      field,
      aggregation,
      modelValue: filter,
    },
    global: {
      plugins: [i18n],
      stubs: {
        ClientOnly: defineComponent({
          name: 'ClientOnlyStub',
          setup(_, { slots }) {
            return () => slots.default?.()
          },
        }),
        VueECharts: defineComponent({
          name: 'VueEChartsStub',
          setup() {
            return () => h('div', { class: 'echarts-stub' })
          },
        }),
        'v-range-slider': RangeSliderStub,
      },
    },
  })
}

describe('CategoryFilterNumeric', () => {
  it('displays the range label with at most one decimal', () => {
    const filter: Filter = {
      field: 'weight',
      operator: 'range',
      min: 1.234,
      max: 5.678,
    }

    const wrapper = mountComponent(filter)
    expect(wrapper.find('.category-filter-numeric__range').text()).toBe(
      '1,2 kg → 5,7 kg'
    )
  })
})

// The real Vuetify slider: both defects came from its events and its rounding.
describe('CategoryFilterNumeric, real slider', () => {
  const buckets = (from: number, to: number, step: number) =>
    Array.from({ length: Math.floor((to - from) / step) + 1 }, (_, index) => ({
      key: String(from + index * step),
      to: from + (index + 1) * step,
      count: 5,
    }))
  const baseline: AggregationResponseDto = {
    min: 50,
    max: 180,
    buckets: buckets(50, 170, 10),
  }

  const mountSlider = (
    props: Record<string, unknown> = {},
    component:
      | typeof CategoryFilterNumeric
      | typeof CategoryFilterCompetition = CategoryFilterNumeric
  ) =>
    mount(component as typeof CategoryFilterNumeric, {
      attachTo: document.body,
      props: {
        field: { mapping: 'hz', title: 'Hz' } as FieldMetadataDto,
        aggregation: baseline,
        baselineAggregation: baseline,
        modelValue: null,
        ...props,
      },
      global: {
        plugins: [
          createI18nPlugin(),
          createVuetify({ components: { VRangeSlider } }),
        ],
      },
    })
  type Wrapper = ReturnType<typeof mountSlider>

  const range = (field: string, min: number, max: number): Filter => ({
    field,
    operator: 'range',
    min,
    max,
  })
  const thumb = (wrapper: Wrapper, index: number) =>
    wrapper.findAll('[role="slider"]')[index]!
  const thumbValues = (wrapper: Wrapper) =>
    wrapper
      .findAll('[role="slider"]')
      .map(item => Number(item.attributes('aria-valuenow')))
  const emitted = (wrapper: Wrapper) =>
    (wrapper.emitted('update:modelValue') ?? []).map(([filter]) => filter)
  const press = async (wrapper: Wrapper, index: number, ...keys: string[]) => {
    for (const key of keys) {
      await thumb(wrapper, index).trigger('keydown', { key })
    }
  }
  /** Drags a thumb to a value, on a track 1 000 px wide. */
  const drag = async (
    wrapper: Wrapper,
    index: number,
    ratio: number
  ): Promise<void> => {
    const track = wrapper.find('.v-slider-track').element
    vi.spyOn(track, 'getBoundingClientRect').mockReturnValue(
      new DOMRect(0, 0, 1000, 2)
    )
    const [low, high] = [0, 1].map(item => {
      const element = thumb(wrapper, item).element as HTMLElement
      const left =
        parseFloat(
          element.style.getPropertyValue('--v-slider-thumb-position')
        ) * 10
      vi.spyOn(element, 'getBoundingClientRect').mockReturnValue(
        new DOMRect(left, 0, 0, 0)
      )
      return left
    })
    await thumb(wrapper, index).trigger('mousedown', {
      button: 0,
      clientX: index === 0 ? low : high,
    })
    const to = { clientX: ratio * 1000, bubbles: true }
    window.dispatchEvent(new MouseEvent('mousemove', to))
    await nextTick()
    window.dispatchEvent(new MouseEvent('mouseup', to))
    await nextTick()
  }

  let wrapper: Wrapper
  beforeEach(() => {
    vi.useFakeTimers()
  })
  afterEach(() => {
    wrapper.unmount()
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  it('groups several key presses into one filter', async () => {
    wrapper = mountSlider()
    await press(wrapper, 0, 'ArrowRight', 'ArrowRight', 'ArrowRight')
    expect(thumbValues(wrapper)).toEqual([80, 180])
    expect(emitted(wrapper)).toEqual([])

    vi.advanceTimersByTime(1000)
    expect(emitted(wrapper)).toEqual([range('hz', 80, 180)])
  })

  it('handles Home, End and the page keys, without crossing the thumbs', async () => {
    wrapper = mountSlider({ modelValue: range('hz', 80, 120) })
    await press(wrapper, 0, 'End')
    expect(thumbValues(wrapper)).toEqual([120, 120])
    await press(wrapper, 0, 'Home')
    await press(wrapper, 1, 'PageUp', 'ArrowLeft')
    expect(thumbValues(wrapper)).toEqual([50, 170])
  })

  it('sends the pending value on Enter and when the focus leaves, once', async () => {
    wrapper = mountSlider()
    await press(wrapper, 0, 'ArrowRight', 'Enter')
    expect(emitted(wrapper)).toEqual([range('hz', 60, 180)])

    await press(wrapper, 0, 'ArrowRight')
    await thumb(wrapper, 0).trigger('focusout', {
      relatedTarget: thumb(wrapper, 1).element,
    })
    expect(emitted(wrapper)).toHaveLength(1)
    await thumb(wrapper, 1).trigger('focusout')
    vi.advanceTimersByTime(1000)
    expect(emitted(wrapper)).toEqual([
      range('hz', 60, 180),
      range('hz', 70, 180),
    ])
  })

  it('drops the pending value after a reset, a click on a bar or an unmount', async () => {
    wrapper = mountSlider({ modelValue: range('hz', 80, 120) })
    await press(wrapper, 0, 'ArrowRight')
    await wrapper.setProps({ modelValue: null })
    vi.advanceTimersByTime(1000)
    expect(emitted(wrapper)).toEqual([])
    expect(thumbValues(wrapper)).toEqual([50, 180])

    await press(wrapper, 0, 'ArrowRight')
    await wrapper
      .findAll('.category-filter-numeric__spark-bar')[5]!
      .trigger('click')
    vi.advanceTimersByTime(1000)
    expect(emitted(wrapper)).toEqual([range('hz', 100, 110)])

    // The wrapper forgets its events when unmounted: listen from outside
    const onUpdate = vi.fn()
    await wrapper.setProps({ 'onUpdate:modelValue': onUpdate })
    await press(wrapper, 0, 'ArrowLeft')
    wrapper.unmount()
    vi.advanceTimersByTime(1000)
    expect(onUpdate).not.toHaveBeenCalled()
  })

  it('keeps thumb, label and filter equal once the list is filtered', async () => {
    wrapper = mountSlider()
    // 100 is at 50 / 130 of the track; released slightly off the grid
    await drag(wrapper, 0, 52 / 130)
    vi.advanceTimersByTime(1000)
    const filter = range('hz', 100, 180)
    expect(emitted(wrapper)).toEqual([filter])

    // The filtered list has other buckets: 100, 122, 144…
    await wrapper.setProps({
      modelValue: filter,
      aggregation: { min: 100, max: 180, buckets: buckets(100, 170, 22) },
    })
    expect(thumbValues(wrapper)).toEqual([100, 180])
    expect(wrapper.find('.category-filter-numeric__range').text()).toBe(
      '100 → 180'
    )
    await press(wrapper, 0, 'ArrowRight')
    expect(thumbValues(wrapper)).toEqual([110, 180])
  })

  it('shows as is a filter present at mount and off the grid', async () => {
    wrapper = mountSlider({ modelValue: range('hz', 73, 144) })
    expect(thumbValues(wrapper)).toEqual([73, 144])

    // The other bound does not move
    await press(wrapper, 0, 'ArrowRight', 'Enter')
    expect(emitted(wrapper)).toEqual([range('hz', 80, 144)])
  })

  it('keeps the filter when the bounds change', async () => {
    wrapper = mountSlider({ modelValue: range('hz', 80, 120) })
    await wrapper.setProps({
      baselineAggregation: { ...baseline, min: 40, max: 200 },
    })
    expect(thumbValues(wrapper)).toEqual([80, 120])
  })

  it('keeps an exact price while its thumb does not move', async () => {
    const prices = { min: 53, max: 1024, buckets: buckets(53, 1000, 100) }
    wrapper = mountSlider({
      field: { mapping: 'price.minPrice.price', title: 'Prix' },
      aggregation: prices,
      baselineAggregation: prices,
      modelValue: range('price.minPrice.price', 333, 1024),
    })
    await press(wrapper, 1, 'ArrowLeft', 'Enter')
    expect(emitted(wrapper)).toEqual([range('price.minPrice.price', 333, 995)])
  })

  it('works through the competition filter without coherent bands', async () => {
    const offers = { min: 5, max: 9, buckets: buckets(5, 9, 1) }
    wrapper = mountSlider(
      {
        field: { mapping: 'offersCount', title: 'Offres' },
        aggregation: offers,
        baselineAggregation: offers,
      },
      CategoryFilterCompetition
    )
    await press(wrapper, 0, 'ArrowRight', 'ArrowRight')
    vi.advanceTimersByTime(1000)
    expect(emitted(wrapper)).toEqual([range('offersCount', 7, 9)])
  })
})
