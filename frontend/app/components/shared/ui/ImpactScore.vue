<template>
  <!-- Compact pill (product hero verdict): score and tone only. The tone
       follows the V2 position level when there is one, never fixed score
       thresholds, and its text colour passes 4.5:1 on its fill. -->
  <span
    v-if="normalizedVariant === 'badge'"
    class="impact-score-badge"
    :class="`impact-score-badge--${badgeTone}`"
    role="img"
    :aria-label="ariaLabel"
  >
    <span class="impact-score-badge__value">{{
      isUnrated ? '–' : formattedScoreValue
    }}</span>
    <span v-if="!isUnrated" class="impact-score-badge__max"
      >/{{ rangeMax }}</span
    >
  </span>
  <div
    v-else
    class="impact-score-panel"
    :class="[
      `impact-score-panel--${normalizedSize}`,
      `impact-score-panel--${normalizedVariant}`,
      `impact-score-panel--${accentStep}`,
      {
        'impact-score-panel--banner': banner,
        'impact-score-panel--flat': flat,
      },
    ]"
    role="img"
    :aria-label="ariaLabel"
  >
    <v-tooltip
      v-if="v2Context && flat"
      activator="parent"
      location="top"
      max-width="320"
    >
      {{ v2ContextText }}
    </v-tooltip>
    <v-tooltip
      v-else-if="!v2Context && percentile !== null"
      activator="parent"
      location="top"
    >
      {{
        t('product.verdict.percentileTooltip', {
          percentile,
          category: category || t('product.verdict.itsCategory'),
        })
      }}
    </v-tooltip>
    <!-- Main Content -->
    <div class="impact-score-panel__top">
      <div v-if="!banner && !flat" class="impact-score-panel__col-cta">
        <CtaCard
          :title="t('category.filters.ecoscore.title')"
          :subtitle="t('category.filters.ecoscore.cta', { category: '' })"
          :icon="mdiLeaf"
          :to="methodologyHref"
          flat
          class="impact-score-panel__cta-card"
        />
      </div>
      <div class="impact-score-panel__col-left">
        <div v-if="!isUnrated" class="impact-score-panel__score justify-center">
          <span class="impact-score-panel__score-value">{{
            formattedScoreValue
          }}</span>
          <span class="impact-score-panel__score-out">/ 20</span>
        </div>
        <div
          v-if="
            qualitativeLabel &&
            !(v2Status && !v2Level) &&
            (isUnrated || (normalizedSize !== 'xxs' && normalizedSize !== 'xs'))
          "
          class="impact-score-panel__qualitative text-body-small text-center font-weight-bold mt-1"
          style="
            color: var(--impact-accent);
            text-transform: uppercase;
            letter-spacing: 0.05em;
          "
        >
          {{ qualitativeLabel }}
        </div>
      </div>

      <div v-if="shouldShowMeta" class="impact-score-panel__col-right">
        <div
          v-if="(showRange && showMinMax) || percentile !== null"
          class="impact-score-panel__meta-grid"
        >
          <template v-if="showRange && showMinMax">
            <span class="impact-score-panel__label">{{
              t('components.impactScore.min')
            }}</span>
            <span
              class="impact-score-panel__value"
              :class="`impact-score-panel--${getScaleStep(rangeMin)}`"
            >
              {{
                n(rangeMin, {
                  maximumFractionDigits: 1,
                  minimumFractionDigits: 0,
                })
              }}
            </span>

            <span class="impact-score-panel__label">{{
              t('components.impactScore.max')
            }}</span>
            <span
              class="impact-score-panel__value"
              :class="`impact-score-panel--${getScaleStep(rangeMax)}`"
            >
              {{
                n(rangeMax, {
                  maximumFractionDigits: 1,
                  minimumFractionDigits: 0,
                })
              }}
            </span>
          </template>

          <template v-if="percentile !== null">
            <span class="impact-score-panel__label"
              >{{ t('product.verdict.percentileLabel') }} :</span
            >
            <span
              class="impact-score-panel__value font-weight-bold text-success"
            >
              {{ t('product.verdict.percentileValue', { percentile }) }}
            </span>
          </template>
        </div>
        <v-btn
          v-if="showMethodology"
          class="impact-score-panel__cta"
          variant="flat"
          density="compact"
          size="x-small"
          rounded="pill"
          :to="methodologyHref"
        >
          {{ t('product.impact.methodologyShort') }}
        </v-btn>
      </div>
    </div>

    <div
      v-if="shouldShowBar && showProgressBar"
      class="impact-score-panel__bar"
      aria-hidden="true"
    >
      <div class="impact-score-panel__track">
        <div
          class="impact-score-panel__fill"
          :style="{ width: `${Math.round(progress * 100)}%` }"
        />
      </div>
    </div>

    <div
      v-if="v2Context && !flat && showV2Context"
      class="impact-score-panel__context"
      :aria-label="t('components.impactScore.v2.contextAria')"
    >
      <span class="impact-score-panel__context-text">{{ v2ContextText }}</span>
      <NuxtLink :to="methodologyHref" class="impact-score-panel__context-link">
        {{ t('components.impactScore.v2.howCalculated') }}
      </NuxtLink>
    </div>

    <!-- Footer -->
    <div v-if="banner" class="impact-score-panel__footer">
      <!-- Left: Icon + Link -->
      <div class="impact-score-panel__footer-left">
        <v-icon
          v-if="!v2Status"
          :icon="mdiLeaf"
          size="16"
          class="impact-score-panel__footer-icon"
        />
        <NuxtLink :to="methodologyHref" class="impact-score-panel__footer-link">
          <div class="impact-score-panel__footer-title">
            {{ t('product.impact.scoreName') }}
          </div>
          <div v-if="category" class="impact-score-panel__footer-category">
            {{ category }}
          </div>
        </NuxtLink>
      </div>

      <!-- Center: Brand - Model, only when given -->
      <template v-if="brand || model">
        <div class="impact-score-panel__separator" />
        <div class="impact-score-panel__footer-center">
          <div v-if="brand" class="impact-score-panel__footer-brand">
            {{ brand }}
          </div>
          <div v-if="model" class="impact-score-panel__footer-model">
            {{ model }}
          </div>
        </div>
      </template>

      <!-- Right: Generation Date, only when given -->
      <template v-if="formattedDate">
        <div class="impact-score-panel__separator" />
        <div class="impact-score-panel__footer-right">
          <span>{{ formattedDate }}</span>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { mdiLeaf } from '@mdi/js'
