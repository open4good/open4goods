import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import type { ShareCandidateDto } from '~~/shared/api-client'
import frFR from '../../../i18n/locales/fr-FR.json'
import ShareCandidateList from './ShareCandidateList.vue'
import ShareResolutionResultCard from './ShareResolutionResultCard.vue'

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

const frEur = (value: number) =>
  new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR' }).format(
    value
  )

// front-api sends `shortPrice` built on the server ("0.#"): "1067.9".
const candidate = (
  bestPrice: ShareCandidateDto['bestPrice']
): ShareCandidateDto => ({
  productId: '8806099005948',
  name: 'Téléviseur',
  bestPrice,
})

const priceOf = {
  list: async (dto: ShareCandidateDto) =>
    (
      await mountSuspended(ShareCandidateList, {
        props: { candidates: [dto] },
        global: { plugins: [i18n] },
      })
    )
      .get('.share-candidates__price-value')
      .text(),
  card: async (dto: ShareCandidateDto) =>
    (
      await mountSuspended(ShareResolutionResultCard, {
        props: { candidate: dto },
        global: { plugins: [i18n] },
      })
    )
      .get('.share-result__price')
      .text(),
}

describe.each(['list', 'card'] as const)('share %s price (GOU-4598)', view => {
  it('shows the French format of the product page, not the shortPrice', async () => {
    const text = await priceOf[view](
      candidate({ price: 1067.88, currency: 'EUR', shortPrice: '1067.9' })
    )

    expect(text).toContain(frEur(1067.88))
    expect(text).not.toContain('1067.9')
  })

  it('shows the no-price label without a numeric price', async () => {
    const text = await priceOf[view](
      candidate({ currency: 'EUR', shortPrice: '1067.9' })
    )

    expect(text).toContain(
      view === 'list' ? frFR.share.selection.noPrice : frFR.share.result.noPrice
    )
  })
})
