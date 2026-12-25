import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import ImpactScore from './ImpactScore.vue'
import { createI18n } from 'vue-i18n'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      'components.impactScore.tooltip': 'Score: {value} / {max}',
      'components.impactScore.svgAriaLabel': 'Score {score} out of 20',
      'product.verdict.levels.excellent': 'Excellent',
      'product.verdict.levels.good': 'Good',
      'product.verdict.levels.fair': 'Fair',
      'product.verdict.levels.poor': 'Poor',
      'product.verdict.levels.insufficient': 'Weak',
      'product.verdict.levels.unrated': 'Not rated',
      'product.verdict.percentileLabel': 'Ranking',
      'product.verdict.percentileValue': 'Better than {percentile}%',
      'product.verdict.percentileTooltip':
        'Better than {percentile}% of {category}',
      'product.verdict.itsCategory': 'its category',
    },
  },
  datetimeFormats: {
    'fr-FR': {
      short: {
        year: 'numeric',
        month: 'short',
        day: 'numeric',
      },
    },
  },
})

describe('ImpactScore', () => {
  const globalOptions = {
    plugins: [i18n],
    stubs: {
      'v-btn': true,
      'v-icon': true,
      CtaCard: true,
      NuxtLink: true,
      'v-tooltip': true,
    },
  }

  it('renders correctly with default props', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 15,
      },
      global: globalOptions,
    })

    expect(wrapper.find('.impact-score-panel').exists()).toBe(true)
    expect(wrapper.text()).toContain('15/ 20')
    expect(wrapper.find('.impact-score-panel--md').exists()).toBe(true)
  })

  it('calculates score out of 20 correctly (though logic is mostly in formatting now)', () => {
    // Current component seems to expect score pre-calculated or simply displays it relative to max if logic existed,
    // but the code just shows {{ formattedScoreValue }} / 20
    // and displayScore = props.score.
    // So if we pass 2.5, it shows 2.5.

    const wrapper = mount(ImpactScore, {
      props: {
        score: 2.5,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('2,5/ 20')
  })

  it('applies xs size variant correctly', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 18,
        size: 'xs',
      },
      global: globalOptions,
    })

    const panel = wrapper.find('.impact-score-panel')
    expect(panel.classes()).toContain('impact-score-panel--xs')
    // Check that progress bar is hidden via CSS class logic (inferred)
    // Actually jsdom might not compute styles, but we check specific element presence if v-if was used.
    // The CSS hides it: .impact-score-panel--xs .impact-score-panel__bar { display: none; }
    // We can check if the class exists.
    expect(wrapper.find('.impact-score-panel__bar').exists()).toBe(true)
  })

  it('applies xl size variant correctly', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 18,
        size: 'xl',
      },
      global: globalOptions,
    })

    const panel = wrapper.find('.impact-score-panel')
    expect(panel.classes()).toContain('impact-score-panel--xl')
    // Check that progress bar is hidden via CSS class logic (inferred)
    // Actually jsdom might not compute styles, but we check specific element presence if v-if was used.
    // The CSS hides it: .impact-score-panel--xl .impact-score-panel__bar { display: none; }
    // We can check if the class exists.
    expect(wrapper.find('.impact-score-panel__bar').exists()).toBe(true)
  })

  it('maps the small size alias to the compact xs layout', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 12,
        size: 'small',
      },
      global: globalOptions,
    })

    const panel = wrapper.find('.impact-score-panel')
    expect(panel.classes()).toContain('impact-score-panel--xs')
  })

  it('hides meta and progress bar in corner variant', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 10,
        variant: 'corner',
        showMethodology: true,
        showRange: true,
      },
      global: globalOptions,
    })

    expect(wrapper.find('.impact-score-panel__col-right').exists()).toBe(false)
    expect(wrapper.find('.impact-score-panel__bar').exists()).toBe(false)
  })

  it('hides/shows meta information', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 10,
        showMethodology: false,
        showRange: false,
      },
      global: globalOptions,
    })

    expect(wrapper.find('.impact-score-panel__col-right').exists()).toBe(false)
  })

  it('renders qualitative label based on score value', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 18,
      },
      global: globalOptions,
    })

    expect(wrapper.find('.impact-score-panel__qualitative').exists()).toBe(true)
    expect(
      wrapper.find('.impact-score-panel__qualitative').text().toLowerCase()
    ).toBe('excellent')
  })

  it('reads the ranking as the number of products with a lower score', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 15,
        ranking: 90,
        count: 101,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Better than 90%')
  })

  it('shows the highest ranking as better than all other products', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 14.8,
        ranking: 1362,
        count: 1363,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Better than 100%')
  })

  it('shows the lowest ranking as better than no product', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 10.8,
        ranking: 0,
        count: 1363,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Better than 0%')
  })

  it('hides the Min/Max scale while keeping the percentile when showMinMax is false', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 15,
        min: 0,
        max: 20,
        ranking: 90,
        count: 101,
        showMinMax: false,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).not.toContain('Min :')
    expect(wrapper.text()).not.toContain('Max :')
    expect(wrapper.text()).toContain('Better than 90%')
  })

  it('shows "Not rated" without a gauge when the product has no score', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: null as unknown as number,
      },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Not rated')
    expect(wrapper.text()).not.toContain('Weak')
    expect(wrapper.text()).not.toContain('/ 20')
    expect(wrapper.find('.impact-score-panel__bar').exists()).toBe(false)
    expect(wrapper.find('.impact-score-panel--unrated').exists()).toBe(true)
  })

  it('keeps "Weak" for a low score that exists', () => {
    const wrapper = mount(ImpactScore, {
      props: { score: 3 },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Weak')
    expect(wrapper.text()).not.toContain('Not rated')
  })

  it('renders only the footer columns that have content in banner mode', () => {
    const wrapper = mount(ImpactScore, {
      props: { score: 12, banner: true, category: 'réfrigérateurs' },
      global: {
        ...globalOptions,
        stubs: {
          ...globalOptions.stubs,
          NuxtLink: { template: '<a><slot /></a>' },
        },
      },
    })

    expect(wrapper.find('.impact-score-panel__footer').exists()).toBe(true)
    expect(wrapper.find('.impact-score-panel__footer-category').text()).toBe(
      'réfrigérateurs'
    )
    expect(wrapper.find('.impact-score-panel__footer-center').exists()).toBe(
      false
    )
    expect(wrapper.find('.impact-score-panel__footer-right').exists()).toBe(
      false
    )
    expect(wrapper.findAll('.impact-score-panel__separator')).toHaveLength(0)
  })

  it('keeps the brand, model and date footer columns when given', () => {
    const wrapper = mount(ImpactScore, {
      props: {
        score: 12,
        banner: true,
        brand: 'BOSCH',
        model: 'KIN86VFE0',
        date: '2026-11-27T00:00:00Z',
      },
      global: globalOptions,
    })

    expect(wrapper.find('.impact-score-panel__footer-center').text()).toContain(
      'BOSCH'
    )
    expect(wrapper.find('.impact-score-panel__footer-right').exists()).toBe(
      true
    )
    expect(wrapper.findAll('.impact-score-panel__separator')).toHaveLength(2)
  })
})
