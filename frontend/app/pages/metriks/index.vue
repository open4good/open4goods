<script setup lang="ts">
/**
 * /metriks — overview (GOU-4575, maquette of GOU-4553): commissions générées, sales, outbound clicks and
 * visitors over yesterday, 7 or 28 days, read live from api (`/api/metriks/live`, cached one hour there).
 * The detail lives in the sub-pages of the tabs.
 */
import {
  buildOverviewCards,
  dailySeries,
  failedSourcesOfMeasure,
  type MetriksDailyMeasure,
} from '~/utils/_metriks-overview'
import {
  useMetriksAccess,
  useMetriksLive,
  useMetriksPeriod,
} from '~/composables/useMetriksLive'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t } = useI18n()

useHead({
  title: t('metriks.seo.title'),
  meta: [{ name: 'description', content: t('metriks.seo.description') }],
})

const isAdmin = useMetriksAccess()
const { period } = useMetriksPeriod()
const { data: live, error, status, refresh } = useMetriksLive(isAdmin)

/** Proper names of the sources; the outbound clicks and « other » are translated. */
const SOURCE_NAMES: Record<string, string> = {
  plausible: 'Plausible',
  awin: 'Awin',
  effiliation: 'Effiliation',
  kwanko: 'Kwanko',
  tradetracker: 'TradeTracker',
  timeone: 'TimeOne',
  materielnet: 'Materiel.net',
  amazon: 'Amazon',
}

const sourceNames = (ids: string[]): string =>
  ids
    .map(id =>
      id === 'clicks' || id === 'other'
        ? t(`metriks.sources.${id}`)
        : (SOURCE_NAMES[id] ?? id)
    )
    .join(', ')

const cards = computed(() =>
  live.value ? buildOverviewCards(live.value, period.value) : []
)

const CHARTS: Array<{ measure: MetriksDailyMeasure; kind: 'money' | 'count' }> =
  [
    { measure: 'visitors', kind: 'count' },
    { measure: 'commissions', kind: 'money' },
    { measure: 'clicks', kind: 'count' },
  ]

const charts = computed(() => {
  const response = live.value
  if (!response) return []
  return CHARTS.map(chart => ({
    ...chart,
    title: t(`metriks.overview.charts.${chart.measure}`),
    points: dailySeries(response, period.value, chart.measure),
    failedSourceNames: sourceNames(
      failedSourcesOfMeasure(response, chart.measure)
    ),
  }))
})

const mainChart = computed(() => charts.value[0] ?? null)
const sideCharts = computed(() => charts.value.slice(1))
</script>

<template>
  <MetriksShell :live="live ?? null">
    <div
      v-if="status === 'pending' || (status === 'idle' && !live)"
      class="metriks-overview__loading"
    >
      <v-progress-circular
        indeterminate
        size="40"
        color="primary"
        :aria-label="t('metriks.loading')"
      />
    </div>

    <v-alert
      v-else-if="error || !live"
      color="state-error-bg"
      variant="flat"
      class="mb-4"
      data-testid="metriks-load-error"
    >
      {{ t('metriks.loadError') }}
      <template #append>
        <v-btn variant="text" @click="refresh()">{{
          t('metriks.retry')
        }}</v-btn>
      </template>
    </v-alert>

    <template v-else>
      <section
        class="metriks-overview__cards"
        :aria-label="t('metriks.overview.cardsLabel')"
      >
        <MetriksOverviewCard
          v-for="card in cards"
          :key="card.id"
          :card="card"
          :failed-source-names="sourceNames(card.failedSources)"
        />
      </section>

      <section class="metriks-overview__charts">
        <MetriksDailyChart
          v-if="mainChart"
          :key="`${mainChart.measure}-${period}`"
          :title="mainChart.title"
          :points="mainChart.points"
          :kind="mainChart.kind"
          :failed-source-names="mainChart.failedSourceNames"
          :height="256"
        />
        <div class="metriks-overview__side-charts">
          <MetriksDailyChart
            v-for="chart in sideCharts"
            :key="`${chart.measure}-${period}`"
            :title="chart.title"
            :points="chart.points"
            :kind="chart.kind"
            :failed-source-names="chart.failedSourceNames"
            :height="88"
            compact
          />
        </div>
      </section>

      <p class="metriks-overview__note text-body-small">
        {{ t('metriks.overview.note') }}
      </p>
    </template>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-overview__loading
  display: flex
  justify-content: center
  padding: var(--space-48, 48px) 0

.metriks-overview__cards
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)
  margin-bottom: var(--space-16, 16px)

.metriks-overview__charts
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)

.metriks-overview__side-charts
  display: grid
  gap: var(--space-16, 16px)

.metriks-overview__note
  color: rgb(var(--v-theme-text-tertiary))
  margin-top: var(--space-16, 16px)

@media (min-width: 600px)
  .metriks-overview__cards
    grid-template-columns: repeat(2, minmax(0, 1fr))

@media (min-width: 960px)
  // Four cards on one line, the first one twice as wide (maquette).
  .metriks-overview__cards
    grid-template-columns: 2fr repeat(3, minmax(0, 1fr))

  .metriks-overview__charts
    grid-template-columns: minmax(0, 2fr) minmax(0, 1fr)
</style>
