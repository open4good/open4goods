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

// GOU-4068: the ImpactScore panel of the product page names the rank in the
// category (V1 included), like the hero pill.

const i18n = createI18n<object, string>({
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
const mountPanel = (scores: ProductScoresDto) =>
  mount(ProductImpactEcoScoreCard, {
    props: {
      score,
      verticalTitle: 'televisions',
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
      positionLevel: resolvePanelPositionLevel(scores),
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
  it('V1 with a rank level: names the rank, not the thresholds', () => {
    const wrapper = mountPanel({ impactScore: status(1, 'fair') })
    expect(panelWord(wrapper)).toBe('Below the median')
    expect(
      wrapper.find('.impact-score-panel').classes('impact-score-panel--mid')
    ).toBe(true)
  })

  it('V1 without a rank level: no level word', () => {
    expect(panelWord(mountPanel({ impactScore: status(1) }))).toBeNull()
    expect(panelWord(mountPanel({}))).toBeNull()
  })

  it('V2: names the category of the comparison (GOU-5360)', () => {
    const wrapper = mountPanel({ impactScore: status(2, 'poor') })
    expect(wrapper.text()).toContain('in the televisions category')
  })

  it('V2: names the rank', () => {
    const wrapper = mountPanel({ impactScore: status(2, 'poor') })
    expect(panelWord(wrapper)).toBe('Among the lowest ranked')
  })
})

describe('ProductImpactEcoScoreCard reserved places (GOU-5744)', () => {
  const sentence = (
    placement: ProductImpactScoreStatusDto['placement'],
    realWeightCoverage: number
  ) => {
    const text = mountPanel({
      impactScore: { ...status(2, 'good'), placement, realWeightCoverage },
    }).find('[data-test="reserved-place"]')
    return text.exists() ? text.text() : null
  }

  it('says why the rank is not the one of the score, the weight rounded down', () => {
    expect(sentence('HELD_BACK', 0.795)).toContain(
      'make up 79% of the total weight'
    )
    expect(sentence('HELD_BACK', 0.795)).toMatch(/^Products with a lower score/)
    expect(sentence('RESERVED', 0.8)).toContain(
      'make up 80% of the total weight'
    )
  })

  it('says nothing when the rule does not move the product', () => {
    expect(sentence(undefined, 0.795)).toBeNull()
  })
})

describe('resolvePanelPositionLevel', () => {
  it('reads the rank level', () => {
    const scores = { impactScore: status(1, 'good') }
    expect(resolvePanelPositionLevel(scores)).toBe('good')
    expect(
      resolvePanelPositionLevel({ impactScore: status(1, 'insufficient') })
    ).toBeNull()
    expect(resolvePanelPositionLevel(null)).toBeNull()
  })
})
