import type {
  MetriksLiveResponse,
  MetriksLiveTop,
} from '~~/shared/types/metriks-live'
import {
  buildOverviewCards,
  PERIOD_WINDOWS,
  ratio,
  relativeChange,
  type MetriksCardModel,
  type MetriksPeriod,
} from '~/utils/_metriks-overview'

/**
 * Traffic sub-page of /metriks (GOU-4576): visitors, visits and page views of the period against the period
 * before, in %, from the Plausible aggregates of `windows` (unique visitors do not add up day by day), and the
 * best sources and pages of the period. A window of a Plausible in error is `null`: unavailable, never 0.
 */

export const buildTrafficCards = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksCardModel[] => {
  const visitors = buildOverviewCards(live, period).find(
    card => card.id === 'visitors'
  )
  if (!visitors) throw new Error('metriks: no visitors card')
  const keys = PERIOD_WINDOWS[period]
  const current = live.windows[keys.current]
  const previous = live.windows[keys.previous]
  const card = (
    id: 'visits' | 'pageviews',
    details: MetriksCardModel['details']
  ): MetriksCardModel => {
    const value = current?.[id] ?? null
    const before = previous?.[id] ?? null
    return {
      ...visitors,
      id,
      value,
      previous: before,
      delta: relativeChange(value, before),
      details,
    }
  }
  const visits = current?.visits ?? null
  return [
    visitors,
    card('visits', { visitsPerVisitor: ratio(visits, visitors.value) }),
    card('pageviews', {
      pagesPerVisit: ratio(current?.pageviews ?? null, visits),
    }),
  ]
}

export interface MetriksTrafficTops {
  sources: MetriksLiveTop[] | null
  pages: MetriksLiveTop[] | null
}

/** Best sources (10) and pages (20) of the period, `null` when Plausible could not give them. */
export const trafficTops = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksTrafficTops => {
  const window = live.windows[PERIOD_WINDOWS[period].current]
  return {
    sources: window?.topSources ?? null,
    pages: window?.topPages ?? null,
  }
}
