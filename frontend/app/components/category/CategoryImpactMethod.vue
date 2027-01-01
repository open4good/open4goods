<template>
  <div class="impact-method" data-test="impact-method">
    <section
      class="impact-method__block"
      data-test="method-meaning"
      :aria-labelledby="`${idPrefix}-meaning`"
    >
      <h3 :id="`${idPrefix}-meaning`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.meaning.title') }}
      </h3>
      <p class="impact-method__text" data-test="what-it-means">
        {{
          meaningAudit?.whatItMeansForUsers ||
          t('category.ecoscorePage.method.meaning.fallback', {
            category: categoryLabel,
          })
        }}
      </p>
      <h4 class="impact-method__subtitle">
        {{ t('category.ecoscorePage.method.limits.title') }}
      </h4>
      <v-alert
        v-if="meaningAudit?.notAnAbsoluteFootprint"
        class="impact-method__alert"
        type="warning"
        variant="tonal"
        density="comfortable"
        data-test="not-absolute"
      >
        {{ t('aiAudit.positioning.notAbsoluteWarning') }}
      </v-alert>
      <p
        v-if="meaningAudit?.whatIsMissingVsFullLca"
        class="impact-method__text"
      >
        {{ meaningAudit.whatIsMissingVsFullLca }}
      </p>
      <p
        v-if="meaningAudit?.whyRelativeIsStillUseful"
        class="impact-method__text"
      >
        {{ meaningAudit.whyRelativeIsStillUseful }}
      </p>
      <ul
        v-if="meaningAudit?.mitigations?.length"
        class="impact-method__list"
        data-test="mitigations"
      >
        <li v-for="item in meaningAudit.mitigations" :key="item">
          {{ item }}
        </li>
      </ul>
      <p class="impact-method__text" data-test="disclaimer">
        {{ t('components.impactScore.v2.disclaimer') }}
      </p>
      <p class="impact-method__text">
        {{
          t(
            isV3
              ? 'components.impactScore.v3.method.limits'
              : 'category.ecoscorePage.method.limits.static'
          )
        }}
      </p>
    </section>

    <section
      class="impact-method__block"
      data-test="method-criteria"
      :aria-labelledby="`${idPrefix}-method`"
    >
      <h3 :id="`${idPrefix}-method`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.method.title') }}
      </h3>
      <p class="impact-method__text" data-test="method-version">
        {{
          t('category.ecoscorePage.method.method.version', {
            version: config?.methodologyVersion ?? '—',
            date: lastScoredLabel,
          })
        }}
      </p>
      <p
        v-if="
          minCoveragePercent !== null && (!isV3 || config?.minRealCriteriaCount)
        "
        class="impact-method__text"
        data-test="threshold"
      >
        {{
          t(
            isV3
              ? 'components.impactScore.v3.method.threshold'
              : 'category.ecoscorePage.method.method.threshold',
            {
              percent: minCoveragePercent,
              count: config?.minRealCriteriaCount ?? 0,
            }
          )
        }}
      </p>
      <p class="impact-method__text">
        {{
          t(
            isV3
              ? 'components.impactScore.v3.method.unknown'
              : 'category.ecoscorePage.method.method.redistribution'
          )
        }}
      </p>
      <p v-if="isV3" class="impact-method__text" data-test="weights-origin">
        {{ t('components.impactScore.v3.method.origin') }}
      </p>
      <p
        v-if="reservedPlaces"
        class="impact-method__text"
        data-test="reserved-places"
      >
        {{ t('components.impactScore.v2.reservedPlaces', reservedPlaces) }}
      </p>
      <div class="impact-method__table-wrap">
        <!-- On a phone the rows are grids: explicit roles keep the table readable. -->
        <table
          class="impact-method__table"
          :class="{ 'impact-method__table--v3': isV3 }"
          role="table"
          data-test="criteria-table"
        >
          <caption class="d-sr-only">
            {{
              t(
                isV3
                  ? 'components.impactScore.v3.method.tableCaption'
                  : 'category.ecoscorePage.method.method.tableCaption'
              )
            }}
          </caption>
          <thead role="rowgroup">
            <tr role="row">
              <th scope="col" role="columnheader">
                {{ t('category.ecoscorePage.method.method.criterion') }}
              </th>
              <th scope="col" role="columnheader">
                {{ t('category.ecoscorePage.method.method.weight') }}
              </th>
              <template v-if="isV3">
                <th scope="col" role="columnheader">
                  {{ t('components.impactScore.v3.scale.title') }}
                </th>
                <th scope="col" role="columnheader">
                  {{ t('components.impactScore.v3.method.lowValue') }}
                </th>
              </template>
              <th v-else scope="col" role="columnheader">
                {{ t('category.ecoscorePage.method.method.direction') }}
              </th>
              <th scope="col" role="columnheader">
                {{
                  t(
                    isV3
                      ? 'components.impactScore.v3.method.reason'
                      : 'category.ecoscorePage.method.method.why'
                  )
                }}
              </th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            <tr v-for="row in criteriaRows" :key="row.key" role="row">
              <th scope="row" role="rowheader">{{ row.label }}</th>
              <td role="cell">{{ row.weightLabel }}</td>
              <template v-if="row.v3">
                <td role="cell">{{ row.v3.scale || '—' }}</td>
                <td role="cell">
                  <!-- On a phone the column heads are hidden. -->
                  <span class="impact-method__cell-head" aria-hidden="true">
                    {{ t('components.impactScore.v3.method.lowValue') }}
                  </span>
                  {{ row.v3.lowValue || '—' }}
                </td>
              </template>
              <td v-else role="cell">{{ row.directionLabel }}</td>
              <td v-if="row.v3" role="cell">
                {{ row.rationale }}
                <span
                  v-if="row.v3.sources.length"
                  class="impact-method__sources"
                >
                  {{ t('components.impactScore.v3.why.source') }}
                  <template
                    v-for="(source, index) in row.v3.sources"
                    :key="index"
                  >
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
                </span>
                <template v-else-if="row.v3.hasReason">{{
                  t('components.impactScore.v3.why.noSource')
                }}</template>
              </td>
              <td v-else role="cell">{{ row.rationale }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section
      class="impact-method__block"
      data-test="method-products"
      :aria-labelledby="`${idPrefix}-products`"
    >
      <h3 :id="`${idPrefix}-products`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.products.title') }}
      </h3>
      <p class="impact-method__text">
        {{
          t('category.ecoscorePage.method.products.scope', {
            category: categoryLabel,
          })
        }}
      </p>
      <template v-if="stats">
        <p
          v-if="isV2"
          class="impact-method__text impact-method__count"
          data-test="rated-count"
        >
          {{
            t(
              'category.ecoscorePage.method.products.ratedCompared',
              { count: fmt(stats.ratedCount), items: itemsLabel },
              stats.ratedCount ?? 0
            )
          }}
        </p>
        <ul class="impact-method__list" data-test="counts">
          <li v-if="!isV2">
            {{
              t('category.ecoscorePage.method.products.rated', {
                count: fmt(stats.ratedCount),
              })
            }}
          </li>
          <li>
            {{
              t('category.ecoscorePage.method.products.notRated', {
                count: fmt(notRatedCount),
                lowCoverage: fmt(stats.notRatedLowCoverageCount),
                noCriteria: fmt(stats.notRatedNoCriteriaCount),
              })
            }}
          </li>
          <li v-if="stats.outdatedCount">
            {{
              t('category.ecoscorePage.method.products.outdated', {
                count: fmt(stats.outdatedCount),
              })
            }}
          </li>
          <li v-if="stats.excludedCount" data-test="excluded">
            {{
              t('category.ecoscorePage.method.products.excluded', {
                count: fmt(stats.excludedCount),
              })
            }}
          </li>
        </ul>

        <h4 class="impact-method__subtitle">
          {{ t('category.ecoscorePage.method.coverage.title') }}
        </h4>
        <p class="impact-method__text">
          {{ t('category.ecoscorePage.method.coverage.helper') }}
        </p>
        <ul
          v-if="coverageRows.length"
          class="impact-method__bars"
          data-test="coverage"
        >
          <li v-for="row in coverageRows" :key="row.key">
            <span class="impact-method__bar-label">{{ row.label }}</span>
            <span class="impact-method__bar" role="img" :aria-label="row.aria">
              <span
                class="impact-method__bar-fill"
                :style="{ width: `${row.percent}%` }"
              />
            </span>
            <span class="impact-method__bar-value">{{ row.percent }}%</span>
          </li>
        </ul>
        <p v-else class="impact-method__text">
          {{ t('category.ecoscorePage.method.coverage.unavailable') }}
        </p>

        <h4 class="impact-method__subtitle">
          {{ t('category.ecoscorePage.method.distribution.title') }}
        </h4>
        <ul
          v-if="histogramRows.length"
          class="impact-method__bars"
          data-test="distribution"
        >
          <li v-for="row in histogramRows" :key="row.label">
            <span class="impact-method__bar-label">{{ row.label }}</span>
            <span class="impact-method__bar" role="img" :aria-label="row.aria">
              <span
                class="impact-method__bar-fill impact-method__bar-fill--alt"
                :style="{ width: `${row.percent}%` }"
              />
            </span>
            <span class="impact-method__bar-value">{{ row.count }}</span>
          </li>
        </ul>
        <p v-else class="impact-method__text">
          {{ t('category.ecoscorePage.method.distribution.unavailable') }}
        </p>
        <p v-if="stats.scoreMedian != null" class="impact-method__text">
          {{
            t('category.ecoscorePage.method.distribution.summary', {
              min: scoreFormat.format(stats.scoreMin ?? 0),
              median: scoreFormat.format(stats.scoreMedian),
              max: scoreFormat.format(stats.scoreMax ?? 0),
            })
          }}
        </p>
      </template>
      <p v-else class="impact-method__text" data-test="stats-unavailable">
        {{ t('category.ecoscorePage.method.products.unavailable') }}
      </p>
    </section>

    <section
      class="impact-method__block"
      data-test="method-sources"
      :aria-labelledby="`${idPrefix}-sources`"
    >
      <h3 :id="`${idPrefix}-sources`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.sources.title') }}
      </h3>
      <p class="impact-method__text">
        {{ t('category.ecoscorePage.method.sources.data') }}
      </p>
      <p
        v-if="stats?.brandCount"
        class="impact-method__text"
        data-test="brands"
      >
        {{
          t('category.ecoscorePage.method.sources.brands', {
            count: fmt(stats.brandCount),
          })
        }}
      </p>
      <p class="impact-method__text">
        <NuxtLink :to="partnersPath">
          {{ t('category.ecoscorePage.method.sources.partners') }}
        </NuxtLink>
      </p>
      <p
        v-if="isV2 && sourceLinks.length"
        class="impact-method__text"
        data-test="sources-v1"
      >
        {{ t('category.ecoscorePage.method.sources.auditV1') }}
      </p>
      <ul v-if="sourceLinks.length" class="impact-method__list">
        <li v-for="(source, index) in sourceLinks" :key="source.href ?? index">
          <a
            v-if="source.href"
            :href="source.href"
            target="_blank"
            rel="noopener noreferrer"
          >
            {{ source.label }}
          </a>
          <span v-else>{{ source.label }}</span>
        </li>
      </ul>
    </section>

    <section
      class="impact-method__block"
      data-test="method-update"
      :aria-labelledby="`${idPrefix}-update`"
    >
      <h3 :id="`${idPrefix}-update`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.update.title') }}
      </h3>
      <p class="impact-method__text">
        {{ t('category.ecoscorePage.method.update.body') }}
      </p>
      <p
        v-if="stats?.outdatedCount && !isV3"
        class="impact-method__text"
        data-test="outdated-fate"
      >
        {{ t('category.ecoscorePage.method.update.outdated') }}
      </p>
      <p class="impact-method__text">
        <NuxtLink :to="contactPath">
          {{ t('category.ecoscorePage.method.update.report') }}
        </NuxtLink>
      </p>
    </section>

    <section
      class="impact-method__block"
      data-test="method-independence"
      :aria-labelledby="`${idPrefix}-independence`"
    >
      <h3 :id="`${idPrefix}-independence`" class="impact-method__title">
        {{ t('category.ecoscorePage.method.independence.title') }}
      </h3>
      <p class="impact-method__text">
        {{ t('category.ecoscorePage.method.independence.body') }}
      </p>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  AttributeConfigDto,
  ImpactScoreConfigDto,
  ImpactScoreStatsDto,
} from '~~/shared/api-client'
import { resolveReservedPlaces } from '~/utils/_impact-score-v2'
import {
  formatScale,
  isCategoryV3,
  resolveNamedSources,
} from '~/utils/_impact-score-v3'
import { resolveImpactScoreSource } from '~/utils/_impact-score-sources'
import { nameInSentence } from '~/utils/_name-in-sentence'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  config: ImpactScoreConfigDto | null
  stats: ImpactScoreStatsDto | null
  categoryLabel: string
  /** Display label of each criterion key. */
  criteriaLabels: Record<string, string>
  /** Attribute configuration of each criterion key (direction, texts). */
  criteriaAttributes?: Record<string, AttributeConfigDto>
  /** Displayed weight of each criterion key, shared with the rest of the page. */
  weightLabels: Record<string, string>
  idPrefix: string
}>()

