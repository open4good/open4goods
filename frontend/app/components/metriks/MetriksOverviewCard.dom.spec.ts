import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'

import frFR from '../../../i18n/locales/fr-FR.json'
import {
  relativeChange,
  type MetriksCardModel,
} from '~/utils/_metriks-overview'
import MetriksOverviewCard from './MetriksOverviewCard.vue'

const mountDelta = (
  deltaKind: MetriksCardModel['deltaKind'],
  delta: number | null
) =>
  mount(MetriksOverviewCard, {
    props: {
      card: {
        id: 'clicks',
        value: 1002,
        valueKind: 'count',
        previous: 1000,
        delta,
        deltaKind,
        provisional: false,
        failedSources: [],
        details: {},
      },
      failedSourceNames: '',
    },
    global: {
      plugins: [
        createI18n<object, string>({
          legacy: false,
          locale: 'fr-FR',
          messages: { 'fr-FR': frFR },
        }),
      ],
      stubs: { VCard: { template: '<div><slot /></div>' }, VChip: true },
    },
  }).find('[data-testid="metriks-delta"]')

describe('MetriksOverviewCard', () => {
  // Sign and tone follow the change shown, not the raw one (GOU-4845).
  it.each([
    ['percent', relativeChange(1002, 1000), '= 0 %', 'neutral'],
    ['percent', relativeChange(1000, 1002), '= 0 %', 'neutral'],
    ['percent', -0.002, '= 0 %', 'neutral'],
    ['percent', 0, '= 0 %', 'neutral'],
    ['percent', 0.005, '▲ +1 %', 'up'],
    ['percent', -0.005, '▼ -1 %', 'down'],
    ['percent', 0.08, '▲ +8 %', 'up'],
    ['percent', -0.08, '▼ -8 %', 'down'],
    ['money', 0.004, '= 0,00 €', 'neutral'],
    ['money', -0.004, '= 0,00 €', 'neutral'],
    ['money', 0.01, '▲ +0,01 €', 'up'],
    ['money', -0.01, '▼ -0,01 €', 'down'],
    ['money', 165, '▲ +165 €', 'up'],
    ['money', -165, '▼ -165 €', 'down'],
    ['count', 1, '▲ +1', 'up'],
    ['count', -1, '▼ -1', 'down'],
  ] as const)(
    'reads a %s change of %s as « %s », %s',
    (kind, change, text, tone) => {
      const delta = mountDelta(kind, change)
      // Intl writes French numbers with no-break spaces and, by version, a true minus sign.
      expect(delta.text().replace(/\s+/g, ' ').replace('−', '-')).toBe(text)
      expect(delta.classes()).toEqual([
        'metriks-card__delta',
        `metriks-card__delta--${tone}`,
      ])
    }
  )

  it('shows no change when it cannot be computed', () => {
    expect(mountDelta('percent', null).exists()).toBe(false)
  })
})
