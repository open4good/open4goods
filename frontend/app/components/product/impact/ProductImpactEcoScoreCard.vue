<template>
  <article v-if="score" class="impact-ecoscore">
    <p v-if="impactStatus" class="impact-ecoscore__disclaimer">
      {{ $t('components.impactScore.v2.disclaimer') }}
    </p>
    <p
      v-if="placementText"
      class="impact-ecoscore__disclaimer"
      data-test="reserved-place"
    >
      {{ placementText }}
    </p>
    <div v-if="aiImpactText" class="impact-ecoscore__ai-text mb-6">
      <v-icon
        :icon="mdiRobot"
        size="small"
        class="mr-2 text-action-secondary"
      />
      <span>{{ aiImpactText }}</span>
    </div>

    <v-row v-if="hasDetailContent" class="ma-n2">
      <v-col cols="12" :md="shouldDisplayRadar ? 8 : 12" class="pa-2">
        <ProductImpactDetailsTable
          v-if="detailScores.length"
          class="impact-ecoscore__analysis-details h-100"
          :scores="detailScores"
          :product-name="productName"
          :product-brand="productBrand"
          :product-model="productModel"
          :product-image="productImage"
          :vertical-title="verticalTitle"
          :expanded-score-id="expandedScoreId"
        />
      </v-col>

      <v-col v-if="shouldDisplayRadar" cols="12" md="4" class="pa-2">
        <div class="impact-ecoscore__analysis-radar">
          <ImpactScore
            :score="normalizedScore"
            :min="scoreMin"
            :max="scoreMax"
            :show-methodology="false"
            :show-min-max="false"
            :vertical-home-url="verticalHomeUrl ?? ''"
            size="lg"
            class="align-self-center w-100"
            :v2="impactStatus ?? null"
            :position-level="positionLevel"
            :vertical-plural-name="verticalTitle"
          />
          <ProductImpactRadarChart
            class="impact-ecoscore__analysis-radar-chart"
            :axes="radarAxes"
            :series="chartSeries"
            :product-name="productName"
          />
        </div>
      </v-col>
    </v-row>
  </article>
  <article
    v-else-if="impactStatus && impactStatus.status === 'NOT_RATED'"
    class="impact-ecoscore impact-ecoscore--empty"
  >
    <ImpactScoreNotRated
      :status="impactStatus"
      :methodology-href="ecoscorePath ?? ''"
    />
    <p class="impact-ecoscore__disclaimer">
      {{ $t('components.impactScore.v2.disclaimer') }}
    </p>
  </article>
  <article v-else class="impact-ecoscore impact-ecoscore--empty">
    <div class="impact-ecoscore__empty-content">
      <h3 class="impact-ecoscore__empty-title">
        {{ $t('product.impact.notRated.title') }}
      </h3>
      <p class="impact-ecoscore__empty-desc">
        {{ $t('product.impact.notRated.description') }}
      </p>
      <NuxtLink
        :to="methodologyHref"
        class="impact-ecoscore__cta mt-4"
        :aria-label="$t('product.impact.methodologyLinkAria')"
      >
        <span>{{ $t('product.impact.methodologyLink') }}</span>
        <v-icon :icon="mdiArrowTopRight" size="18" />
      </NuxtLink>
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed, provide } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiRobot, mdiArrowTopRight } from '@mdi/js'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNotRated from '~/components/shared/ui/ImpactScoreNotRated.vue'
import type { ProductImpactScoreStatusDto } from '~~/shared/api-client'
import {
  resolveCoveragePercent,
  type ImpactScorePositionLevel,
} from '~/utils/_impact-score-v2'
import ProductImpactDetailsTable from './ProductImpactDetailsTable.vue'
import ProductImpactRadarChart from './ProductImpactRadarChart.vue'
import { impactMethodologyHrefKey } from './impact-types'
import type { ScoreView } from './impact-types'
import {
  resolveEcoscorePath,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

interface RadarAxisEntry {
  id: string
  name: string
  attributeValue: string | null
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
  score: ScoreView | null
  verticalHomeUrl?: string | null
  detailScores?: ScoreView[]
  showRadar?: boolean
  radarAxes?: RadarAxisEntry[]
  chartSeries?: RadarSeriesEntry[]
  productName?: string
  productBrand?: string
  productModel?: string
  productImage?: string
  verticalTitle?: string
  expandedScoreId?: string | null
  impactStatus?: ProductImpactScoreStatusDto | null
  /** Rank level of the panel; undefined keeps the historical wording. */
  positionLevel?: ImpactScorePositionLevel | null
  aiImpactText?: string | null
  scoreMin?: number
  scoreMax?: number
}>()

const { locale, t: $t } = useI18n()
const detailScores = computed(() => props.detailScores ?? [])
const radarAxes = computed(() => props.radarAxes ?? [])
const chartSeries = computed(() => props.chartSeries ?? [])
const productName = computed(() => props.productName ?? '')
const productBrand = computed(() => props.productBrand ?? '')
const productModel = computed(() => props.productModel ?? '')
const productImage = computed(() => props.productImage ?? '')
const verticalTitle = computed(() => props.verticalTitle ?? '')
const aiImpactText = computed(() => props.aiImpactText ?? '')
const shouldDisplayRadar = computed(() =>
  Boolean(
    props.showRadar &&
    radarAxes.value.length >= 3 &&
    chartSeries.value.length > 0
  )
)
const hasDetailContent = computed(
  () => shouldDisplayRadar.value || detailScores.value.length > 0
)

// Why the rank differs from the order of the scores (GOU-5744).
const placementText = computed(() => {
  const placement = props.impactStatus?.placement
  const percent = resolveCoveragePercent(props.impactStatus?.realWeightCoverage)
  if (!placement || percent === null) return ''
  return placement === 'RESERVED'
    ? $t('components.impactScore.v2.placementReserved', { percent })
    : $t('components.impactScore.v2.placementHeldBack', { percent })
})

const scoreMin = computed(() => props.scoreMin ?? 0)
const scoreMax = computed(() => props.scoreMax ?? 20)

const normalizedScore = computed(() => {
  const rawValue = Number.isFinite(props.score?.value)
    ? Number(props.score?.value)
    : null

  if (rawValue == null) {
    return 0
  }

  // The ECOSCORE value is already on the 0-20 scale from the backend.
  // Clamp to [0, 20] to prevent display issues.
  return Math.max(0, Math.min(rawValue, 20))
})

const ecoscorePath = computed(() =>
  resolveEcoscorePath(props.verticalHomeUrl, locale.value)
)

const methodologyHref = computed(
  () =>
    ecoscorePath.value ??
    resolveLocalizedRoutePath('impact-score', locale.value)
)

provide(impactMethodologyHrefKey, methodologyHref)

defineExpose({})
</script>

<style scoped>
.impact-ecoscore {
  display: flex;
  flex-direction: column;
  gap: 1.5rem;
  min-height: 100%;
}

.impact-ecoscore__header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 1rem;
}

