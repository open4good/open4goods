<template>
  <div class="category-filter-numeric" @focusout="onFocusOut">
    <div class="category-filter-numeric__header">
      <p v-if="!hideTitle" class="category-filter-numeric__title">
        {{ displayTitle }}
      </p>
      <p v-if="rangeLabel" class="category-filter-numeric__range">
        {{ rangeLabel }}
      </p>
    </div>

    <!-- Lightweight distribution sparkline (no axes, labels or tooltips). -->
    <div
      v-if="showSparkline"
      class="category-filter-numeric__spark"
      aria-hidden="true"
    >
      <button
        v-for="bar in sparkBars"
        :key="bar.key"
        type="button"
        class="category-filter-numeric__spark-bar"
        :class="{
          'category-filter-numeric__spark-bar--active': isBarActive(bar),
          'category-filter-numeric__spark-bar--empty': bar.count === 0,
        }"
        :style="{ height: `${Math.max(bar.heightPct, 4)}%` }"
        :tabindex="-1"
        @click="onBarClick(bar)"
      />
    </div>

    <!-- No `step`: Vuetify would round to it a bound set by a bar or a link. The grid is applied in
         the script, for the mouse and for the keyboard. -->
    <v-range-slider
      :model-value="localValue"
      :min="sliderBounds.min"
      :max="sliderBounds.max"
      :aria-label="ariaLabel"
      class="category-filter-numeric__slider"
      track-size="2"
      thumb-size="12"
      thumb-label
      color="action-secondary"
      hide-details="auto"
      no-keyboard
      @update:model-value="onSliderInput"
      @start="stopKeyboardEmit"
      @end="emitRange"
      @keydown="onSliderKeydown"
    >
      <template #thumb-label="{ modelValue: thumbValue }">
        {{
          formatSliderValue(
            Array.isArray(thumbValue) ? thumbValue[0] : thumbValue
          )
        }}
      </template>
    </v-range-slider>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useTimeoutFn } from '@vueuse/core'
import type {
  AggregationResponseDto,
  FieldMetadataDto,
  Filter,
} from '~~/shared/api-client'
import { resolveFilterFieldTitle } from '~/utils/_field-localization'
import { formatNumericRangeValue } from '~/utils/_number-formatting'
import {
  clampSliderRange,
  isPriceField,
  priceToSliderValue,
  sliderValueToPrice,
} from './price-scale'
import { resolveFacetUnit } from '~~/shared/utils/facet-normalization'

type RangeBucketDatum = {
  key: string
  heightPct: number
  count: number
  from?: number
  to?: number
  missing: boolean
}

const props = defineProps<{
  field: FieldMetadataDto
  aggregation?: AggregationResponseDto
  baselineAggregation?: AggregationResponseDto
  modelValue?: Filter | null
  hideTitle?: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [Filter | null] }>()

const { t, n, locale } = useI18n()

const displayTitle = computed(() => resolveFilterFieldTitle(props.field, t))
const valueUnit = computed(() => resolveFacetUnit(props.field.mapping))

const ariaLabel = computed(
  () => `${displayTitle.value} ${t('category.filters.rangeAriaSuffix')}`
)

const parseNumericBound = (
  value: string | number | null | undefined
): number | undefined => {
  if (value == null) {
    return undefined
  }

  if (typeof value === 'number') {
    return Number.isFinite(value) ? value : undefined
  }

  const parsed = Number(value)
  if (Number.isFinite(parsed)) {
    return parsed
  }

  const parsedDate = Date.parse(String(value))
  return Number.isFinite(parsedDate) ? parsedDate : undefined
}

const resolveAggregationBounds = (
  aggregation?: AggregationResponseDto
): { min: number; max: number } | undefined => {
  if (!aggregation) {
    return undefined
  }

  const buckets = aggregation.buckets ?? []
  const firstBucket = buckets[0]
  const lastBucket = buckets[buckets.length - 1]

  const derivedMin = parseNumericBound(firstBucket?.key)
  const derivedMax =
    parseNumericBound(lastBucket?.to) ??
    parseNumericBound(lastBucket?.key) ??
    derivedMin

  const min = aggregation.min ?? derivedMin
  const max = aggregation.max ?? derivedMax

  if (min == null || max == null) {
    return undefined
  }

  return { min, max }
}