import { computed } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  resolveEcoscorePath,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import CtaCard from '~/components/shared/CtaCard.vue'
import { getImpactLevel } from '~/utils/_product-verdict'
import {
  resolveBetterThanPercent,
  resolvePositionLevel,
} from '~/utils/_impact-score-v2'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import {
  formatKnownCriteria,
  formatMethodLine,
  isImpactScoreV3,
} from '~/utils/_impact-score-v3'
import type { ProductImpactScoreStatusDto } from '~~/shared/api-client'

const props = defineProps({
  score: {
    type: Number,
    required: true,
  },
  min: {
    type: Number,
    default: 0,
  },
  max: {
    type: Number,
    default: 20,
  },
  size: {
    type: String as PropType<
      'xxs' | 'xs' | 'sm' | 'md' | 'lg' | 'xl' | 'small' | 'medium' | 'default'
    >,
    default: 'md',
  },
  variant: {
    type: String as PropType<'default' | 'corner' | 'badge'>,
    default: 'default',
  },
  showMethodology: {
    type: Boolean,
    default: true,
  },
  verticalHomeUrl: {
    type: String,
    default: null,
  },
  showRange: {
    type: Boolean,
    default: true,
  },
  /** Fixed number of decimals for the displayed score (brand scores, ranked
   * on the value rounded to the hundredth). Default: up to one decimal. */
  fractionDigits: {
    type: Number as PropType<number | null>,
    default: null,
  },
  /** Show the raw Min/Max scale bounds alongside the /20 score. Product
   * hero/impact usages disable this — showing a second numeric scale next
   * to the score reads as two conflicting scores. */
  showMinMax: {
    type: Boolean,
    default: true,
  },
  showProgressBar: {
    type: Boolean,
    default: true,
  },
  banner: {
    type: Boolean,
    default: false,
  },
  flat: {
    type: Boolean,
    default: false,
  },
  brand: {
    type: String,
    default: '',
  },
  model: {
    type: String,
    default: '',
  },
  date: {
    type: [String, Number, Date],
    default: null,
  },
  category: {
    type: String,
    default: '',
  },
  ranking: {
    type: Number,
    default: null,
  },
  count: {
    type: Number,
    default: null,
  },
  /** `scores.impactScore` of the product, only when the vertical is in
   * method V2 (see `resolveImpactScoreV2`). Null keeps the V1 rendering. */
  v2: {
    type: Object as PropType<ProductImpactScoreStatusDto | null>,
    default: null,
  },
  /** Plural name of the vertical ("téléviseurs"); falls back to "products". */
  verticalPluralName: {
    type: String,
    default: '',
  },
  /** Show the V2 context line (position, criteria, date, method). */
  showV2Context: {
    type: Boolean,
    default: true,
  },
  /** Rank level in the category, V1 included (GOU-4068).
   * Undefined keeps the historical wording; a level or null names the rank
   * or no level at all, never a fixed score threshold. */
  positionLevel: {
    type: String as PropType<ImpactScorePositionLevel | null>,
    default: undefined,
  },
})

