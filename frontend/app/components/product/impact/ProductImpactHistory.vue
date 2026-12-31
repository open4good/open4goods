<template>
  <section
    v-if="sentence || summary?.hasCurve"
    class="impact-history"
    :aria-labelledby="titleId"
    data-testid="impact-history"
  >
    <h3 :id="titleId" class="impact-history__title text-body-large">
      {{ t('components.impactScore.history.title') }}
    </h3>
    <p v-if="sentence" class="impact-history__sentence text-body-medium">
      {{ sentence }}
    </p>

    <template v-if="summary?.hasCurve">
      <v-btn
        variant="text"
        color="action-secondary"
        min-height="44"
        class="impact-history__toggle px-2"
        :append-icon="open ? 'mdi-chevron-up' : 'mdi-chevron-down'"
        :aria-expanded="open"
        :aria-controls="curveId"
        @click="toggle"
      >
        {{
          t(
            open
              ? 'components.impactScore.history.hideCurve'
              : 'components.impactScore.history.showCurve'
          )
        }}
      </v-btn>
      <div :id="curveId">
        <template v-if="open">
          <p v-if="failed" role="alert">
            {{ t('buyingGuide.widget.loadError') }}
          </p>
          <div
            v-else
            class="impact-history__chart"
            role="img"
            :aria-labelledby="titleId"
          >
            <VueECharts v-if="points.length" :option="chartOption" autoresize />
          </div>
          <p class="impact-history__note text-body-small">
            {{ t('components.impactScore.history.versionBreak') }}
            <NuxtLink :to="versionsPath" class="impact-history__link">
              {{ t('impactScorePage.history.link') }}
            </NuxtLink>
          </p>
        </template>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
/**
 * ImpactScore of a product over time (GOU-5827): one sentence on the last change, then a folded curve. The page carries
 * the sentence only; the points and ECharts load when the curve is opened. Scores of two versions of the method do not
 * compare: one line per period of a version, never a line from one to the next.
 */
import type { EChartsOption, LineSeriesOption } from 'echarts'
import type {
  ImpactScoreHistory,
  ImpactScoreHistoryPoint,
} from '~~/shared/api-client'
import { formatLocalizedDay } from '~~/shared/utils/localized-day'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import { useChartColors } from '~/composables/useChartColors'
import { ensureECharts } from '~/utils/echarts-loader'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'

/** Under this number of weekly points since the last change of version, the sentence stands alone. */
const MIN_CURVE_POINTS = 3

const props = defineProps<{
  gtin: string
  /** Plural name of the category items, e.g. "téléviseurs". */
  itemsLabel: string
}>()

const { t, n, locale } = useI18n()
const { chartColor } = useChartColors()
const titleId = `impact-history-${useId()}`
const curveId = `${titleId}-curve`
const versionsPath = computed(() =>
  resolveLocalizedRoutePath('/impact-score/versions', locale.value)
)

/**
 * Points between two changes of version, oldest first. A version that comes back (2, 3, then 2) opens a new segment:
 * its two periods must not be joined across the other version.
 */
const splitByVersion = (all: ImpactScoreHistoryPoint[]) => {
  const result: ImpactScoreHistoryPoint[][] = []
  for (const point of all) {
    const segment = result.at(-1)
    if (segment?.[0]?.methodologyVersion === point.methodologyVersion)
      segment.push(point)
    else result.push([point])
  }
  return result
}

const fetchHistory = () =>
  $fetch<ImpactScoreHistory>(
    `/api/products/${props.gtin}/impact-score-history`,
    { retry: 0 }
  )

const { data: summary } = useAsyncData(
  `impact-score-history:${props.gtin}`,
  async () => {
    try {
      const { points, noteSince, lastChange } = await fetchHistory()
      return {
        noteSince,
        lastChange,
        hasCurve:
          (splitByVersion(points).at(-1)?.length ?? 0) >= MIN_CURVE_POINTS,
      }
    } catch {
      // Optional block: the page shows nothing rather than an error.
      return null
    }
  },
  { getCachedData: getLazyHydrationCachedData }
)

const formatNote = (value: number) =>
  n(value, { minimumFractionDigits: 1, maximumFractionDigits: 1 })
/** Noon, so that the day is the same in every time zone of Europe. */
const timeOf = (day: string) => Date.parse(`${day}T12:00:00Z`)
const formatDay = (day: string) =>
  formatLocalizedDay(timeOf(day), locale.value, {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  })

