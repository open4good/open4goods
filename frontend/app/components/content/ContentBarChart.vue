<template>
  <figure
    v-if="rows.length"
    class="content-bar-chart"
    data-test="content-bar-chart"
  >
    <figcaption v-if="title" class="content-bar-chart__title">
      {{ title }}
    </figcaption>
    <!-- Bars in % of the SVG width, text in px: no viewBox, so the labels keep their size on
         mobile. The table below carries the data for assistive technologies. -->
    <svg
      class="content-bar-chart__svg"
      width="100%"
      :height="rows.length * ROW_HEIGHT"
      aria-hidden="true"
      focusable="false"
    >
      <g
        v-for="(row, index) in rows"
        :key="index"
        :transform="`translate(0 ${index * ROW_HEIGHT})`"
      >
        <text class="content-bar-chart__label" x="0" y="17">
          {{ row.label }}
        </text>
        <text
          class="content-bar-chart__value"
          x="100%"
          y="17"
          text-anchor="end"
        >
          {{ formatValue(row.value) }}
        </text>
        <rect
          class="content-bar-chart__track"
          x="0"
          y="25"
          width="100%"
          height="14"
          rx="4"
        />
        <rect
          class="content-bar-chart__bar"
          x="0"
          y="25"
          :width="`${row.percent.toFixed(2)}%`"
          height="14"
          rx="4"
        />
      </g>
    </svg>
    <table class="d-sr-only">
      <caption>
        {{
          title || t('docs.barChart.caption')
        }}
      </caption>
      <thead>
        <tr>
          <th scope="col">
            {{ labelHeader || t('docs.barChart.labelHeader') }}
          </th>
          <th scope="col">
            {{
              unit
                ? t('docs.barChart.valueHeaderWithUnit', { unit })
                : t('docs.barChart.valueHeader')
            }}
          </th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(row, index) in rows" :key="index">
          <th scope="row">{{ row.label }}</th>
          <td>{{ formatValue(row.value) }}</td>
        </tr>
      </tbody>
    </table>
    <p v-if="sourceLine" class="content-bar-chart__source">
      {{ sourceLine }}
    </p>
  </figure>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import {
  formatBarChartDate,
  toBarChartRows,
} from '~~/shared/utils/content-bar-chart'

/** `::bar-chart` in a blog article or a buying guide (GOU-3264), rendered during SSR. */
const props = defineProps<{
  data?: unknown
  title?: string
  unit?: string
  source?: string
  date?: string
  labelHeader?: string
}>()

const ROW_HEIGHT = 48

const { t, locale } = useI18n()

const rows = computed(() => toBarChartRows(props.data))

const numberFormat = computed(() => new Intl.NumberFormat(locale.value))

const formatValue = (value: number): string => {
  const number = numberFormat.value.format(value)
  return props.unit ? `${number}\u00a0${props.unit}` : number
}

const sourceLine = computed(() => {
  const source = props.source?.trim()
  const date = props.date?.trim()
    ? formatBarChartDate(String(props.date), locale.value)
    : ''
  if (source && date) {
    return t('docs.barChart.sourceWithDate', { source, date })
  }
  if (source) {
    return t('docs.barChart.source', { source })
  }
  return date ? t('docs.barChart.date', { date }) : ''
})
</script>

<style scoped lang="sass">
.content-bar-chart
  max-width: 42rem
  margin: var(--space-32) 0

.content-bar-chart__title
  margin: 0 0 var(--space-12)
  font-size: var(--font-size-body)
  text-align: left
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.content-bar-chart__svg
  display: block
  overflow: visible
  font-size: var(--font-size-small)

.content-bar-chart__label
  fill: rgb(var(--v-theme-text-secondary))

.content-bar-chart__value
  fill: rgb(var(--v-theme-text-primary))
  font-weight: 600

.content-bar-chart__track
  fill: rgb(var(--v-theme-surface-primary-080))

.content-bar-chart__bar
  fill: rgb(var(--v-theme-primary))

.content-bar-chart__source
  margin: var(--space-8) 0 0
  font-size: var(--font-size-small)
  color: rgb(var(--v-theme-text-tertiary))
</style>