const numericBounds = computed(() => {
  const baseline = resolveAggregationBounds(props.baselineAggregation)
  if (baseline) {
    return baseline
  }

  const current = resolveAggregationBounds(props.aggregation)
  if (current) {
    return current
  }

  return { min: 0, max: 0 }
})

const priceField = computed(() => isPriceField(props.field.mapping))
const dateField = computed(() =>
  ['creationDate', 'lastChange'].includes(props.field.mapping ?? '')
)
const DATE_SLIDER_STEP = 24 * 60 * 60 * 1000

const resolveBucketStep = (
  aggregation?: AggregationResponseDto
): number | undefined => {
  const [first, second] = aggregation?.buckets ?? []
  if (!first || !second) {
    return undefined
  }
  const diff = Math.abs(Number(second.key ?? 0) - Number(first.key ?? 0))
  return Number.isFinite(diff) && diff > 0 ? diff : undefined
}

const sliderStep = computed(() => {
  if (priceField.value) {
    return 1
  }
  if (dateField.value) {
    return DATE_SLIDER_STEP
  }

  // The buckets of the filtered list change with each filter: the baseline keeps the step stable.
  return (
    resolveBucketStep(props.baselineAggregation) ??
    resolveBucketStep(props.aggregation) ??
    props.field.aggregationConfiguration?.interval ??
    undefined
  )
})

const sliderBounds = computed(() => {
  if (!priceField.value) {
    return numericBounds.value
  }

  return {
    min: priceToSliderValue(numericBounds.value.min),
    max: priceToSliderValue(numericBounds.value.max),
  }
})

const resolveSliderRange = (
  min?: number | null,
  max?: number | null
): [number, number] => {
  if (priceField.value) {
    const resolvedMin = priceToSliderValue(min ?? numericBounds.value.min)
    const resolvedMax = priceToSliderValue(max ?? numericBounds.value.max)
    return clampSliderRange([resolvedMin, resolvedMax])
  }

  const fallbackMin = min ?? numericBounds.value.min
  const fallbackMax = max ?? numericBounds.value.max
  return clampSliderRange([fallbackMin, fallbackMax])
}

// The price scale rounds: a thumb still on an exact price (filter or catalogue bound) keeps it.
const toExactPrice = (
  position: number,
  exactPrices: (number | null | undefined)[]
): number =>
  exactPrices.find(
    price => price != null && priceToSliderValue(price) === position
  ) ?? sliderValueToPrice(position)

const toNumericRange = ([start, end]: [number, number]): [number, number] => {
  if (!priceField.value) {
    return clampSliderRange([start, end])
  }

  return clampSliderRange([
    toExactPrice(start, [props.modelValue?.min, numericBounds.value.min]),
    toExactPrice(end, [props.modelValue?.max, numericBounds.value.max]),
  ])
}

const formatSliderValue = (value: number): string => {
  if (!Number.isFinite(value)) {
    return '–'
  }

  if (dateField.value) {
    return new Intl.DateTimeFormat(locale.value, {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
    }).format(new Date(value))
  }

  const resolvedValue = priceField.value
    ? toExactPrice(value, [
        props.modelValue?.min,
        props.modelValue?.max,
        numericBounds.value.min,
        numericBounds.value.max,
      ])
    : value
  const formatted = formatNumericRangeValue(resolvedValue, n, {
    isPrice: priceField.value,
  })

  return valueUnit.value ? `${formatted} ${valueUnit.value}` : formatted
}

const formatBoundary = (value: number | string | null | undefined): string => {
  if (dateField.value) {
    const parsed =
      typeof value === 'number' ? value : Date.parse(String(value ?? ''))
    if (!Number.isFinite(parsed)) {
      return '–'
    }
    return new Intl.DateTimeFormat(locale.value, {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
    }).format(new Date(parsed))
  }

  const formatted = formatNumericRangeValue(value, n, {
    isPrice: priceField.value,
  })
  return valueUnit.value ? `${formatted} ${valueUnit.value}` : formatted
}

