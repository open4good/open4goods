import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import ProductImpactEcoScoreCard from './ProductImpactEcoScoreCard.vue'
import type { ScoreView } from './impact-types'
import enUS from '~~/i18n/locales/en-US.json'
import {
  resolveImpactScoreV2,
  resolvePanelPositionLevel,
} from '~/utils/_impact-score-v2'
import type {
  ProductImpactScoreStatusDto,
  ProductScoresDto,
} from '~~/shared/api-client'

// GOU-4068: with designV1Enabled the ImpactScore panel of the product page
// names the rank in the category (V1 included), like the hero pill.

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': enUS },
})

// 15/20 is "Good" on the fixed V1 thresholds.
const score: ScoreView = {
  id: 'ECOSCORE',
  label: 'Eco score',
  relativeValue: 15,
  value: 15,
  absoluteValue: null,
}

const status = (
  version: number,
  level?: string
): ProductImpactScoreStatusDto => ({
  status: 'RATED',
  currentMethodologyVersion: version,
  methodologyVersion: version,
  ratedCount: 120,
  betterThanPercent: 40,
  level,
})

// Same wiring as ProductPage → ProductImpactSection → the card.
const mountPanel = (scores: ProductScoresDto, designV1Enabled: boolean) =>
  mount(ProductImpactEcoScoreCard, {
    props: {
      score,
      showRadar: true,
      radarAxes: [
        { id: '1', name: 'A', attributeValue: null },
        { id: '2', name: 'B', attributeValue: null },
        { id: '3', name: 'C', attributeValue: null },
      ],
      chartSeries: [
        {
          label: 'S',
          values: [],
          lineColor: '',
          areaColor: '',
          symbolColor: '',
        },
      ],
      impactStatus: resolveImpactScoreV2(scores),
      positionLevel: resolvePanelPositionLevel(scores, designV1Enabled),
    },
    global: {
      plugins: [i18n],
      stubs: {
        ProductImpactRadarChart: true,
        ProductImpactDetailsTable: true,
        CtaCard: true,
        NuxtLink: { template: '<a><slot /></a>' },
        'v-row': { template: '<div><slot /></div>' },
        'v-col': { template: '<div><slot /></div>' },
        'v-icon': true,
        'v-btn': true,
        'v-tooltip': true,
      },
    },
  })

const panelWord = (wrapper: ReturnType<typeof mountPanel>) => {
  const word = wrapper.find('.impact-score-panel__qualitative')
  return word.exists() ? word.text() : null
}

describe('ProductImpactEcoScoreCard level word', () => {
  it('flag on, V1 with a rank level: names the rank, not the thresholds', () => {
    const wrapper = mountPanel({ impactScore: status(1, 'fair') }, true)
    expect(panelWord(wrapper)).toBe('Below the median')
    expect(
      wrapper.find('.impact-score-panel').classes('impact-score-panel--mid')
    ).toBe(true)
  })

  it('flag on, V1 without a rank level: no level word', () => {
    expect(panelWord(mountPanel({ impactScore: status(1) }, true))).toBeNull()
    expect(panelWord(mountPanel({}, true))).toBeNull()
  })

  it('flag on, V2: names the rank', () => {
    const wrapper = mountPanel({ impactScore: status(2, 'poor') }, true)
    expect(panelWord(wrapper)).toBe('Among the lowest ranked')
  })

  it('flag off, V1: keeps the fixed threshold word', () => {
    const wrapper = mountPanel({ impactScore: status(1, 'fair') }, false)
    expect(panelWord(wrapper)).toBe('Good')
    expect(
      wrapper.find('.impact-score-panel').classes('impact-score-panel--high')
    ).toBe(true)
  })

  it('flag off, V2: keeps the rank word', () => {
    const wrapper = mountPanel({ impactScore: status(2, 'excellent') }, false)
    expect(panelWord(wrapper)).toBe('Among the best ranked')
  })
})

describe('resolvePanelPositionLevel', () => {
  it('reads the rank level only with the flag on', () => {
    const scores = { impactScore: status(1, 'good') }
    expect(resolvePanelPositionLevel(scores, true)).toBe('good')
    expect(resolvePanelPositionLevel(scores, false)).toBeUndefined()
    expect(
      resolvePanelPositionLevel(
        { impactScore: status(1, 'insufficient') },
        true
      )
    ).toBeNull()
    expect(resolvePanelPositionLevel(null, true)).toBeNull()
  })
})
