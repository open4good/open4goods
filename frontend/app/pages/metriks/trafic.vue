<script setup lang="ts">
/**
 * /metriks/trafic (GOU-4576, plan of GOU-4553): visitors, visits and page views of the period against the
 * period before (Plausible aggregates, change in %), visitors per day, then the best sources and pages of the
 * period, read live from api (`/api/metriks/live`).
 */
import type { MetriksLiveTop } from '~~/shared/types/metriks-live'
import {
  dailySeries,
  excludedVisits,
  failedSourcesOfMeasure,
} from '~/utils/_metriks-overview'
import { buildTrafficCards, trafficTops } from '~/utils/_metriks-traffic'
import {
  formatCount,
  sitePath,
  type MetriksTableRow,
} from '~/utils/_metriks-format'
import {
  useMetriksAccess,
  useMetriksLive,
  useMetriksPeriod,
  useMetriksSourceNames,
} from '~/composables/useMetriksLive'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, locale } = useI18n()

useHead({
  title: t('metriks.traffic.seo.title'),
  meta: [
    { name: 'description', content: t('metriks.traffic.seo.description') },
  ],
})

const isAdmin = useMetriksAccess()
const { period } = useMetriksPeriod()
const { data: live, status, refresh } = useMetriksLive(isAdmin)
const { sourceNames } = useMetriksSourceNames()

const excluded = computed(() =>
  live.value ? excludedVisits(live.value, period.value) : null
)

const cards = computed(() =>
  live.value ? buildTrafficCards(live.value, period.value) : []
)

const visitorsPerDay = computed(() =>
  live.value ? dailySeries(live.value, period.value, 'visitors') : []
)

const failedTraffic = computed(() =>
  live.value ? sourceNames(failedSourcesOfMeasure(live.value, 'visitors')) : ''
)

const tops = computed(() =>
  live.value ? trafficTops(live.value, period.value) : null
)

const topColumns = (first: 'source' | 'page') =>
  [first, 'visitors', 'visits', 'pageviews'].map((key, index) => ({
    label: t(`metriks.traffic.tops.columns.${key}`),
    numeric: index > 0,
  }))

const topRows = (
  rows: MetriksLiveTop[] | null | undefined,
  linked: boolean
): MetriksTableRow[] =>
  (rows ?? []).map(row => ({
    key: row.key,
    label: row.key,
    href: linked ? sitePath(row.key) : null,
    cells: [row.visitors, row.visits, row.pageviews].map(value =>
      formatCount(value, locale.value)
    ),
  }))

const unavailable = computed(() =>
  t('metriks.unavailableSources', {
    sources: failedTraffic.value || sourceNames(['plausible']),
  })
)
</script>

<template>
  <MetriksShell :live="live ?? null" :status="status" @retry="refresh()">
    <section
      class="metriks-traffic__cards"
      :aria-label="t('metriks.overview.cardsLabel')"
    >
      <MetriksOverviewCard
        v-for="card in cards"
        :key="card.id"
        :card="card"
        :failed-source-names="sourceNames(card.failedSources)"
      />
    </section>

    <MetriksExcludedVisits :visits="excluded" />

    <MetriksDailyChart
      :key="`visitors-${period}`"
      class="metriks-traffic__chart"
      :title="t('metriks.overview.charts.visitors')"
      :points="visitorsPerDay"
      kind="count"
      :failed-source-names="failedTraffic"
      :height="256"
    />

    <div class="metriks-traffic__tops">
      <MetriksTable
        data-testid="metriks-top-sources"
        :title="t('metriks.traffic.tops.sources')"
        :columns="topColumns('source')"
        :rows="topRows(tops?.sources, false)"
        :unavailable="tops?.sources ? null : unavailable"
        :empty="t('metriks.traffic.tops.empty')"
      />
      <MetriksTable
        data-testid="metriks-top-pages"
        :title="t('metriks.traffic.tops.pages')"
        :columns="topColumns('page')"
        :rows="topRows(tops?.pages, true)"
        :unavailable="tops?.pages ? null : unavailable"
        :empty="t('metriks.traffic.tops.empty')"
      />
    </div>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-traffic__cards,
.metriks-traffic__tops
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)

.metriks-traffic__cards,
.metriks-traffic__chart
  margin-bottom: var(--space-16, 16px)

@media (min-width: 600px)
  .metriks-traffic__cards
    grid-template-columns: repeat(3, minmax(0, 1fr))

@media (min-width: 960px)
  .metriks-traffic__tops
    grid-template-columns: repeat(2, minmax(0, 1fr))
</style>
