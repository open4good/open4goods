<script setup lang="ts">
/**
 * Bars per day of the /metriks overview (GOU-4575): one series, one scale, the value above each bar (hidden
 * where labels would overlap), the day and the value in the tooltip. Colours come from the theme
 * (`chart-*` keys, GOU-3970), never from the ECharts default palette. On « Hier », the 6 days before
 * yesterday are drawn light.
 */
import type { BarSeriesOption, EChartsOption } from 'echarts'
import type { MetriksDailyPoint } from '~/utils/_metriks-overview'
import { ensureECharts } from '~/utils/echarts-loader'
import { useChartColors } from '~/composables/useChartColors'
import {
  formatCount,
  formatDay,
  formatMoney,
  formatShortDay,
} from '~/utils/_metriks-format'

const props = withDefaults(
  defineProps<{
    title: string
    points: MetriksDailyPoint[]
    kind: 'money' | 'count'
    /** Names of the sources in error, shown instead of the chart when no day has a value. */
    failedSourceNames?: string
    height?: number
    /** Small chart: no vertical axis, the values above the bars carry the scale. */
    compact?: boolean
  }>(),
  { failedSourceNames: '', height: 240, compact: false }
)

const { t, locale } = useI18n()
const { chartColor } = useChartColors()

let echartsRegistered = false

const VueECharts = defineAsyncComponent(async () => {
  if (import.meta.client) {
    const echarts = await ensureECharts([
      'BarChart',
      'GridComponent',
      'TooltipComponent',
      'LabelLayout',
      'CanvasRenderer',
    ])
    if (echarts && !echartsRegistered) {
      echartsRegistered = true
      echarts.core.use(echarts.modules)
    }
  }
  const module = await import(
    /* webpackChunkName: "vendor-echarts" */ 'vue-echarts'
  )
  return module.default
})

const hasValue = computed(() =>
  props.points.some(point => point.value !== null)
)

const format = (value: number) =>
  props.kind === 'money'
    ? formatMoney(value, locale.value)
    : formatCount(value, locale.value)

/** Label above a bar or on the axis: whole euros from 100 €, cents below (1,5 €), never rounded to 2 €. */
const formatLabel = (value: number) =>
  props.kind === 'money'
    ? new Intl.NumberFormat(locale.value, {
        style: 'currency',
        currency: 'EUR',
        minimumFractionDigits: 0,
        maximumFractionDigits: Math.abs(value) >= 100 ? 0 : 2,
      }).format(value)
    : formatCount(value, locale.value)

const chartOption = computed<EChartsOption>(() => {
  const label = chartColor('chart-label')
  const series: BarSeriesOption = {
    type: 'bar',
    name: props.title,
    barMaxWidth: 32,
    data: props.points.map(point => ({
      value: point.value,
      itemStyle: {
        color: chartColor(
          'chart-distribution-bar',
          point.highlighted ? 1 : 0.35
        ),
        borderRadius: [4, 4, 0, 0],
      },
    })),
    label: {
      show: true,
      position: 'top',
      color: label,
      formatter: params =>
        typeof params.value === 'number' ? formatLabel(params.value) : '',
    },
    labelLayout: { hideOverlap: true },
  }

  return {
    animation: false,
    grid: { top: 24, left: 8, right: 8, bottom: 4, containLabel: true },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: params => {
        const first = Array.isArray(params) ? params[0] : params
        const point = props.points[first?.dataIndex ?? -1]
        if (!point) return ''
        const value =
          point.value === null ? t('metriks.unavailable') : format(point.value)
        return `${formatDay(point.date, locale.value)} : ${value}`
      },
    },
    xAxis: {
      type: 'category',
      data: props.points.map(point => formatShortDay(point.date, locale.value)),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: chartColor('chart-neutral') } },
      axisLabel: { color: label, hideOverlap: true },
    },
    yAxis: {
      type: 'value',
      splitNumber: 3,
      axisLabel: {
        show: !props.compact,
        color: label,
        formatter: (value: number) => formatLabel(value),
      },
      splitLine: {
        show: !props.compact,
        lineStyle: { color: chartColor('chart-neutral', 0.35) },
      },
    },
    series: [series],
  }
})
</script>

<template>
  <v-card
    class="metriks-chart"
    flat
    :data-testid="`metriks-chart`"
    :aria-label="title"
  >
    <h2 class="metriks-chart__title text-label-large">{{ title }}</h2>
    <div
      v-if="!hasValue && (points.length > 0 || failedSourceNames)"
      class="metriks-chart__empty text-body-small"
      :style="{ height: `${height}px` }"
      data-testid="metriks-chart-unavailable"
    >
      {{ t('metriks.unavailable') }}
      <template v-if="failedSourceNames">
        · {{ t('metriks.unavailableSources', { sources: failedSourceNames }) }}
      </template>
    </div>
    <ClientOnly v-else>
      <VueECharts
        :option="chartOption"
        :autoresize="true"
        class="metriks-chart__canvas"
        :style="{ height: `${height}px` }"
      />
      <template #fallback>
        <div :style="{ height: `${height}px` }" />
      </template>
    </ClientOnly>
  </v-card>
</template>

<style scoped lang="sass">
.metriks-chart
  height: 100%
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-chart__title
  color: rgb(var(--v-theme-text-secondary))
  font-weight: 600
  margin-bottom: var(--space-8, 8px)

.metriks-chart__canvas
  width: 100%

.metriks-chart__empty
  display: flex
  align-items: center
  justify-content: center
  text-align: center
  color: rgb(var(--v-theme-text-tertiary))
</style>