// A product without a score is "not rated", never "weak".
const isUnrated = computed(
  () => props.score === null || props.score === undefined
)

const v2Status = computed(() => props.v2)
const v2Level = computed(() => resolvePositionLevel(props.v2?.level))
const rankLevel = computed(() =>
  props.positionLevel === undefined
    ? undefined
    : resolvePositionLevel(props.positionLevel)
)

const qualitativeLevel = computed(() => {
  if (isUnrated.value) return 'unrated'
  return getImpactLevel(props.score)
})

// V2: the label is computed on the position by the front-api, never on
// fixed score thresholds.
const qualitativeLabel = computed(() => {
  // Version 3: the context line gives the rank in percent, the only scale of words.
  if (!isUnrated.value && isImpactScoreV3(v2Status.value)) return ''
  if (rankLevel.value !== undefined && !isUnrated.value) {
    return rankLevel.value
      ? t(`components.impactScore.v2.positionLevels.${rankLevel.value}`)
      : ''
  }
  if (v2Status.value) {
    return v2Level.value
      ? t(`components.impactScore.v2.positionLevels.${v2Level.value}`)
      : ''
  }
  return t(`product.verdict.levels.${qualitativeLevel.value}`)
})

const formatScoredAt = (value: number | null | undefined) => {
  if (typeof value !== 'number' || !Number.isFinite(value)) return ''
  return new Intl.DateTimeFormat(locale.value, {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(value))
}

const v2Context = computed(() => {
  const status = v2Status.value
  if (!status || status.status === 'NOT_RATED') return null
  return status
})

const v2ContextText = computed(() => {
  const status = v2Context.value
  if (!status) return ''
  const parts: string[] = []
  const percent = resolveBetterThanPercent(status)
  if (percent !== null) {
    parts.push(
      t('components.impactScore.v2.betterThan', {
        percent,
        count: n(status.ratedCount ?? 0),
        items:
          props.verticalPluralName.trim() ||
          t('components.impactScore.v2.productsFallback'),
      })
    )
  } else if (status.ratedCount === 1) {
    parts.push(t('components.impactScore.v2.onlyRated'))
  }
  if (isImpactScoreV3(status)) {
    return [
      ...parts,
      formatKnownCriteria(status, { t, locale: locale.value }),
      formatMethodLine(status, { t, locale: locale.value }),
    ]
      .filter(Boolean)
      .join(' · ')
  }
  if (status.totalCriteriaCount != null && status.realCriteriaCount != null) {
    parts.push(
      t(
        'components.impactScore.v2.criteria',
        { count: status.realCriteriaCount, total: status.totalCriteriaCount },
        status.realCriteriaCount
      )
    )
  }
  const date = formatScoredAt(status.scoredAt)
  if (date) parts.push(t('components.impactScore.v2.scoredAt', { date }))
  if (status.methodologyVersion != null) {
    parts.push(
      t('components.impactScore.v2.method', {
        version: status.methodologyVersion,
      })
    )
  }
  return parts.join(' · ')
})

// The backend ranks scores in ascending order: 0 is the lowest score and
// count - 1 the highest, so the ranking is the number of products below.
const percentile = computed(() => {
  if (props.ranking === null || props.count === null || props.count <= 1) {
    return null
  }
  const pct = Math.round((props.ranking / (props.count - 1)) * 100)
  return Math.max(0, Math.min(pct, 100))
})

const { t, n, d, locale } = useI18n()

const methodologyHref = computed(
  () =>
    resolveEcoscorePath(props.verticalHomeUrl, locale.value) ??
    resolveLocalizedRoutePath('impact-score', locale.value)
)

const sanitizeNumber = (value: number, fallback: number) =>
  Number.isFinite(value) ? value : fallback

const rangeMin = computed(() => sanitizeNumber(props.min, 0))
const rangeMax = computed(() => sanitizeNumber(props.max, 20))
const displayScore = computed(() => sanitizeNumber(props.score, 0))

const progress = computed(() => {
  if (isUnrated.value) return 0
  const min = rangeMin.value
  const max = rangeMax.value

  if (max <= min) {
    return 0
  }

  const clamped = Math.min(Math.max(displayScore.value, min), max)
  return (clamped - min) / (max - min)
})

// Accent step based on progress for color theming (low/mid/high)
const accentStep = computed(() => {
  if (isUnrated.value) return 'unrated'
  if (rankLevel.value) return positionTone(rankLevel.value)
  if (progress.value < 1 / 3) return 'low'
  if (progress.value < 2 / 3) return 'mid'
  return 'high'
})

function positionTone(level: ImpactScorePositionLevel) {
  if (level === 'excellent' || level === 'good') return 'high'
  return level === 'fair' ? 'mid' : 'low'
}

// Helper to determine step for raw values relative to global scale (0-20)
// < 1/3 (6.66) -> low
// < 2/3 (13.33) -> mid
// >= 13.33 -> high
const getScaleStep = (val: number) => {
  const ratio = val / 20
  if (ratio < 1 / 3) return 'low'
  if (ratio < 2 / 3) return 'mid'
  return 'high'
}

const normalizedSize = computed(() => {
  const size = props.size

  if (size === 'small') return 'xs'
  if (size === 'medium' || size === 'default') return 'md'
  return size
})

const normalizedVariant = computed(() =>
  props.variant === 'corner' || props.variant === 'badge'
    ? props.variant
    : 'default'
)

// Tone of the badge variant: the V2 position level when the vertical is in
// method V2, else the third of the 0-20 scale.
const badgeTone = computed(() => {
  if (isUnrated.value) return 'unrated'
  if (v2Level.value) return positionTone(v2Level.value)
  return accentStep.value
})

const formattedScoreValue = computed(() =>
  n(displayScore.value, {
    maximumFractionDigits: props.fractionDigits ?? 1,
    minimumFractionDigits: props.fractionDigits ?? 0,
  })
)

const ariaLabel = computed(() =>
  isUnrated.value
    ? t('product.verdict.levels.unrated')
    : t('components.impactScore.svgAriaLabel', {
        score: formattedScoreValue.value,
      })
)

const hasMeta = computed(() => props.showMethodology || props.showRange)

const shouldShowMeta = computed(
  () => normalizedVariant.value === 'default' && hasMeta.value && !props.flat
)

const shouldShowBar = computed(
  () => normalizedVariant.value === 'default' && !isUnrated.value
)

const formattedDate = computed(() => {
  if (!props.date) return ''
  const dateObj = props.date instanceof Date ? props.date : new Date(props.date)
  return d(dateObj, 'short')
})
</script>

<style scoped>
.impact-score-badge {
  display: inline-flex;
  align-items: baseline;
  justify-content: center;
  gap: 1px;
  min-width: 4.25rem;
  padding: 0.55rem 0.7rem;
  border-radius: 12px;
  font-weight: 700;
  line-height: 1;
  white-space: nowrap;
  background: rgb(var(--v-theme-impact-tone-unrated-bg));
  color: rgb(var(--v-theme-impact-tone-unrated-text));
}

.impact-score-badge__value {
  font-size: 1.5rem;
}

.impact-score-badge__max {
  font-size: 0.8rem;
  font-weight: 600;
}

.impact-score-badge--high {
  background: rgb(var(--v-theme-impact-tone-high-bg));
  color: rgb(var(--v-theme-impact-tone-high-text));
}

.impact-score-badge--mid {
  background: rgb(var(--v-theme-impact-tone-mid-bg));
  color: rgb(var(--v-theme-impact-tone-mid-text));
}

.impact-score-badge--low {
  background: rgb(var(--v-theme-impact-tone-low-bg));
  color: rgb(var(--v-theme-impact-tone-low-text));
}
/* Impact Score Panel */
.impact-score-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px 12px;
  border-radius: 22px;
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.22);
  background: rgba(var(--v-theme-surface), 0.3);
  box-shadow: 0 14px 30px rgba(15, 23, 42, 0.1);
  overflow: hidden;
  isolation: isolate;
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
}

