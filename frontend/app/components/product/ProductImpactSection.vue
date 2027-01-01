<template>
  <section class="product-impact">
    <ProductSectionHeader
      :title="$t('product.impact.title')"
      :subtitle="subtitle"
    />

    <div class="product-impact__primary">
      <ProductImpactEcoScoreCard
        :score="primaryScore"
        :vertical-home-url="verticalHomeUrl"
        :detail-scores="detailScores"
        :show-radar="showRadar"
        :radar-axes="radarAxes"
        :chart-series="chartSeries"
        :product-name="productName"
        :product-brand="productBrand"
        :product-model="productModel"
        :product-image="productImage"
        :vertical-title="verticalTitle"
        :expanded-score-id="expandedScoreId"
        :score-min="scoreMin"
        :score-max="scoreMax"
        :impact-status="impactStatus"
        :position-level="positionLevel"
      />
    </div>

    <ProductImpactWhyV3
      v-if="impactStatus && isRatedV3"
      class="mt-6"
      :status="impactStatus"
      :scores="scores"
      :score="whyScore"
      :items-label="verticalTitle"
      :methodology-href="whyMethodologyHref"
      :gtin="gtin"
    />
    <ProductImpactWhyThisScore
      v-else-if="impactStatus"
      class="mt-6"
      :status="impactStatus"
      :scores="scores"
      :score="whyScore"
      :items-label="verticalTitle"
      :methodology-href="whyMethodologyHref"
    />

    <ProductImpactHistory
      v-if="showHistory"
      class="mt-6"
      :gtin="gtin"
      :items-label="verticalTitle"
    />

    <!-- EPREL Details Table -->
    <EprelDetailsTable
      v-if="hasEprelData"
      :eprel-data="productEprelData"
      class="mt-6"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, toRef } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import ProductImpactHistory from './impact/ProductImpactHistory.vue'