const sentence = computed(() => {
  const { noteSince, lastChange } = summary.value ?? {}
  if (!lastChange) {
    return noteSince
      ? t('components.impactScore.history.unchanged', {
          date: formatDay(noteSince),
        })
      : ''
  }
  // The scale moved, or is not known: the product may not have changed, no sentence can tell why the score did.
  if (lastChange.cause === 'UNKNOWN') return ''
  return t(
    lastChange.cause === 'NEW_VERSION'
      ? 'components.impactScore.history.newVersion'
      : 'components.impactScore.history.productData',
    {
      from: formatNote(lastChange.previousScore),
      to: formatNote(lastChange.score),
      date: formatDay(lastChange.date),
      version: lastChange.methodologyVersion,
    }
  )
})

const open = ref(false)
const failed = ref(false)
const points = shallowRef<ImpactScoreHistoryPoint[]>([])

const toggle = async () => {
  open.value = !open.value
  if (!open.value || points.value.length) return
  failed.value = false
  try {
    points.value = (await fetchHistory()).points
  } catch {
    failed.value = true
  }
}

const VueECharts = defineAsyncComponent(async () => {
  const echarts = await ensureECharts([
    'LineChart',
    'GridComponent',
    'TooltipComponent',
    'CanvasRenderer',
  ])
  echarts?.core.use(echarts.modules)
  return (await import(/* webpackChunkName: "vendor-echarts" */ 'vue-echarts'))
    .default
})

const segments = computed(() => splitByVersion(points.value))

const describePoint = (point: ImpactScoreHistoryPoint) =>
  [
    `${formatDay(point.date)} : ${formatNote(point.score)}`,
    t('components.impactScore.v2.method', {
      version: point.methodologyVersion,
    }),
    point.betterThanPercent != null &&
      props.itemsLabel &&
      t('components.impactScore.v2.betterThan', {
        percent: point.betterThanPercent,
        items: props.itemsLabel,
      }),
  ]
    .filter(Boolean)
    .join('\n')

const chartOption = computed<EChartsOption>(() => {
  const label = chartColor('chart-label')
  const grid = chartColor('chart-neutral', 0.35)
  return {
    animation: false,
    grid: { top: 16, left: 8, right: 16, bottom: 4, containLabel: true },
    tooltip: {
      trigger: 'axis',
      confine: true,
      // On a phone, the last line is wider than the chart.
      extraCssText:
        'width: max-content; max-width: min(280px, 75vw); white-space: pre-line;',
      formatter: params => {
        const first = Array.isArray(params) ? params[0] : params
        const point =
          segments.value[first?.seriesIndex ?? -1]?.[first?.dataIndex ?? -1]
        // An element, not a string: ECharts would read a string as HTML.
        const content = document.createElement('div')
        content.textContent = point ? describePoint(point) : ''
        return content
      },
    },
    xAxis: {
      type: 'time',
      axisLine: { lineStyle: { color: grid } },
      axisLabel: {
        color: label,
        hideOverlap: true,
        formatter: (value: number) =>
          formatLocalizedDay(value, locale.value, {
            day: 'numeric',
            month: 'short',
          }),
      },
    },
    // The whole scale: a small move must not look like a fall.
    yAxis: {
      type: 'value',
      min: 0,
      max: 20,
      interval: 5,
      axisLabel: { color: label },
      splitLine: { lineStyle: { color: grid } },
    },
    series: segments.value.map((segment): LineSeriesOption => ({
      type: 'line',
      symbol: 'circle',
      symbolSize: 6,
      lineStyle: { width: 2, color: chartColor('chart-price-line') },
      itemStyle: { color: chartColor('chart-price-line') },
      data: segment.map(point => [timeOf(point.date), point.score]),
    })),
  }
})
</script>

<style scoped lang="sass">
.impact-history
  padding: var(--space-16)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px

  &__title
    margin: 0 0 var(--space-8)
    font-weight: 700
    text-align: start

  &__sentence
    margin: 0

  &__toggle
    margin: var(--space-4) 0 0 calc(-1 * var(--space-8))

  &__chart
    height: 240px

  &__note
    margin: var(--space-8) 0 0

  &__link
    color: rgb(var(--v-theme-action-secondary))
    text-decoration: underline
</style>
