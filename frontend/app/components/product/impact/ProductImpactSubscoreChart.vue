<template>
  <div v-if="hasData" class="impact-subscore-chart">
    <p class="impact-subscore-chart__title">
      {{ t('product.impact.subscoreChart.title') }}
    </p>
    <!-- Holds the height while the code of the chart loads (GOU-5661). -->
    <div class="impact-subscore-chart__frame">
      <ClientOnly>
        <VueECharts
          v-if="chartOption"
          :option="chartOption"
          :autoresize="true"
          class="impact-subscore-chart__echart"
        />
        <template #fallback>
          <div class="impact-subscore-chart__placeholder" />
        </template>
      </ClientOnly>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BarSeriesOption, EChartsOption } from 'echarts'
import type { DistributionBucket } from './impact-types'
import { ensureECharts } from '~/utils/echarts-loader'
import {
  rgbaColor,
  useChartColors,
  type RgbChannels,
} from '~/composables/useChartColors'

let echartsRegistered = false

const props = defineProps<{
  distribution: DistributionBucket[]
  label: string
  averageValue?: number | null
  currentValue?: number | null
  impactBetterIs?: 'GREATER' | 'LOWER' | null
  productName?: string
  numericMapping?: Record<string, number> | null
}>()

const { n, t } = useI18n()

/**
 * Bucket key ("2.0", written by the API) in the format of the page language, its decimal kept ("2,0"). Display
 * only: the markers find their bucket from the raw key. A key that is not a plain number ("A") is unchanged.
 */
const formatBucketLabel = (label: string): string => {
  const match = label.trim().match(/^-?\d+(\.\d+)?$/)
  return match
    ? n(Number(label), {
        minimumFractionDigits: match[1] ? 1 : 0,
        maximumFractionDigits: 3,
      })
    : label
}