const resolveFilterRange = (): [number, number] =>
  props.modelValue?.operator === 'range'
    ? resolveSliderRange(props.modelValue.min, props.modelValue.max)
    : [sliderBounds.value.min, sliderBounds.value.max]

const localValue = ref<[number, number]>(resolveFilterRange())

const KEYBOARD_EMIT_DELAY = 400

// Groups the key presses into one filter; stopped by VueUse when the component is unmounted.
const {
  isPending: isKeyboardEmitPending,
  start: startKeyboardEmit,
  stop: stopKeyboardEmit,
} = useTimeoutFn(() => emitRange(), KEYBOARD_EMIT_DELAY, { immediate: false })

watch(
  () => [
    props.modelValue?.operator,
    props.modelValue?.min,
    props.modelValue?.max,
  ],
  () => {
    stopKeyboardEmit()
    localValue.value = resolveFilterRange()
  }
)

watch(
  () => [sliderBounds.value.min, sliderBounds.value.max],
  () => {
    if (!isKeyboardEmitPending.value) {
      localValue.value = resolveFilterRange()
    }
  }
)

const clampToSlider = (value: number): number =>
  Math.min(sliderBounds.value.max, Math.max(sliderBounds.value.min, value))

/** Value of the nth step from the lower bound, without floating-point noise. */
const gridValue = (index: number, step: number): number =>
  clampToSlider(Number((sliderBounds.value.min + index * step).toPrecision(15)))

const moveThumb = (thumb: number, value: number) => {
  const [start, end] = localValue.value
  localValue.value =
    thumb === 0 ? [Math.min(value, end), end] : [start, Math.max(value, start)]
}

const onSliderInput = (next: number[]) => {
  const step = sliderStep.value
  next.forEach((value, thumb) => {
    const current = localValue.value[thumb]
    if (current == null || value === current) {
      return
    }
    if (!step) {
      moveThumb(thumb, value)
      return
    }

    const { min, max } = sliderBounds.value
    const snapped = gridValue(Math.round((value - min) / step), step)
    // The upper bound and the current value may be off the grid: they stay reachable.
    const nearest = [snapped, max, current].reduce((best, candidate) =>
      Math.abs(candidate - value) < Math.abs(best - value) ? candidate : best
    )
    moveThumb(thumb, nearest)
  })
}

const FALLBACK_KEYBOARD_STEP = 0.1

const resolveKeyboardValue = (
  event: KeyboardEvent,
  value: number
): number | undefined => {
  const { min, max } = sliderBounds.value
  const step = sliderStep.value ?? FALLBACK_KEYBOARD_STEP
  const arrowSteps = event.shiftKey ? 3 : event.ctrlKey ? 2 : 1
  const pageSteps = Math.max(10, Math.round((max - min) / step / 10))
  const moves: Record<string, number> = {
    ArrowRight: arrowSteps,
    ArrowUp: arrowSteps,
    ArrowLeft: -arrowSteps,
    ArrowDown: -arrowSteps,
    PageUp: pageSteps,
    PageDown: -pageSteps,
    Home: -Infinity,
    End: Infinity,
  }
  const move = moves[event.key]
  if (move == null) {
    return undefined
  }
  if (!Number.isFinite(move)) {
    return move < 0 ? min : max
  }

  // From a value off the grid, the first step goes to the next grid value in that direction.
  const position = Number(((value - min) / step).toFixed(6))
  const origin = move > 0 ? Math.floor(position) : Math.ceil(position)
  return gridValue(origin + move, step)
}

const flushKeyboardEmit = () => {
  if (isKeyboardEmitPending.value) {
    emitRange()
  }
}

const onSliderKeydown = (event: KeyboardEvent) => {
  if (event.key === 'Enter') {
    flushKeyboardEmit()
    return
  }

  const slider = event.currentTarget as HTMLElement
  const thumb = [...slider.querySelectorAll('[role="slider"]')].indexOf(
    event.target as Element
  )
  const current = localValue.value[thumb]
  if (current == null) {
    return
  }
  const value = resolveKeyboardValue(event, current)
  if (value == null) {
    return
  }

  event.preventDefault()
  moveThumb(thumb, value)
  if (localValue.value[thumb] !== current) {
    startKeyboardEmit()
  }
}