.impact-score-panel::before {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-primary), 0.08),
    rgba(var(--v-theme-surface), 0)
  );
  opacity: 0.75;
  z-index: 0;
  pointer-events: none;
}

/* Accent color variants */
.impact-score-panel--unrated {
  --impact-accent: rgb(var(--v-theme-on-surface-variant, 117, 117, 117));
}
.impact-score-panel--low {
  --impact-accent: rgb(var(--v-theme-error));
}
.impact-score-panel--mid {
  --impact-accent: rgb(var(--v-theme-warning));
}
.impact-score-panel--high {
  --impact-accent: rgb(var(--v-theme-success));
}

.impact-score-panel__context {
  position: relative;
  z-index: 1;
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  justify-content: center;
  font-size: 0.75rem;
  line-height: 1.3;
  text-align: center;
  color: rgba(var(--v-theme-on-surface), 0.75);
}

.impact-score-panel__context-link {
  color: rgb(var(--v-theme-primary));
  text-decoration: underline;
}

/* DA v1 (GOU-4090): `primary` is the action fill, never text (1.6:1); a link reads `text.link`. */
.v-theme--nudger-v1 .impact-score-panel__context-link,
.v-theme--dark-v1 .impact-score-panel__context-link {
  color: rgb(var(--v-theme-text-link));
}