const VueECharts = defineAsyncComponent(async () => {
  if (import.meta.client) {
    const echarts = await ensureECharts([
      'BarChart',
      'GridComponent',
      'TooltipComponent',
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

const filteredDistribution = computed(() =>
  props.distribution.filter(
    bucket => bucket.label.toUpperCase() !== 'ES-UNKNOWN'
  )
)

const hasData = computed(() => filteredDistribution.value.length > 0)
type BucketRange = {
  min?: number
  max?: number
  exact?: number
}

const parseNumber = (value: string): number | null => {
  const normalized = value.replace(/,/g, '.')
  const match = normalized.match(/-?\d+(\.\d+)?/)
  if (!match) {
    return null
  }

  const parsed = Number.parseFloat(match[0])
  return Number.isFinite(parsed) ? parsed : null
}

const parseBucketRange = (label: string): BucketRange | null => {
  const trimmed = label.trim()
  if (!trimmed) {
    return null
  }

  const rangeMatch = trimmed.match(
    /(-?\d+(?:[.,]\d+)?)\s*[-–—]\s*(-?\d+(?:[.,]\d+)?)/
  )
  if (rangeMatch?.[1] && rangeMatch[2]) {
    const min = parseNumber(rangeMatch[1])
    const max = parseNumber(rangeMatch[2])
    if (min != null && max != null) {
      return { min, max }
    }
  }

  if (trimmed.includes('+')) {
    const min = parseNumber(trimmed)
    if (min != null) {
      return { min }
    }
  }

  if (/[<≤]/.test(trimmed)) {
    const max = parseNumber(trimmed)
    if (max != null) {
      return { max }
    }
  }

  if (/[>≥]/.test(trimmed)) {
    const min = parseNumber(trimmed)
    if (min != null) {
      return { min }
    }
  }

  const exact = parseNumber(trimmed)
  if (exact != null) {
    return { exact }
  }

  return null
}

const resolveBucketIndex = (
  value: number | null | undefined,
  buckets: DistributionBucket[]
): number | null => {
  if (value == null || !Number.isFinite(value)) {
    return null
  }

  const ranges = buckets.map(bucket => parseBucketRange(bucket.label))

  for (let index = 0; index < ranges.length; index += 1) {
    const range = ranges[index]
    if (!range) {
      continue
    }

    if (range.exact != null && value === range.exact) {
      return index
    }

    if (range.min != null && range.max != null) {
      if (value >= range.min && value <= range.max) {
        return index
      }
      continue
    }

    if (range.min != null && range.max == null && value >= range.min) {
      return index
    }

    if (range.max != null && range.min == null && value <= range.max) {
      return index
    }
  }

  const numericCandidates = ranges
    .map((range, index) => {
      if (!range) {
        return null
      }

      if (range.exact != null) {
        return { index, value: range.exact }
      }

      if (range.min != null && range.max != null) {
        return { index, value: (range.min + range.max) / 2 }
      }

      if (range.min != null) {
        return { index, value: range.min }
      }

      if (range.max != null) {
        return { index, value: range.max }
      }

      return null
    })
    .filter(
      (candidate): candidate is { index: number; value: number } =>
        candidate != null
    )

  if (!numericCandidates.length) {
    return null
  }

  const closest = numericCandidates.reduce((best, candidate) =>
    Math.abs(candidate.value - value) < Math.abs(best.value - value)
      ? candidate
      : best
  )

  return closest.index
}

const resolveProductName = computed(() => {
  const candidate = props.productName?.trim()
  return candidate?.length
    ? candidate
    : t('product.impact.subscoreChart.unknownProduct')
})

const { chartColor, chartChannels } = useChartColors()

const interpolateColor = (
  color1: RgbChannels,
  color2: RgbChannels,
  factor: number
): RgbChannels => {
  return [
    Math.round(color1[0] + (color2[0] - color1[0]) * factor),
    Math.round(color1[1] + (color2[1] - color1[1]) * factor),
    Math.round(color1[2] + (color2[2] - color1[2]) * factor),
  ]
}

const resolveProductColor = (
  index: number,
  averageIndex: number | null,
  count: number,
  betterIs: string | null | undefined
): RgbChannels => {
  const colorBad = chartChannels('chart-score-bad')
  const colorAvg = chartChannels('chart-score-mid')
  const colorGood = chartChannels('chart-score-good')

  if (averageIndex == null) {
    // Fallback: simple gradient Red -> Green
    const isLowerBetter = betterIs === 'LOWER'
    const bestIndex = isLowerBetter ? 0 : count - 1
    const worstIndex = isLowerBetter ? count - 1 : 0
    const total = Math.abs(bestIndex - worstIndex) || 1
    const factor = Math.abs(index - worstIndex) / total
    return interpolateColor(colorBad, colorGood, factor)
  }

  const isLowerBetter = betterIs === 'LOWER'
  const worstIndex = isLowerBetter ? count - 1 : 0
  const bestIndex = isLowerBetter ? 0 : count - 1

  // Gradient 1: Worst -> Average (Red -> Blue)
  const distToWorst = Math.abs(index - worstIndex)
  const spanToAvg = Math.abs(averageIndex - worstIndex)

  // Check if we are in the "bad to average" segment
  // Logic: Is index strictly "between" worstIndx and averageIndex ?
  // Or rather: is it closer to worst than average to best?

  // Robust check:
  const min1 = Math.min(worstIndex, averageIndex)
  const max1 = Math.max(worstIndex, averageIndex)
  if (index >= min1 && index <= max1) {
    if (spanToAvg === 0) return colorAvg
    return interpolateColor(colorBad, colorAvg, distToWorst / spanToAvg)
  }

  // Gradient 2: Average -> Best (Blue -> Green)
  const min2 = Math.min(averageIndex, bestIndex)
  const max2 = Math.max(averageIndex, bestIndex)
  if (index >= min2 && index <= max2) {
    const spanToBest = Math.abs(bestIndex - averageIndex)
    if (spanToBest === 0) return colorAvg
    const distFromAvg = Math.abs(index - averageIndex)
    return interpolateColor(colorAvg, colorGood, distFromAvg / spanToBest)
  }

  // Fallback if somehow outside (should not happen with inclusive ranges covering 0 to count-1)
  return colorAvg
}

// Always one line each: the two labels overlap when their buckets are the same
// or side by side (GOU-5207). Both lines fit in the 36 px above the grid.
const AVERAGE_LABEL_DISTANCE = 5
const PRODUCT_LABEL_DISTANCE = 20

// Shared by the three series: they are drawn on top of each other. `-100%` aligns
// the left edges, so a series with its own width would be off centre (GOU-5296).
const BAR_LAYOUT = { barWidth: '90%', barGap: '-100%' } as const

const chartOption = computed<EChartsOption | null>(() => {
  if (!hasData.value) {
    return null
  }

  const displayDistribution = buildAbsoluteDistribution()
  const dataValues = displayDistribution.map(bucket => bucket.value)
  const maxValue = Math.max(0, ...dataValues)
  const yAxisMax = Math.max(1, Math.ceil(maxValue * 1.2))
  const productValue = props.currentValue
  const averageValue = props.averageValue
  // From the raw keys: `displayDistribution` has the same buckets in the same
  // order, but its labels can be letters ("E"), not numbers (GOU-5302).
  const productIndex = resolveBucketIndex(
    productValue,
    filteredDistribution.value
  )
  const averageIndex = resolveBucketIndex(
    averageValue,
    filteredDistribution.value
  )

  const buildMarkerSeries = (
    name: string,
    index: number | null,
    color: string,
    tooltipKey: string,
    tooltipParams: Record<string, string>,
    labelText: string,
    labelColor: string,
    labelDistance: number
  ): BarSeriesOption | null => {
    if (index == null) {
      return null
    }

    return {
      type: 'bar',
      name,
      ...BAR_LAYOUT,
      data: filteredDistribution.value.map((_, bucketIndex) =>
        bucketIndex === index ? yAxisMax : 0
      ),
      itemStyle: {
        color,
      },
      label: {
        show: true,
        position: 'top',
        distance: labelDistance,
        formatter: (params: { dataIndex: number }) =>
          params.dataIndex === index ? labelText : '',
        fontSize: 11,
        fontWeight: 600,
        color: labelColor,
      },
      emphasis: {
        itemStyle: {
          opacity: 0.35,
        },
      },
      tooltip: {
        trigger: 'item',
        position: 'top',
        formatter: () => t(tooltipKey, tooltipParams),
      },
      z: 1,
    }
  }

  const productBaseColor =
    productIndex != null
      ? resolveProductColor(
          productIndex,
          averageIndex,
          displayDistribution.length,
          props.impactBetterIs
        )
      : chartChannels('chart-score-bad')

  const markerSeries = [
    buildMarkerSeries(
      'average',
      averageIndex,
      chartColor('chart-neutral', 0.35),
      'product.impact.subscoreChart.markerAverage',
      { scoreLabel: props.label },
      t('product.impact.subscoreChart.averageLabel'),
      chartColor('chart-label'),
      AVERAGE_LABEL_DISTANCE
    ),
    buildMarkerSeries(
      'product',
      productIndex,
      rgbaColor(productBaseColor, 0.35),
      'product.impact.subscoreChart.markerProduct',
      { productName: resolveProductName.value },
      t('product.impact.subscoreChart.productLabel'),
      // v1: a label is text, never a vivid chart colour (couleurs.md rule 8).
      chartColor('chart-label'),
      PRODUCT_LABEL_DISTANCE
    ),
  ].filter(
    (series): series is NonNullable<ReturnType<typeof buildMarkerSeries>> =>
      series != null
  )

  return {
    // `right`: room for a label centred on the last bucket.
    grid: { top: 36, left: 40, right: 32, bottom: 40 },
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'shadow',
        // Title of the tooltip: it does not read the formatter of the axis.
        label: { formatter: ({ value }) => formatBucketLabel(String(value)) },
      },
      valueFormatter: value => (typeof value === 'number' ? n(value) : ''),
    },
    xAxis: {
      type: 'category',
      data: displayDistribution.map(bucket => bucket.label),
      axisLine: { lineStyle: { color: chartColor('chart-neutral') } },
      axisLabel: {
        color: chartColor('chart-label'),
        rotate: 35,
        formatter: (label: string) => formatBucketLabel(label),
      },
    },
    yAxis: {
      type: 'value',
      max: yAxisMax,
      axisLabel: {
        color: chartColor('chart-label'),
        // `yAxisMax` is not a round number: its label would cover the last tick.
        showMaxLabel: false,
        formatter: (value: number) => n(value),
      },
      splitLine: { lineStyle: { color: chartColor('chart-neutral', 0.35) } },
    },
    series: [
      {
        type: 'bar',
        name: props.label,
        ...BAR_LAYOUT,
        data: dataValues,
        itemStyle: {
          color: chartColor('chart-distribution-bar', 0.75),
        },
        z: 2,
      },
      ...markerSeries,
    ],
  }
})

const buildAbsoluteDistribution = () => {
  if (!props.numericMapping) {
    return filteredDistribution.value
  }

  // Create reverse mapping (value -> label)
  const reverseMapping = new Map<number, string>()
  Object.entries(props.numericMapping).forEach(([label, value]) => {
    reverseMapping.set(value, label)
  })

  return filteredDistribution.value.map(bucket => {
    const range = parseBucketRange(bucket.label)
    if (range && range.exact != null) {
      // Check for exact match with tolerance for floating point
      for (const [value, label] of reverseMapping.entries()) {
        if (Math.abs(value - range.exact) < 0.001) {
          return {
            ...bucket,
            label,
          }
        }
      }
    }
    return bucket
  })
}
</script>

<style scoped>
.impact-subscore-chart {
  margin-top: auto;
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
}

.impact-subscore-chart__title {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.impact-subscore-chart__frame {
  height: 220px;
}

.impact-subscore-chart__echart {
  /* The canvas has a fixed width in px: without this, it keeps the table cell
     around the card from shrinking with the window (GOU-5302). */
  contain: inline-size;
}

.impact-subscore-chart__placeholder {
  height: 100%;
  border-radius: 18px;
  background: rgba(148, 163, 184, 0.15);
}
</style>