const { t, n, locale } = useI18n()
const partnersPath = computed(() =>
  resolveLocalizedRoutePath('partners', locale.value)
)
const contactPath = computed(() =>
  resolveLocalizedRoutePath('contact', locale.value)
)

const audit = computed(() => props.config?.audit ?? null)

// The stored AI audit was produced for the V1 matrix and was not rerun for V2:
// from V2 on, its texts never describe the current method.
const isV2 = computed(() => (props.config?.methodologyVersion ?? 1) >= 2)
// The category follows version 3, whatever the score of each product (GOU-5826).
const isV3 = computed(() => isCategoryV3(null, props.config))
const meaningAudit = computed(() => (isV2.value ? null : audit.value))

const itemsLabel = computed(() =>
  nameInSentence(props.categoryLabel.trim(), locale.value)
)

const numberFormat = computed(() => new Intl.NumberFormat(locale.value))
const scoreFormat = computed(
  () => new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 })
)
const fmt = (value: number | undefined) => numberFormat.value.format(value ?? 0)

const notRatedCount = computed(
  () =>
    (props.stats?.notRatedLowCoverageCount ?? 0) +
    (props.stats?.notRatedNoCriteriaCount ?? 0)
)

const minCoveragePercent = computed(() => {
  const value = props.config?.minRealWeightCoverage
  return value == null ? null : Math.round(value * 100)
})