import ProductImpactWhyThisScore from './impact/ProductImpactWhyThisScore.vue'
import ProductImpactWhyV3 from './impact/ProductImpactWhyV3.vue'
import type { ScoreView } from './impact/impact-types'
import {
  resolveEcoscorePath,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import type { ChartColorKey } from '~~/config/theme/palettes'
import { useChartColors } from '~/composables/useChartColors'
import type {
  ProductEprelDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'
import { formatBrandModelTitle } from '~/utils/_product-title'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import { isImpactScoreV3 } from '~/utils/_impact-score-v3'

interface EprelDataWrapper {
  eprelDatas?: ProductEprelDto
}

type RadarSeriesKey = 'current' | 'best' | 'worst'

interface RadarAxisEntry {
  id: string
  name: string
  attributeValue: string | null
  max?: number
}

interface RadarSeriesEntry {
  key: RadarSeriesKey
  name: string
  values: Array<number | null>
  rawValues?: Array<number | null>
}

interface RadarDataset {
  axes: RadarAxisEntry[]
  series: RadarSeriesEntry[]
}

interface ChartSeriesEntry {
  label: string
  key?: RadarSeriesKey
  values: Array<number | null>
  rawValues?: Array<number | null>
  lineColor: string
  areaColor: string
  symbolColor: string
}

const props = defineProps({
  /** Barcode of the product, for its ImpactScore history. */
  gtin: {
    type: String,
    default: '',
  },
  /** V2 `scores.impactScore` block; null keeps the V1 rendering. */
  impactStatus: {
    type: Object as PropType<ProductImpactScoreStatusDto | null>,
    default: null,
  },
  /** Rank level of the panel (see `resolvePanelPositionLevel`); undefined
   * keeps the historical wording. */
  positionLevel: {
    type: String as PropType<ImpactScorePositionLevel | null>,
    default: undefined,
  },
  sectionId: {
    type: String,
    default: 'impact',
  },
  scores: {
    type: Array as PropType<ScoreView[]>,
    default: () => [],
  },
  radarData: {
    type: Object as PropType<RadarDataset>,
    default: () => ({ axes: [], series: [] }),
  },
  productName: {
    type: String,
    default: '',
  },
  productBrand: {
    type: String,
    default: '',
  },
  productModel: {
    type: String,
    default: '',
  },
  productImage: {
    type: String,
    default: '',
  },
  verticalHomeUrl: {
    type: String,
    default: '',
  },
  verticalTitle: {
    type: String,
    default: '',
  },
  expandedScoreId: {
    type: String as PropType<string | null>,
    default: null,
  },
  aiImpactText: {
    type: String as PropType<string | null>,
    default: null,
  },
  eprelData: {
    type: Object as PropType<EprelDataWrapper>,
    default: null,
  },
  scoreMin: {
    type: Number,
    default: 0,
  },
  scoreMax: {
    type: Number,
    default: 20,
  },
})

const radarData = toRef(props, 'radarData')
const productName = toRef(props, 'productName')
const productBrand = toRef(props, 'productBrand')
const productModel = toRef(props, 'productModel')
const productImage = toRef(props, 'productImage')
const verticalHomeUrl = toRef(props, 'verticalHomeUrl')
const verticalTitle = toRef(props, 'verticalTitle')
const expandedScoreId = toRef(props, 'expandedScoreId')
const productEprelData = toRef(props, 'eprelData')
const { t, locale } = useI18n()

// A brand alone does not name the product: without a model, the sentence says
// "this product" (GOU-5195).
const subtitle = computed(() =>
  productModel.value.trim()
    ? t('product.impact.subtitle', {
        designation: formatBrandModelTitle(
          productBrand.value,
          productModel.value,
          locale.value
        ),
      })
    : t('product.impact.subtitleWithoutModel')
)

const primaryScore = computed(
  () =>
    props.scores.find(score => score.id?.toUpperCase() === 'ECOSCORE') ?? null
)
const whyScore = computed(() => {
  const value = primaryScore.value?.value
  return typeof value === 'number' && Number.isFinite(value)
    ? Math.max(0, Math.min(value, 20))
    : null
})
const whyMethodologyHref = computed(
  () =>
    resolveEcoscorePath(props.verticalHomeUrl, locale.value) ??
    resolveLocalizedRoutePath('impact-score', locale.value)
)
const isRatedV3 = computed(
  () =>
    props.impactStatus?.status === 'RATED' &&
    isImpactScoreV3(props.impactStatus)
)
// Before version 3 the scale moves almost every day: no history can be told (GOU-5827).
const showHistory = computed(() => !!props.gtin && isRatedV3.value)
const detailScores = computed(() =>
  props.scores.filter(score => score.id?.toUpperCase() !== 'ECOSCORE')
)
const radarAxes = computed<RadarAxisEntry[]>(() => radarData.value.axes ?? [])
const availableSeries = computed<RadarSeriesEntry[]>(
  () => radarData.value.series ?? []
)

const { chartColor } = useChartColors()

const RADAR_SERIES_COLOR_KEYS: Record<RadarSeriesKey, ChartColorKey> = {
  current: 'chart-radar-current',
  best: 'chart-radar-best',
  worst: 'chart-radar-worst',
}

const radarSeriesStyle = (key: RadarSeriesKey) => {
  const colorKey = RADAR_SERIES_COLOR_KEYS[key]
  return {
    line: chartColor(colorKey, 0.85),
    area: chartColor(colorKey, key === 'worst' ? 0.2 : 0.25),
    symbol: chartColor(colorKey),
  }
}

const translationKeys: Record<RadarSeriesKey, string> = {
  current: 'product.impact.radarControls.current',
  best: 'product.impact.radarControls.best',
  worst: 'product.impact.radarControls.worst',
}

const chartSeries = computed<ChartSeriesEntry[]>(() => {
  if (!radarAxes.value.length) {
    return []
  }

  return availableSeries.value
    .map((entry): ChartSeriesEntry | null => {
      const style = radarSeriesStyle(entry.key)
      const values = radarAxes.value.map((_, index) => {
        const value = entry.values[index]
        return typeof value === 'number' && Number.isFinite(value)
          ? value
          : null
      })

      const rawValues = 'rawValues' in entry ? entry.rawValues : undefined

      const hasRenderableValue = values.some(value => value !== null)
      if (!hasRenderableValue) {
        return null
      }

      const translationKey = translationKeys[entry.key]
      const label = translationKey
        ? t(translationKey, { product: entry.name })
        : entry.name

      return {
        label,
        key: entry.key,
        values,
        rawValues,
        lineColor: style.line,
        areaColor: style.area,
        symbolColor: style.symbol,
      }
    })
    .filter(
      (seriesEntry): seriesEntry is ChartSeriesEntry => seriesEntry !== null
    )
})

const showRadar = computed(
  () => radarAxes.value.length >= 3 && chartSeries.value.length > 0
)

const hasEprelData = computed(() => !!productEprelData.value?.eprelDatas)
</script>

<style scoped>
.product-impact {
  display: flex;
  flex-direction: column;
  gap: 2rem;
}

.product-impact__header-actions {
  flex-shrink: 0;
}

.product-impact__primary {
  display: flex;
  flex-direction: column;
}

.product-impact__end-of-life {
  border-radius: 16px;
}

.product-impact__end-of-life-body {
  padding: 1.5rem;
}

.product-impact__end-of-life-layout {
  display: flex;
  align-items: flex-start;
  gap: 1.5rem;
}

.product-impact__end-of-life-icon {
  color: rgb(var(--v-theme-state-warning-text));
}

.product-impact__end-of-life-content {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.product-impact__end-of-life-title {
  font-size: 1.15rem;
  font-weight: 700;
  margin: 0;
  color: rgba(var(--v-theme-text-primary), 0.95);
}

.product-impact__end-of-life-description {
  margin: 0;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  line-height: 1.5;
}

.product-impact__end-of-life-details {
  display: grid;
  gap: 0.5rem;
}

.product-impact__end-of-life-detail {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.product-impact__end-of-life-label {
  font-size: 0.95rem;
  color: rgba(var(--v-theme-text-primary), 0.85);
  min-width: 12rem;
}

@media (max-width: 600px) {
  .product-impact__toggle {
    width: 100%;
  }

  .product-impact__end-of-life-layout {
    flex-direction: column;
    align-items: flex-start;
  }

  .product-impact__end-of-life-label {
    min-width: unset;
  }
}

.product-impact__end-of-life-clickable {
  cursor: pointer;
  transition: opacity 0.2s;
}

.product-impact__end-of-life-clickable:hover {
  opacity: 0.8;
}
</style>
