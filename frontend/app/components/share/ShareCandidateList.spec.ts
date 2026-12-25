import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import type { ShareCandidateDto } from '~~/shared/api-client'
import frFR from '../../../i18n/locales/fr-FR.json'
import ShareCandidateList from './ShareCandidateList.vue'

vi.mock('~/components/shared/ui/ImpactScore.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      name: 'ImpactScoreStub',
      setup: () => () => h('div', { class: 'impact-score-stub' }),
    }),
  }
})

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': frFR },
})

const CHIP = '[data-test="share-candidate-confidence"]'

// front-api sends null while no calibrated measure exists; the generated client
// turns it into undefined. Both are covered, null through the raw JSON shape.
const candidate = (confidence: number | null | undefined): ShareCandidateDto =>
  ({
    productId: '7332543734048',
    name: 'Lave-linge Electrolux',
    confidence,
  }) as ShareCandidateDto

const mountWith = (confidence: number | null | undefined) =>
  mountSuspended(ShareCandidateList, {
    props: { candidates: [candidate(confidence)] },
    global: { plugins: [i18n] },
  })

describe('ShareCandidateList confidence chip (GOU-4631)', () => {
  it.each([
    [0.86, 86],
    [0, 0],
    [1, 100],
  ])('shows %s as %s %% of confidence', async (confidence, percent) => {
    const chip = (await mountWith(confidence)).find(CHIP)

    expect(chip.exists()).toBe(true)
    expect(chip.text()).toBe(
      frFR.share.selection.confidence.replace('{value}', String(percent))
    )
  })

  // 87.5 is the raw Elasticsearch score seen on beta ("8750% de confiance").
  it.each([87.5, 1.01, -0.2, Number.NaN, null, undefined])(
    'shows no chip for %s, which is not a share between 0 and 1',
    async confidence => {
      const wrapper = await mountWith(confidence)

      expect(wrapper.find(CHIP).exists()).toBe(false)
      expect(wrapper.text()).not.toContain('confiance')
    }
  )

  it('keeps the candidates and their order without a chip', async () => {
    const wrapper = await mountSuspended(ShareCandidateList, {
      props: {
        candidates: [
          {
            productId: 'best',
            name: 'Electrolux EW6F5248G4',
            confidence: 87.5,
          },
          { productId: 'next', name: 'Electrolux EW7F3846HS' },
        ],
      },
      global: { plugins: [i18n] },
    })

    expect(
      wrapper.findAll('.share-candidates__name').map(name => name.text())
    ).toEqual(['Electrolux EW6F5248G4', 'Electrolux EW7F3846HS'])
    expect(wrapper.find(CHIP).exists()).toBe(false)
    expect(wrapper.text()).not.toContain('8750')
  })
})