.impact-score-panel--flat {
  background: transparent;
  border: none;
  box-shadow: none;
  backdrop-filter: none;
  -webkit-backdrop-filter: none;
}

.impact-score-panel--flat::before {
  display: none;
  background: none;
}

/* Size variants */
.impact-score-panel--xxs {
  padding: 2px 6px 2px;
  border-radius: 8px;
  gap: 2px;
}

.impact-score-panel--xxs .impact-score-panel__score {
  gap: 3px;
}

.impact-score-panel--xxs .impact-score-panel__score-value {
  font-size: 1.1rem;
  font-weight: 700;
}

.impact-score-panel--xxs .impact-score-panel__score-out {
  font-size: 0.75rem;
}

.impact-score-panel--xxs .impact-score-panel__bar {
  display: none;
}

.impact-score-panel--xs {
  padding: 8px 10px 8px;
  border-radius: 14px;
}

.impact-score-panel--xs .impact-score-panel__score-value {
  font-size: 1.8rem;
}

.impact-score-panel--xs .impact-score-panel__bar {
  display: none;
}

.impact-score-panel--sm {
  padding: 12px 14px 10px;
  border-radius: 18px;
}

.impact-score-panel--sm .impact-score-panel__score-value {
  font-size: 2.4rem;
}

.impact-score-panel--md .impact-score-panel__score-value {
  font-size: 2.9rem;
}

.impact-score-panel--lg .impact-score-panel__score-value {
  font-size: 3.4rem;
}

.impact-score-panel--xl {
  padding: 20px 24px 18px;
  border-radius: 26px;
}

.impact-score-panel--xl .impact-score-panel__score-value {
  font-size: 4.2rem;
}

.impact-score-panel--xl .impact-score-panel__bar {
  display: none;
}

/* Variant styles */
.impact-score-panel--corner {
  padding: 6px 8px;
  border-radius: 12px;
  gap: 6px;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.12);
  background: rgba(var(--v-theme-surface), 0.7);
}

.impact-score-panel--corner::before {
  opacity: 0.6;
}

.impact-score-panel--corner .impact-score-panel__score {
  gap: 4px;
}

.impact-score-panel--corner .impact-score-panel__score-value {
  font-size: 1.35rem;
  line-height: 1.1;
}

.impact-score-panel--corner .impact-score-panel__score-out {
  font-size: 0.75rem;
}

/* Top layout */
.impact-score-panel__top {
  position: relative;
  z-index: 1;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-end;
  gap: 6px 14px;
}