const reservedPlaces = computed(() => resolveReservedPlaces(props.config))

const lastScoredLabel = computed(() => {
  const at = props.stats?.lastScoredAt
  if (!at) {
    return t('category.ecoscorePage.method.method.dateUnknown')
  }
  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'long',
    timeZone: 'UTC',
  }).format(new Date(at))
})

const directionLabel = (direction: string | null | undefined) => {
  switch (direction) {
    case 'higher_is_better':
      return t('category.ecoscorePage.method.method.higher')
    case 'lower_is_better':
      return t('category.ecoscorePage.method.method.lower')
    case 'categorical':
      return t('category.ecoscorePage.method.method.categorical')
    default:
      return '—'
  }
}

const attributeDirection = (attribute: AttributeConfigDto | undefined) => {
  switch (attribute?.impactBetterIs) {
    case 'GREATER':
      return 'higher_is_better'
    case 'LOWER':
      return 'lower_is_better'
    default:
      return null
  }
}

const criteriaRows = computed(() => {
  const weights = props.config?.criteriasPonderation ?? {}
  const auditByKey = new Map(
    (audit.value?.criteria ?? []).map(criterion => [criterion.key, criterion])
  )
  return Object.entries(weights)
    .filter(([, weight]) => (weight ?? 0) > 0)
    .sort((a, b) => (b[1] ?? 0) - (a[1] ?? 0))
    .map(([key]) => {
      const label = props.criteriaLabels[key] ?? key
      const weightLabel = props.weightLabels[key] ?? '—'
      if (isV3.value) {
        const config = props.config?.criteria?.find(
          item => item.criterion === key
        )
        const attribute = props.criteriaAttributes?.[key]
        return {
          key,
          label,
          weightLabel,
          rationale: config?.reason?.trim() || '—',
          v3: {
            scale: formatScale(config, {
              t,
              n,
              locale: locale.value,
              unit: attribute?.unit ?? attribute?.suffix,
            }),
            lowValue:
              typeof config?.lowValue === 'number'
                ? t('components.impactScore.v3.method.outOf5', {
                    value: n(config.lowValue, { maximumFractionDigits: 2 }),
                  })
                : '',
            hasReason: Boolean(config?.reason),
            sources: config?.reason ? resolveNamedSources(config) : [],
          },
        }
      }
      if (isV2.value) {
        const attribute = props.criteriaAttributes?.[key]
        return {
          key,
          label,
          weightLabel,
          directionLabel: directionLabel(attributeDirection(attribute)),
          rationale:
            attribute?.scoreUtility?.trim() ||
            attribute?.scoreDescription?.trim() ||
            '—',
        }
      }
      const reasoned = auditByKey.get(key)
      return {
        key,
        label,
        weightLabel,
        directionLabel: directionLabel(reasoned?.directionality),
        rationale: reasoned?.rationale || '—',
      }
    })
})

