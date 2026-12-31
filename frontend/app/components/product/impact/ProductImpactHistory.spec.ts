import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import type { EChartsOption, LineSeriesOption } from 'echarts'
import { afterEach, describe, expect, it, vi } from 'vitest'
import fixture from '~~/tests/ci/fixtures/product-dishwasher-impact-score-history.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import type { ImpactScoreHistory } from '~~/shared/api-client'
import ProductImpactHistory from './ProductImpactHistory.vue'

vi.mock('vue-echarts', () => ({
  default: { name: 'VueECharts', props: ['option'], render: () => null },
}))

const twoVersions = fixture.body as ImpactScoreHistory
const texts = frFR.components.impactScore.history

let gtin = 1000
const mountHistory = async (history: ImpactScoreHistory | Error) => {
  const fetchMock = vi.fn(async () => {
    if (history instanceof Error) throw history
    return history
  })
  vi.stubGlobal('$fetch', fetchMock)
  const { $i18n } = useNuxtApp()
  $i18n.setLocaleMessage($i18n.locale.value, frFR)
  const wrapper = await mountSuspended(ProductImpactHistory, {
    // One key of useAsyncData per case.
    props: { gtin: String(++gtin), itemsLabel: 'lave-vaisselle' },
  })
  await flushPromises()
  return { wrapper, fetchMock }
}

describe('ProductImpactHistory', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('says the new version changed the score, then draws one line per version when opened', async () => {
    const { wrapper, fetchMock } = await mountHistory(twoVersions)

    expect(wrapper.get('.impact-history__sentence').text()).toBe(
      "Note passée de 12,4 à 11,8 le 19 janvier 2027 : la méthode est passée en version 3. Le produit n'a pas changé."
    )
    expect(wrapper.findComponent({ name: 'VueECharts' }).exists()).toBe(false)
    expect(fetchMock).toHaveBeenCalledTimes(1)

    await wrapper.get('button').trigger('click')
    await vi.waitFor(() =>
      expect(wrapper.findComponent({ name: 'VueECharts' }).exists()).toBe(true)
    )
    const option = wrapper
      .getComponent({ name: 'VueECharts' })
      .props('option') as EChartsOption
    const scores = (option.series as LineSeriesOption[]).map(series =>
      (series.data as [number, number][]).map(([, score]) => score)
    )
    expect(scores).toEqual([
      [12.6, 12.4],
      [11.8, 11.8, 11.8],
    ])
    expect(wrapper.text()).toContain(texts.versionBreak)
    expect(wrapper.get('a').attributes('href')).toBe('/impact-score/versions')
  })

  it('shows the sentence alone under three points in the current version', async () => {
    const { wrapper } = await mountHistory({
      ...twoVersions,
      points: twoVersions.points.slice(0, 4),
    })

    expect(wrapper.text()).toContain('la méthode est passée en version 3')
    expect(wrapper.find('button').exists()).toBe(false)
  })

  it('tells a corrected product data and a score that did not move', async () => {
    const corrected = await mountHistory({
      ...twoVersions,
      lastChange: { ...twoVersions.lastChange!, cause: 'PRODUCT_DATA' },
    })
    expect(corrected.wrapper.get('.impact-history__sentence').text()).toBe(
      'Note passée de 12,4 à 11,8 le 19 janvier 2027 : une donnée du produit a été corrigée.'
    )

    const steady = await mountHistory({
      points: twoVersions.points.slice(0, 1),
      noteSince: '2027-01-01',
      lastChange: undefined,
    })
    expect(steady.wrapper.get('.impact-history__sentence').text()).toBe(
      'Note inchangée depuis le 1er janvier 2027.'
    )
  })

  it('gives no reason when the scale moved, and nothing at all without history', async () => {
    const lastChange = { ...twoVersions.lastChange!, cause: 'UNKNOWN' as const }
    const moved = await mountHistory({ ...twoVersions, lastChange })
    expect(moved.wrapper.find('.impact-history__sentence').exists()).toBe(false)
    expect(moved.wrapper.find('button').exists()).toBe(true)

    for (const history of [{ points: [] }, new Error('504')]) {
      const { wrapper } = await mountHistory(history)
      expect(wrapper.find('section').exists()).toBe(false)
    }
  })
})