// Leaving the filter sends the pending value at once, before the click that may reset the filters.
const onFocusOut = (event: FocusEvent) => {
  const root = event.currentTarget as HTMLElement
  if (!root.contains(event.relatedTarget as Node | null)) {
    flushKeyboardEmit()
  }
}

const buckets = computed(() => props.aggregation?.buckets ?? [])

const hasInformativeBuckets = computed(() => {
  const nonEmpty = buckets.value.filter(bucket => (bucket.count ?? 0) > 0)
  return nonEmpty.length > 1
})

const maxBucketCount = computed(() =>
  Math.max(1, ...buckets.value.map(bucket => bucket.count ?? 0))
)

const sparkBars = computed<RangeBucketDatum[]>(() =>
  buckets.value.map((bucket, index) => {
    const count = bucket.count ?? 0
    return {
      key: `${bucket.key ?? index}-${bucket.to ?? ''}`,
      heightPct: Math.round((count / maxBucketCount.value) * 100),
      count,
      from: parseNumericBound(bucket.key),
      to: parseNumericBound(bucket.to),
      missing: bucket.missing ?? false,
    }
  })
)

const showSparkline = computed(
  () => sparkBars.value.length > 0 && hasInformativeBuckets.value
)

const hasActiveRange = computed(
  () =>
    props.modelValue?.operator === 'range' &&
    (props.modelValue.min != null || props.modelValue.max != null)
)

const selectedNumericRange = computed(() => toNumericRange(localValue.value))

const isBarActive = (bar: RangeBucketDatum): boolean => {
  if (!hasActiveRange.value || bar.missing) {
    return false
  }
  const [min, max] = selectedNumericRange.value
  const from = bar.from ?? min
  const to = bar.to ?? max
  return to >= min && from <= max
}

const rangeLabel = computed(() => {
  if (!props.modelValue || props.modelValue.operator !== 'range') {
    return null
  }

  const { min, max } = props.modelValue
  if (min == null && max == null) {
    return null
  }

  return `${formatBoundary(min)} → ${formatBoundary(max)}`
})

const emitRange = () => {
  stopKeyboardEmit()
  if (!props.field.mapping) {
    return
  }

  const [min, max] = toNumericRange(localValue.value)

  emit('update:modelValue', {
    field: props.field.mapping,
    operator: 'range',
    min,
    max,
  })
}

const onBarClick = (bar: RangeBucketDatum) => {
  if (bar.missing || bar.from == null || !props.field.mapping) {
    return
  }

  stopKeyboardEmit()
  const [min, max] = resolveSliderRange(bar.from, bar.to)
  localValue.value = [min, max]

  emit('update:modelValue', {
    field: props.field.mapping,
    operator: 'range',
    min: bar.from,
    max: bar.to,
  })
}
</script>

<style scoped lang="sass">
.category-filter-numeric
  display: flex
  flex-direction: column

  &__header
    display: flex
    justify-content: space-between
    align-items: baseline
    margin-bottom: var(--space-8)

  &__title
    font-size: 1rem
    font-weight: 600
    margin: 0

  &__range
    margin: 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-secondary))

  &__spark
    display: flex
    align-items: flex-end
    gap: var(--space-4)
    height: 36px
    margin-bottom: var(--space-4)
    padding-inline: var(--space-4)

  &__spark-bar
    flex: 1 1 0
    min-width: 2px
    border: 0
    padding: 0
    border-radius: var(--radius-small, 2px) var(--radius-small, 2px) 0 0
    background: rgba(var(--v-theme-primary), 0.18)
    cursor: pointer
    transition: height var(--duration-medium) var(--ease-standard), background-color var(--duration-medium) var(--ease-standard)

    &:hover
      background: rgba(var(--v-theme-primary), 0.4)

    &--active
      background: rgba(var(--v-theme-primary), 0.7)

    &--empty
      cursor: default
      background: rgba(var(--v-theme-on-surface), 0.06)

  &__slider
    margin-top: 0
    width: 100%
    min-width: 0
</style>
