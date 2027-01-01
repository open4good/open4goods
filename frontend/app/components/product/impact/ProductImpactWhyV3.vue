<template>
  <section
    class="impact-why-v3"
    :aria-labelledby="titleId"
    data-testid="impact-why"
  >
    <h3 :id="titleId" class="impact-why-v3__title">
      {{ t('components.impactScore.why.title') }}
    </h3>
    <p v-if="headline">{{ headline }}</p>
    <p v-if="known" data-test="why-known">
      <strong>{{ known }}</strong>
      <template v-if="range">
        <br />{{ t('components.impactScore.v3.rangeHelp', { ...range }) }}
      </template>
    </p>

    <ul v-if="rows.length" class="impact-why-v3__list" role="list">
      <li
        v-for="row in rows"
        :key="row.id"
        class="impact-why-v3__row"
        data-test="why-criterion"
      >
        <div class="impact-why-v3__head">
          <strong>{{ row.label }}</strong>
          <span v-if="row.value">{{ row.value }}</span>
        </div>
        <p>
          {{ row.points }}
          <span v-if="row.lost" class="impact-why-v3__muted">
            · {{ row.lost }}
          </span>
        </p>
        <p v-if="row.scale" class="impact-why-v3__muted">{{ row.scale }}</p>
        <details v-if="row.reason" class="impact-why-v3__reason">
          <summary>
            {{ t('components.impactScore.v3.why.weight') }}
            <span class="d-sr-only">({{ row.label }})</span>
          </summary>
          <p>{{ row.reason }}</p>
          <p v-if="row.sources.length">
            {{ t('components.impactScore.v3.why.source') }}
            <template v-for="(source, index) in row.sources" :key="index">
              <template v-if="index">, </template>
              <a
                v-if="source.url"
                :href="source.url"
                target="_blank"
                rel="noopener noreferrer"
                >{{ source.title || source.url }}</a
              >
              <template v-else>{{ source.title }}</template>
            </template>
          </p>
          <p v-else>{{ t('components.impactScore.v3.why.noSource') }}</p>
        </details>
      </li>
    </ul>

    <p v-if="hasPoints" class="impact-why-v3__muted">
      {{ t('components.impactScore.v3.why.rounded') }}
    </p>
    <p v-if="hasScale" class="impact-why-v3__muted">
      {{ t('components.impactScore.v3.scale.fixedAll', { version }) }}
    </p>
    <!-- A file, not a page: no router link. -->
    <p v-if="rows.length && gtin">
      <a :href="calculationHref" download data-test="why-calculation">{{
        t('components.impactScore.v3.why.calculation')
      }}</a>
      <br />
      <span class="impact-why-v3__muted">
        {{ t('components.impactScore.v3.why.calculationHelp') }}
      </span>
    </p>
    <p class="impact-why-v3__muted">{{ methodLine }}</p>
    <NuxtLink v-if="methodologyHref" :to="methodologyHref">
      {{ t('components.impactScore.v2.howCalculated') }}
    </NuxtLink>
  </section>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  ProductImpactScoreCriterionDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'
import type { ScoreView } from './impact-types'
import { resolveBetterThanPercent } from '~/utils/_impact-score-v2'
import {
  formatCriterionValue,
  formatKnownCriteria,
  formatMethodLine,
  formatScale,
  resolveCriterionPoints,
  resolveNamedSources,
  resolvePossibleRange,
} from '~/utils/_impact-score-v3'
import { pluralChoice } from '~/utils/_plural-choice'

/**
 * "Why this score?" of a rated product in version 3 (GOU-5826): known criteria and possible score, then the points of
 * each criterion, its scale and the reason of its weight. Server rendered, native `<details>`, no tooltip. Without
 * `status.criteria` the score cannot be explained: the block keeps the rank and the count.
 */
const props = defineProps<{
  status: ProductImpactScoreStatusDto
  scores: ScoreView[]
  /** Product score on the 0-20 scale. */
  score: number | null
  /** Plural name of the category items, e.g. "téléviseurs". */
  itemsLabel: string
  methodologyHref: string
  gtin: string
}>()

const { t, n, locale } = useI18n()
const titleId = `impact-why-${useId()}`

