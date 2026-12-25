<template>
  <v-card
    class="dataviz-chart"
    :class="{ 'dataviz-chart--loading': loading }"
    elevation="2"
    rounded="xl"
    data-test="dataviz-chart"
  >
    <div class="dataviz-chart__header">
      <h3 class="dataviz-chart__title">{{ preset.title }}</h3>
      <p v-if="preset.description" class="dataviz-chart__description">
        {{ preset.description }}
      </p>
    </div>

    <div class="dataviz-chart__body">
      <v-skeleton-loader
        v-if="loading"
        type="image"
        class="dataviz-chart__skeleton"
      />
      <div
        v-else-if="chartData"
        ref="chartContainer"
        class="dataviz-chart__canvas"
      />
      <div v-else class="dataviz-chart__empty">
        <v-icon icon="mdi-chart-bar" size="48" color="text-text-neutral-soft" />
        <p>{{ t('dataviz.chart.noData') }}</p>
      </div>
    </div>
  </v-card>
</template>

<script setup lang="ts">
import {
  computed,
  ref,
  watch,
  onMounted,
  onBeforeUnmount,
  shallowRef,
} from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  DatavizChartPreset,
  DatavizChartData,
} from '~/types/dataviz-chart'
import type { EChartsType } from 'echarts/core'
import { ensureECharts } from '~/utils/echarts-loader'
import { useChartColors } from '~/composables/useChartColors'

const props = defineProps<{
  preset: DatavizChartPreset
  chartData: DatavizChartData | null
  loading: boolean
}>()

const { t } = useI18n()
const { chartColor } = useChartColors()
const chartContainer = ref<HTMLElement | null>(null)
const chartInstance = shallowRef<EChartsType | null>(null)

const buildChartOption = (data: DatavizChartData) => {
  const labels = data.labels ?? []
  const values = data.values ?? []
  const chartType = data.chartType ?? props.preset.chartType ?? 'bar'

  const labelColor = chartColor('chart-label')
  const axisLine = { lineStyle: { color: chartColor('chart-neutral') } }
  const valueAxis = {
    type: 'value' as const,
    axisLine,
    axisLabel: { color: labelColor },
    splitLine: { lineStyle: { color: chartColor('chart-neutral', 0.35) } },
  }

  const baseOption = {
    tooltip: { trigger: 'axis' as const },
    grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
    xAxis: {
      type: 'category' as const,
      data: labels,
      axisLine,
      axisLabel: {
        color: labelColor,
        rotate: labels.length > 8 ? 30 : 0,
        fontSize: 11,
      },
    },
    yAxis: valueAxis,
    series: [
      {
        data: values,
        type:
          chartType === 'donut'
            ? 'bar'
            : chartType === 'histogram'
              ? 'bar'
              : chartType === 'scatter'
                ? 'scatter'
                : chartType === 'kpi'
                  ? 'bar'
                  : chartType === 'pareto'
                    ? 'bar'
                    : chartType,
        smooth: chartType === 'line',
        itemStyle: {
          borderRadius:
            chartType === 'bar' || chartType === 'histogram'
              ? [4, 4, 0, 0]
              : undefined,
        },
      },
    ],
    color: ['#1976D2', '#43A047', '#FF9800', '#E91E63', '#9C27B0', '#00BCD4'],
  }

  if (chartType === 'donut') {
    return {
      tooltip: { trigger: 'item' as const },
      series: [
        {
          type: 'pie',
          radius: ['40%', '70%'],
          label: { color: labelColor },
          data: labels.map((label, i) => ({ name: label, value: values[i] })),
          emphasis: {
            itemStyle: {
              shadowBlur: 10,
              shadowOffsetX: 0,
              shadowColor: 'rgba(0, 0, 0, 0.5)',
            },
          },
        },
      ],
      color: ['#1976D2', '#43A047', '#FF9800', '#E91E63', '#9C27B0', '#00BCD4'],
    }
  }

  if (chartType === 'scatter') {
    return {
      ...baseOption,
      xAxis: valueAxis,
      series: [
        {
          type: 'scatter',
          data: labels.map((_, i) => [i, values[i]]),
          symbolSize: 8,
        },
      ],
    }
  }

  return baseOption
}

// Computed, so that the colours of the option follow a theme change.
const chartOption = computed(() =>
  props.chartData ? buildChartOption(props.chartData) : null
)

const renderChart = async () => {
  if (!chartContainer.value || !chartOption.value) {
    return
  }

  const echartsResult = await ensureECharts([
    'BarChart',
    'LineChart',
    'ScatterChart',
    'PieChart',
    'GridComponent',
    'TooltipComponent',
    'LegendComponent',
    'CanvasRenderer',
  ])

  if (!echartsResult) {
    return
  }

  const { core, modules } = echartsResult
  core.use(modules)

  // The component or its data may have gone while ECharts was loading.
  if (!chartContainer.value || !chartOption.value) {
    return
  }

  chartInstance.value?.dispose()
  chartInstance.value = core.init(chartContainer.value)
  chartInstance.value.setOption(chartOption.value)
}

const handleResize = () => {
  chartInstance.value?.resize()
}

onMounted(() => {
  if (typeof window !== 'undefined') {
    window.addEventListener('resize', handleResize)
  }
  if (props.chartData) renderChart()
})

onBeforeUnmount(() => {
  if (typeof window !== 'undefined') {
    window.removeEventListener('resize', handleResize)
  }
  chartInstance.value?.dispose()
})

watch(chartOption, () => renderChart(), { flush: 'post' })
</script>

<style scoped lang="scss">
.dataviz-chart {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: rgba(var(--v-theme-surface-glass), 0.9);
  backdrop-filter: blur(8px);

  &--loading {
    min-height: 320px;
  }

  &__header {
    padding: 20px 24px 8px;
  }

  &__title {
    font-size: 1rem;
    font-weight: 600;
    color: rgb(var(--v-theme-text-neutral-strong));
    margin: 0;
  }

  &__description {
    font-size: 0.82rem;
    color: rgb(var(--v-theme-text-neutral-secondary));
    margin: 4px 0 0;
    line-height: 1.4;
  }

  &__body {
    flex: 1;
    padding: 8px 16px 20px;
    min-height: 280px;
  }

  &__canvas {
    width: 100%;
    height: 280px;
  }

  &__skeleton {
    height: 200px;
  }

  &__empty {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    min-height: 200px;
    gap: 8px;
    color: rgb(var(--v-theme-text-neutral-soft));
    font-size: 0.85rem;
  }
}
</style>
