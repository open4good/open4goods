<template>
  <article ref="chartContainer" class="impact-radar" :aria-labelledby="titleId">
    <h3 :id="titleId" class="impact-radar__title text-center mb-4">
      {{ $t('product.impact.positioning') }}
    </h3>
    <p class="d-sr-only">{{ ariaLabel }}</p>
    <ClientOnly>
      <VueECharts
        v-if="option && canRenderChart"
        :option="option"
        :autoresize="true"
        class="impact-radar__chart"
      />
      <template #fallback>
        <div class="impact-radar__placeholder" />
      </template>
    </ClientOnly>
    <ol
      v-if="option"
      class="impact-radar__axes text-body-medium mt-4 mb-0 ps-8"
      data-testid="radar-axes"
    >
      <li v-for="axis in axes" :key="axis.id">{{ axis.name }}</li>
    </ol>
  </article>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'
import { useElementSize } from '@vueuse/core'
import type { EChartsOption } from 'echarts'
import { useI18n } from 'vue-i18n'
import { ensureECharts } from '~/utils/echarts-loader'
import { useChartColors } from '~/composables/useChartColors'

let echartsRegistered = false

/**
 * Below this container width, the axis names do not fit around the radar, even on several lines (9 axes for a
 * dishwasher, 12 for a TV): the axes carry their number and the list under the chart gives the names (GOU-4911).
 * Same value in the `@container` rule of the styles.
 */
const COMPACT_MAX_WIDTH = 340

interface RadarAxisEntry {
  id: string
  name: string
  attributeValue: string | null
  min?: number
  max?: number
}

interface RadarSeriesEntry {
  label: string
  key?: string
  values: Array<number | null>
  lineColor: string
  areaColor: string
  symbolColor: string
  rawValues?: Array<number | null>
}

const props = defineProps<{
  axes: RadarAxisEntry[]
  series: RadarSeriesEntry[]
  productName: string
}>()

const chartContainer = ref<HTMLElement | null>(null)
const { width, height } = useElementSize(chartContainer)
const canRenderChart = computed(() => width.value > 0 && height.value > 0)
const isCompact = computed(
  () => width.value > 0 && width.value < COMPACT_MAX_WIDTH
)

const VueECharts = defineAsyncComponent(async () => {
  if (import.meta.client) {
    const echarts = await ensureECharts([
      'RadarChart',
      'LegendComponent',
      'TooltipComponent',
      'RadarComponent',
      'CanvasRenderer',
    ])

    if (echarts && !echartsRegistered) {
      echartsRegistered = true
      const { core, modules } = echarts
      core.use(modules)
    }
  }

  const module = await import(
    /* webpackChunkName: "vendor-echarts" */ 'vue-echarts'
  )

  return module.default
})

const { t } = useI18n()
const { chartColor } = useChartColors()
const titleId = useId()

const ariaLabel = computed(() =>
  t('product.impact.radarAria', { product: props.productName })
)

const option = computed<EChartsOption | null>(() => {
  if (!props.axes.length || !props.series.length) {
    return null
  }

  const indicator = props.axes.map((entry, index) => {
    let max = 5
    let min = 0

    if (
      typeof entry.max === 'number' &&
      Number.isFinite(entry.max) &&
      entry.max > 0
    ) {
      max = entry.max
    } else {
      const valuesForAxis = props.series
        .map(s => s.values[index])
        .filter((v): v is number => typeof v === 'number' && Number.isFinite(v))

      const maxObserved = valuesForAxis.length ? Math.max(...valuesForAxis) : 5
      max = maxObserved > 0 ? maxObserved * 1.1 : 5
    }

    if (typeof entry.min === 'number' && Number.isFinite(entry.min)) {
      min = entry.min
    }

    return {
      name: isCompact.value ? String(index + 1) : entry.name,
      max: max,
      min: min,
    }
  })
  const seriesData = props.series.map(entry => ({
    value: entry.values.map(value =>
      typeof value === 'number' && Number.isFinite(value) ? value : null
    ),
    name: entry.label,
    areaStyle: { color: entry.areaColor },
    lineStyle: { color: entry.lineColor, width: 2 },
    itemStyle: { color: entry.symbolColor },
    symbolSize: 6,
  }))

  return {
    color: props.series.map(entry => entry.lineColor),
    tooltip: {
      trigger: 'item',
      formatter: params => {
        if (
          !params ||
          typeof params !== 'object' ||
          !Array.isArray((params as { value?: unknown }).value)
        ) {
          return ''
        }

        const value = (params as { value: unknown[] }).value
        const seriesName = (params as { seriesName?: string }).seriesName ?? ''

        const lines = [`<strong>${seriesName}</strong>`]
        value.forEach((entryValue, index) => {
          const axis = props.axes[index]
          const numericValue =
            typeof entryValue === 'number' && Number.isFinite(entryValue)
              ? entryValue
              : null

          // Use raw value if available (for inverse scales), otherwise use the plotted value
          const rawValue = props.series.find(s => s.label === seriesName)
            ?.rawValues?.[index]
          const displayValue =
            rawValue !== undefined && rawValue !== null
              ? rawValue
              : numericValue

          const renderedValue = displayValue != null ? displayValue : '–'
          const attributeLabel = axis?.attributeValue
            ? ` (${axis.attributeValue})`
            : ''

          lines.push(`${axis?.name ?? ''}: ${renderedValue}${attributeLabel}`)
        })

        return lines.join('<br/>')
      },
    },
    legend: {
      data: props.series.map(entry => entry.label),
      bottom: 0,
      left: 'center',
      // Compact: the legend takes the whole width and its labels wrap (25 px icon, 5 px gap).
      padding: isCompact.value ? 0 : [16, 24, 0, 24],
      ...(isCompact.value && {
        textStyle: {
          width: width.value - 32,
          overflow: 'break' as const,
          lineHeight: 16,
        },
      }),
      itemGap: 12,
      icon: 'circle',
      selected: props.series.reduce(
        (acc, entry) => {
          acc[entry.label] = entry.key !== 'worst'
          return acc
        },
        {} as Record<string, boolean>
      ),
    },
    radar: {
      indicator,
      radius: '64%',
      axisName: {
        fontSize: 13,
      },
      splitArea: {
        areaStyle: {
          color: [
            chartColor('chart-radar-grid', 0.12),
            chartColor('chart-radar-grid', 0.05),
          ],
        },
      },
      // Compact: higher, for a legend on several lines, and numbered clockwise.
      center: ['50%', isCompact.value ? '32%' : '40%'],
      ...(isCompact.value && { clockwise: true }),
    },
    series: [
      {
        type: 'radar',
        data: seriesData,
      },
    ],
  }
})
</script>

<style scoped>
.impact-radar {
  container-type: inline-size;
  width: 100%;
  height: 100%;
  background: rgba(var(--v-theme-surface-glass), 0.9);
  border-radius: 24px;
  padding: 1.5rem;
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.08);
}

.impact-radar__title {
  margin: 0;
  font-size: 1.2rem;
  font-weight: 600;
}

.impact-radar__chart {
  height: 360px;
}

.impact-radar__placeholder {
  height: 360px;
  border-radius: 18px;
  background: rgba(148, 163, 184, 0.12);
}

/* COMPACT_MAX_WIDTH: in CSS, so that the server HTML already has the right height. */
@container (min-width: 340px) {
  .impact-radar__axes {
    display: none;
  }
}
</style>