const version = computed(() => props.status.methodologyVersion)
const range = computed(() => resolvePossibleRange(props.status))
const known = computed(() =>
  formatKnownCriteria(props.status, { t, locale: locale.value })
)
const methodLine = computed(() =>
  formatMethodLine(props.status, { t, locale: locale.value })
)
const calculationHref = computed(
  () =>
    `/api/products/${encodeURIComponent(props.gtin)}/impact-score-calculation`
)

// Without a rank (no rated offer), nothing is said of the other products.
const headline = computed(() => {
  const percent = resolveBetterThanPercent(props.status)
  if (props.score === null || percent === null || !props.itemsLabel) return ''
  return t('components.impactScore.why.headline', {
    score: n(props.score, {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    }),
    percent,
    items: props.itemsLabel,
  })
})

const scoresById = computed(
  () =>
    new Map(props.scores.map(score => [score.id?.trim().toUpperCase(), score]))
)

const describePoints = (
  criterion: ProductImpactScoreCriterionDto
): { points: string; lost: string } => {
  const result = resolveCriterionPoints(criterion)
  // A brand without value is not counted at a low value: its weight goes to the other criteria.
  if (criterion.type === 'brand' && criterion.status !== 'known') {
    return { points: t('components.impactScore.brandPart.noValue'), lost: '' }
  }
  if (criterion.status === 'notApplicable' || !result) {
    return {
      points:
        criterion.status === 'notApplicable'
          ? t('components.impactScore.v3.why.notApplicable')
          : '',
      lost: '',
    }
  }
  const params = { points: n(result.points), max: n(result.max) }
  const choice = pluralChoice(result.points, locale.value)
  if (criterion.status === 'unknown') {
    return {
      points: t('components.impactScore.v3.why.unknown', params, choice),
      lost: '',
    }
  }
  return {
    points: t('components.impactScore.v3.why.points', params, choice),
    lost:
      result.lost > 0
        ? t(
            'components.impactScore.v3.why.lost',
            { points: n(result.lost) },
            pluralChoice(result.lost, locale.value)
          )
        : '',
  }
}

// The criteria that count the most first, those that do not apply last.
const rows = computed(() =>
  [...(props.status.criteria ?? [])]
    .sort((a, b) => (b.maxPoints ?? -1) - (a.maxPoints ?? -1))
    .map(criterion => {
      const id = criterion.criterion ?? ''
      const score = scoresById.value.get(id.trim().toUpperCase())
      const config = score?.frozen?.config
      const counts = criterion.status !== 'notApplicable'
      const format = { t, n, locale: locale.value, unit: score?.frozen?.unit }
      return {
        id,
        label: score?.label ?? id,
        value: formatCriterionValue(score?.frozen, format),
        ...describePoints(criterion),
        scale: counts ? formatScale(config, format) : '',
        reason: counts ? (config?.reason?.trim() ?? '') : '',
        sources: resolveNamedSources(config),
      }
    })
)
const hasPoints = computed(() =>
  (props.status.criteria ?? []).some(criterion => criterion.maxPoints)
)
const hasScale = computed(() => rows.value.some(row => row.scale))
</script>

<style scoped>
.impact-why-v3 {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 20px;
  border-radius: 16px;
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
  background: rgba(var(--v-theme-on-surface), 0.03);
  font-size: 0.95rem;
  overflow-wrap: anywhere;
}

.impact-why-v3 p {
  max-width: var(--layout-reading-max-width);
  margin: 0;
}

.impact-why-v3__title {
  margin: 0;
  font-size: 1.1rem;
  font-weight: 700;
}

/* Columns fill a wide page beside the reading width (docs/design/echelles.md). */
.impact-why-v3__list {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 360px), 1fr));
  gap: 0 32px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.impact-why-v3__row {
  display: grid;
  align-content: start;
  gap: 4px;
  padding: 12px 0;
  border-top: 1px solid rgb(var(--v-theme-border-subtle));
}

.impact-why-v3__head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 4px 16px;
}

.impact-why-v3__muted {
  font-size: 0.875rem;
  color: rgb(var(--v-theme-text-secondary));
}

.impact-why-v3__reason {
  font-size: 0.875rem;
}

.impact-why-v3__reason summary {
  width: fit-content;
  padding: 4px 0;
  cursor: pointer;
  text-decoration: underline;
}

.impact-why-v3 a {
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
}
</style>
