<template>
  <article ref="chartContainer" class="impact-radar" :aria-labelledby="titleId">
    <h3 :id="titleId" class="impact-radar__title text-center mb-4">
      {{ $t('product.impact.positioning') }}
    </h3>
    <p class="d-sr-only">{{ ariaLabel }}</p>
    <!-- Holds the height of the chart from the server HTML until its code is loaded: a section further down
         would move under a click on the section bar (GOU-5661). -->
    <div class="impact-radar__frame">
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
    </div>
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
import { escapeHtml } from '~/utils/_escape-html'
import { formatAttributeText } from '~/utils/_number-formatting'
import { useChartColors } from '~/composables/useChartColors'

let echartsRegistered = false

/** Largest radius that leaves the bottom of the 380 px chart to a legend on five lines. */
const MAX_RADIUS = 100
/** Room above the radar for the number of the first axis (15 px gap, 13 px text). */
const AXIS_NUMBER_ROOM = 30
/** Gap between the tooltip and the pointer, then the edges of the window. */
const TOOLTIP_POINTER_GAP = 20
const TOOLTIP_WINDOW_GAP = 8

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
const radius = computed(() => Math.min(width.value * 0.32, MAX_RADIUS))
const canRenderChart = computed(() => width.value > 0 && height.value > 0)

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

const { t, n } = useI18n()
const { chartColor } = useChartColors()
const titleId = useId()

const ariaLabel = computed(() =>
  t('product.impact.radarAria', { product: props.productName })
)

/** One line per axis, for the polygon under the pointer: ECharts gives its legend label in `name`. */
const formatTooltip = (params: unknown): string => {
  const { name = '', value } = (params ?? {}) as {
    name?: string
    value?: unknown
  }
  if (!Array.isArray(value)) {
    return ''
  }

  const entry = props.series.find(({ label }) => label === name)
  // The plotted values of an inverse scale are transformed: show the raw ones.
  const shownValues: unknown[] = entry?.rawValues ?? value

  const lines = props.axes.map((axis, index) => {
    const shownValue = shownValues[index]
    const renderedValue =
      typeof shownValue === 'number' && Number.isFinite(shownValue)
        ? n(shownValue, { maximumFractionDigits: 2 })
        : '–'
    // The attributes are those of the product of the page, not of the best or the worst.
    const attributeText =
      entry?.key === 'current' && axis.attributeValue
        ? formatAttributeText(axis.attributeValue, n)
        : ''
    // A numeric attribute is often the value itself: do not repeat it.
    const attribute =
      attributeText && attributeText !== renderedValue
        ? ` (${escapeHtml(attributeText)})`
        : ''

    return `${escapeHtml(axis.name)}: ${renderedValue}${attribute}`
  })

  return [`<strong>${escapeHtml(name)}</strong>`, ...lines].join('<br/>')
}

/** Top and bottom of the window left free by the sticky and fixed bars, on the vertical line `x`. */
const uncoveredWindow = (x: number): [number, number] => {
  const barAt = (y: number): DOMRect | null => {
    let element = document.elementFromPoint(x, y)
    while (element) {
      if (['fixed', 'sticky'].includes(getComputedStyle(element).position)) {
        return element.getBoundingClientRect()
      }
      element = element.parentElement
    }
    return null
  }

  let top = 0
  let bottom = document.documentElement.clientHeight
  for (let bar = barAt(top); bar && bar.bottom > top; bar = barAt(top)) {
    top = bar.bottom
  }
  for (
    let bar = barAt(bottom - 1);
    bar && bar.top < bottom && bar.top > top;
    bar = barAt(bottom - 1)
  ) {
    bottom = bar.top
  }
  return [top, bottom]
}

/** Position next to the pointer, whole in the free part of the window. Both are relative to the chart. */
const positionTooltip = (
  [pointerX, pointerY]: [number, number],
  [tooltipWidth, tooltipHeight]: [number, number]
): [number, number] => {
  const chart = chartContainer.value
    ?.querySelector('.impact-radar__chart')
    ?.getBoundingClientRect()
  if (!chart) {
    return [pointerX, pointerY]
  }

  const place = (
    pointer: number,
    size: number,
    [start, end]: [number, number]
  ) => {
    const last = end - size - TOOLTIP_WINDOW_GAP
    const after = pointer + TOOLTIP_POINTER_GAP
    const fitted = after <= last ? after : pointer - TOOLTIP_POINTER_GAP - size
    return Math.max(Math.min(fitted, last), start + TOOLTIP_WINDOW_GAP)
  }

  return [
    place(chart.left + pointerX, tooltipWidth, [
      0,
      document.documentElement.clientWidth,
    ]) - chart.left,
    place(
      chart.top + pointerY,
      tooltipHeight,
      uncoveredWindow(chart.left + chart.width / 2)
    ) - chart.top,
  ]
}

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
      // A number, whatever the width: the list under the chart gives the names (GOU-4914).
      name: String(index + 1),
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
      formatter: formatTooltip,
      // Not `confine`: the chart may be under the sticky bars. Not `appendTo: 'body'`: after a scroll, a touch
      // makes zrender place it with the previous position of the chart.
      position: (point, _params, _element, _rect, { contentSize }) =>
        positionTooltip(point, contentSize),
      extraCssText: `width: max-content; max-width: min(360px, calc(100vw - ${2 * TOOLTIP_WINDOW_GAP}px)); white-space: normal; overflow-wrap: anywhere;`,
    },
    legend: {
      data: props.series.map(entry => entry.label),
      bottom: 0,
      left: 'center',
      // The legend takes the whole width and its labels wrap (25 px icon, 5 px gap).
      padding: 0,
      // The worst product is off at first, but its label is still read: only its icon loses its colour.
      inactiveColor: chartColor('chart-label'),
      textStyle: {
        color: chartColor('chart-label'),
        width: width.value - 32,
        overflow: 'break',
        lineHeight: 16,
      },
      // ECharts centres each label on its row: below 20 px, one of 4 lines touches one of 2 above it.
      itemGap: 20,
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
      radius: radius.value,
      axisName: {
        color: chartColor('chart-label'),
        fontSize: 13,
      },
      axisLine: { lineStyle: { color: chartColor('chart-neutral', 0.35) } },
      splitLine: { lineStyle: { color: chartColor('chart-neutral', 0.35) } },
      splitArea: {
        areaStyle: {
          color: [
            chartColor('chart-radar-grid', 0.12),
            chartColor('chart-radar-grid', 0.05),
          ],
        },
      },
      // At the top of the chart, to leave the room to the legend, and numbered clockwise.
      center: ['50%', radius.value + AXIS_NUMBER_ROOM],
      clockwise: true,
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

.impact-radar__frame {
  height: 380px;
}

.impact-radar__placeholder {
  height: 100%;
  border-radius: 18px;
  background: rgba(148, 163, 184, 0.12);
}
</style>