/* Score (left column) */
.impact-score-panel__col-cta {
  display: flex;
  align-items: center;
  margin-right: auto;
  padding-right: 16px;
  border-right: 1px solid rgba(var(--v-theme-border-primary-strong), 0.1);
}

.impact-score-panel__col-left {
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
}

.impact-score-panel__score {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  font-variant-numeric: tabular-nums;
  min-width: 0;
}

.impact-score-panel__score-value {
  font-size: 3.1rem;
  line-height: 1;
  font-weight: 700;
  color: var(--impact-accent);
}

.impact-score-panel__score-out {
  font-size: 1.05rem;
  font-weight: 700;
  color: rgba(var(--v-theme-text-neutral-secondary), 0.9);
}

/* Meta (right column: Methodology + Min/Max) */
.impact-score-panel__col-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  min-width: 0;
}

.impact-score-panel__meta-grid {
  display: grid;
  grid-template-columns: max-content max-content;
  column-gap: 8px;
  row-gap: 0;
  align-items: baseline;
  text-align: right;
  font-size: 0.9rem;
  font-variant-numeric: tabular-nums;
  line-height: 1.3;
}

.impact-score-panel__label {
  color: rgba(var(--v-theme-text-neutral-secondary), 0.95);
  font-weight: 600;
  text-align: right;
}

.impact-score-panel__value {
  color: rgba(var(--v-theme-text-neutral-strong), 0.92);
  font-weight: 700;
  text-align: left; /* Values align left */
}

/* Colorize values inside meta grid */
.impact-score-panel__value.impact-score-panel--low {
  color: rgb(var(--v-theme-error));
}
.impact-score-panel__value.impact-score-panel--mid {
  color: rgb(var(--v-theme-warning));
}
.impact-score-panel__value.impact-score-panel--high {
  color: rgb(var(--v-theme-success));
}

/* CTA mini button */
.impact-score-panel__cta {
  margin-bottom: 4px;
  padding-right: 0;
  letter-spacing: 0;
  text-transform: none;
  font-weight: 600;
  justify-content: flex-end;
}

/* Progress bar */
.impact-score-panel__bar {
  position: relative;
  z-index: 1;
}

.impact-score-panel__track {
  height: 10px;
  border-radius: 999px;
  background: rgba(var(--v-theme-border-primary-strong), 0.16);
  overflow: hidden;
}

.impact-score-panel__fill {
  height: 100%;
  border-radius: 999px;
  background: var(--impact-accent);
  width: 0%;
  transition: width 0.3s ease-out;
}

/* === Footer Mode Styles === */
.impact-score-panel__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid rgba(var(--v-theme-border-primary-strong), 0.12);
  min-height: 36px;
}

.impact-score-panel__footer-left,
.impact-score-panel__footer-center,
.impact-score-panel__footer-right {
  display: flex;
  align-items: center;
}

.impact-score-panel__footer-left {
  gap: 6px;
}

.impact-score-panel__footer-icon {
  color: var(--impact-accent);
  opacity: 0.9;
}

.impact-score-panel__footer-link {
  font-size: 0.85rem;
  font-weight: 600;
  color: rgba(var(--v-theme-text-neutral-strong), 0.9);
  text-decoration: none;
  transition: color 0.2s;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.1;
}

.impact-score-panel__footer-link:hover {
  text-decoration: none;
}

.impact-score-panel__footer-link:hover .impact-score-panel__footer-title {
  text-decoration: underline;
  color: var(--impact-accent);
}

.impact-score-panel__footer-category {
  opacity: 0.85;
  font-weight: 400;
  font-size: 0.75rem;
}

.impact-score-panel__footer-center {
  font-size: 0.85rem;
  font-weight: 700;
  color: rgba(var(--v-theme-text-neutral-strong), 0.8);
  text-transform: uppercase;
  letter-spacing: 0.02em;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.1;
}

.impact-score-panel__footer-brand {
  font-weight: 700;
}

.impact-score-panel__footer-model {
  font-size: 0.75rem;
  font-weight: 600;
  opacity: 0.8;
}

.impact-score-panel__footer-right {
  font-size: 0.8rem;
  color: rgba(var(--v-theme-text-neutral-secondary), 0.8);
}

/* Separators */
.impact-score-panel__separator {
  width: 1px;
  height: 16px;
  background: rgba(var(--v-theme-border-primary-strong), 0.2);
  margin: 0 12px;
}
</style>