const coverageRows = computed(() => {
  const stats = props.stats
  const coverage = stats?.coverageByCriterion ?? {}
  const rated = stats?.ratedCount ?? 0
  if (!rated || !Object.keys(coverage).length) {
    return []
  }
  return criteriaRows.value.map(row => {
    const percent = Math.round(((coverage[row.key] ?? 0) / rated) * 100)
    return {
      key: row.key,
      label: row.label,
      percent,
      aria: t('category.ecoscorePage.method.coverage.aria', {
        criterion: row.label,
        percent,
      }),
    }
  })
})

const histogramRows = computed(() => {
  const stats = props.stats
  const histogram = stats?.scoreHistogram ?? []
  const width = stats?.scoreBandWidth || 2
  const max = Math.max(0, ...histogram)
  if (!max) {
    return []
  }
  return histogram.map((count, index) => {
    const label = `${index * width}–${(index + 1) * width}`
    return {
      label,
      count,
      percent: Math.round((count / max) * 100),
      aria: t('category.ecoscorePage.method.distribution.aria', {
        band: label,
        count,
      }),
    }
  })
})

const sourceLinks = computed(() =>
  (audit.value?.sources ?? []).map(source =>
    resolveImpactScoreSource(source, locale.value, title =>
      t('category.ecoscorePage.method.sources.inEnglish', { title })
    )
  )
)
</script>