.impact-ecoscore__header-main {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  max-width: 38ch;
}

.impact-ecoscore__title {
  margin: 0;
  font-size: clamp(1.4rem, 2.5vw, 2rem);
  font-weight: 700;
}

.impact-ecoscore__description {
  margin: 0.5rem 0 0;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  font-size: 0.95rem;
}

.impact-ecoscore__score {
  display: flex;
  justify-content: flex-start;
}

.impact-ecoscore__analysis {
  display: grid;
  grid-template-columns: 1fr;
  gap: 1.5rem;
  align-items: stretch;
}

.impact-ecoscore__analysis-radar {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  width: 100%;
}

.impact-ecoscore__analysis-radar-chart {
  flex: 1 1 auto;
  min-height: 400px;
}

.impact-ecoscore__analysis-details--full {
  grid-column: 1 / -1;
}

.impact-ecoscore__cta {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.6rem 1.1rem;
  border-radius: 999px;
  text-decoration: none;
  font-weight: 600;
  font-size: 0.95rem;
  color: rgb(var(--v-theme-action-secondary));
  background: rgba(var(--v-theme-surface-default), 0.9);
  box-shadow: var(
    --shadow-1,
    0 10px 28px rgba(var(--v-theme-legacy-slate), 0.12)
  );
  transition:
    transform 0.2s ease,
    box-shadow 0.2s ease,
    background-color 0.2s ease;
}

.impact-ecoscore__cta:hover,
.impact-ecoscore__cta:focus-visible {
  transform: translateY(-2px);
  background: rgba(var(--v-theme-surface-default), 1);
  box-shadow: var(
    --shadow-2,
    0 16px 32px rgba(var(--v-theme-legacy-slate), 0.18)
  );
}

.impact-ecoscore__cta:focus-visible {
  outline: none;
  box-shadow: 0 0 0 3px rgba(var(--v-theme-accent-primary-highlight), 0.35);
}

.impact-ecoscore--empty {
  align-items: center;
  justify-content: center;
  text-align: center;
}

.impact-ecoscore__placeholder {
  font-size: 0.95rem;
  color: rgba(var(--v-theme-text-secondary), 0.85);
}

.impact-ecoscore__empty-content {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.5rem;
  padding: 2rem;
}

.impact-ecoscore__empty-title {
  font-size: 1.5rem;
  font-weight: 700;
  margin: 0;
}

.impact-ecoscore__empty-desc {
  font-size: 1rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  margin: 0;
}

@media (max-width: 768px) {
  .impact-ecoscore {
    padding-left: 1rem;
    padding-right: 1rem;
  }

  .impact-ecoscore__header-main {
    max-width: 100%;
  }

  .impact-ecoscore__cta {
    width: 100%;
    justify-content: center;
  }
}

/* Analysis grid layout removed as it's now single column usually */

@media (min-width: 640px) {
  .impact-ecoscore__analysis-radar-chart {
    min-height: 420px;
  }
}

@media (min-width: 1280px) {
  .impact-ecoscore__analysis-radar-chart {
    min-height: 460px;
  }
}
</style>
