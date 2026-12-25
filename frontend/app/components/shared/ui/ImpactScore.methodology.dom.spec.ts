import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import ImpactScore from './ImpactScore.vue'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  missingWarn: false,
  messages: {
    'fr-FR': {
      product: {
        impact: { methodologyShort: 'Methodology', scoreName: 'Impact Score' },
      },
    },
  },
})

const mountScore = (props: Record<string, unknown> = {}) =>
  mount(ImpactScore, {
    props: { score: 12, max: 20, ...props },
    global: {
      plugins: [i18n],
      stubs: {
        'v-icon': true,
        CtaCard: true,
        NuxtLink: {
          props: ['to'],
          template: '<a class="nl" :href="to"><slot /></a>',
        },
        'v-btn': { props: ['to'], template: '<a :href="to"><slot /></a>' },
      },
    },
  })

describe('ImpactScore methodology link', () => {
  it('points to the vertical ecoscore page', () => {
    const w = mountScore({ verticalHomeUrl: 'climatiseurs' })
    expect(w.find('a').attributes('href')).toBe('/climatiseurs/ecoscore')
  })

  it('falls back to impact-score when the vertical is unknown', () => {
    const w = mountScore({ verticalHomeUrl: '' })
    expect(w.find('a').attributes('href')).toBe('/impact-score')
  })

  it('links the banner footer to the vertical ecoscore page', () => {
    const w = mountScore({ banner: true, verticalHomeUrl: 'climatiseurs' })
    expect(w.find('a.nl').attributes('href')).toBe('/climatiseurs/ecoscore')
    expect(w.find('a.nl').text()).toContain('Impact Score')
  })

  it('falls back to impact-score in the banner without vertical', () => {
    const w = mountScore({ banner: true })
    expect(w.find('a.nl').attributes('href')).toBe('/impact-score')
  })

  it('links the CTA card to the vertical ecoscore page', () => {
    const w = mountScore({ verticalHomeUrl: 'climatiseurs' })
    expect(w.find('.impact-score-panel__cta-card').attributes('to')).toBe(
      '/climatiseurs/ecoscore'
    )
  })

  it('falls back to impact-score on the CTA card without vertical', () => {
    const w = mountScore()
    expect(w.find('.impact-score-panel__cta-card').attributes('to')).toBe(
      '/impact-score'
    )
  })
})