<style scoped lang="sass">
.impact-method
  display: flex
  flex-direction: column
  gap: var(--space-32)

.impact-method__title
  font-size: 1.25rem
  margin-bottom: var(--space-8)

.impact-method__subtitle
  font-size: 1.05rem
  margin: var(--space-16) 0 var(--space-4)

.impact-method__text
  margin-bottom: var(--space-12)

.impact-method__list
  padding-left: var(--space-16)
  margin-bottom: var(--space-12)

.impact-method__alert
  margin-bottom: var(--space-12)

.impact-method__count
  font-size: 1.1rem
  font-weight: 600

.impact-method__table-wrap
  overflow-x: auto

.impact-method__table
  width: 100%
  border-collapse: collapse

  th,
  td
    text-align: left
    vertical-align: top
    padding: var(--space-8)
    border-bottom: 1px solid rgba(var(--v-border-color), var(--v-border-opacity))

.impact-method__sources a
  color: rgb(var(--v-theme-text-link))
  text-decoration: underline

.impact-method__bars
  list-style: none
  padding: 0
  margin: 0 0 var(--space-12)

  li
    display: grid
    grid-template-columns: minmax(6rem, 12rem) 1fr 3.5rem
    align-items: center
    gap: var(--space-12)
    padding: var(--space-4) 0

.impact-method__bar
  display: block
  height: 0.75rem
  border-radius: var(--radius-small, 0.375rem)
  background: rgba(var(--v-theme-on-surface), 0.12)
  overflow: hidden

.impact-method__bar-fill
  display: block
  height: 100%
  background: rgb(var(--v-theme-primary))

.impact-method__bar-fill--alt
  background: rgb(var(--v-theme-secondary))

.impact-method__bar-value
  text-align: right
  font-variant-numeric: tabular-nums

.impact-method a
  color: rgb(var(--v-theme-text-link))

.impact-method__cell-head
  display: none

// No sideways scroll: name and weight on one line, then the direction, then the reason.
@media (max-width: 599.98px)
  .impact-method__table
    &,
    thead,
    tbody
      display: block

    tr
      display: grid
      grid-template-columns: minmax(0, 1fr) auto
      column-gap: var(--space-12)
      row-gap: var(--space-4)
      padding: var(--space-12) 0
      border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

    th,
    td
      padding: 0
      border: 0
      overflow-wrap: anywhere

    td:nth-child(2)
      font-weight: 700
      font-variant-numeric: tabular-nums

    :is(th, td):nth-child(2)
      text-align: right

    td:nth-child(n + 3)
      grid-column: 1 / -1

    .impact-method__cell-head
      display: inline

      &::after
        content: " · "

    &--v3 td:nth-child(4)
      font-size: 0.875rem
      color: rgb(var(--v-theme-text-secondary))

    td:nth-child(3)
      font-size: 0.875rem
      color: rgb(var(--v-theme-text-secondary))

    thead th:nth-child(n + 3)
      position: absolute
      width: 1px
      height: 1px
      overflow: hidden
      clip: rect(0, 0, 0, 0)

@media (max-width: 600px)
  .impact-method__bars li
    grid-template-columns: 1fr 3rem
    .impact-method__bar-label
      grid-column: 1 / -1
</style>
