<script setup lang="ts">
/**
 * /metriks/google-css (GOU-4577): eligibility per vertical of the last dry run, synchronisation of the last 24 h
 * and the verdict of Google for France, read live from front-api `GET /api/metriks/css` (cached one hour by the
 * Nuxt server). A verdict never read is « pas encore lu »; a verdict that cannot be read is « indisponible », never 0.
 */
import {
  useMetriksAccess,
  useMetriksEvents,
} from '~/composables/useMetriksLive'
import { formatInstant, formatNumber } from '~/utils/_metriks-events'
import { useCategories } from '~/composables/categories/useCategories'
import {
  CSS_NOT_READ_STATES,
  buildCssView,
  cssFailureKey,
  cssVerticalLabel,
} from '~/utils/_metriks-css'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, te, locale } = useI18n()

useHead({ title: t('metriks.googleCss.title') })

const isAdmin = useMetriksAccess()
const { data, status, refresh } = useMetriksEvents('css', isAdmin)

const view = computed(() => buildCssView(data.value))
const sourceName = computed(() => t('metriks.googleCss.source'))

/** Translated label of a sync line or an exclusion reason; the French name of front-api stays the fallback. */
const syncLabel = (line: { id: string; label: string }) => {
  const key = `metriks.googleCss.sync.lines.${line.id.replace(/^css\.sync\./, '')}`
  return te(key) ? t(key) : line.label
}
const reasonLabel = (reason: { reason: string; label: string }) => {
  const key = `metriks.googleCss.eligibility.excluded.${reason.reason}`
  return te(key) ? t(key) : reason.label
}

// List state the footer fills during SSR: read as is, never fetched here (GOU-4828).
const { categories } = useCategories()

const count = (value: number | null) =>
  value === null ? '—' : formatNumber(value, locale.value)

const percent = (value: number | null) =>
  value === null
    ? '—'
    : t('metriks.googleCss.percent', {
        value: formatNumber(value, locale.value, 1),
      })

const stateNote = (state: string | null) =>
  state && CSS_NOT_READ_STATES.has(state)
    ? t(`metriks.googleCss.states.${state}`)
    : null

const eligibilityLine = computed(() => {
  const { generatedAt } = view.value.eligibility
  return generatedAt
    ? t('metriks.googleCss.eligibility.generatedAt', {
        date: formatInstant(generatedAt, locale.value),
      })
    : null
})

const verdictCards = computed(() => {
  const verdict = view.value.verdict
  const cards = [
    { key: 'approved', value: count(verdict.approved) },
    { key: 'pending', value: count(verdict.pending) },
    { key: 'disapproved', value: count(verdict.disapproved) },
    { key: 'approvedPer100', value: percent(verdict.approvedPer100) },
    { key: 'quota', value: percent(verdict.quotaMax) },
  ]
  return cards.map(card => ({
    ...card,
    label: t(`metriks.googleCss.verdict.${card.key}`),
    value: verdict.error === null ? card.value : null,
  }))
})

/** A failed read names its cause; the other errors keep the message of front-api. */
const verdictError = computed(() => {
  const { error, failure } = view.value.verdict
  return error !== null && failure
    ? t('metriks.googleCss.verdict.failed', {
        cause: t(cssFailureKey(failure)),
        code: failure,
      })
    : error
})

const verdictLine = computed(() => {
  const verdict = view.value.verdict
  if (!verdict.readAt) return null
  return t('metriks.googleCss.verdict.readAt', {
    date: formatInstant(verdict.readAt, locale.value),
    country: verdict.country ?? '—',
    products: count(verdict.products),
    noStatus: count(verdict.noStatus),
  })
})

const verdictNotRead = computed(
  () =>
    view.value.verdict.error === null &&
    CSS_NOT_READ_STATES.has(view.value.verdict.state)
)
</script>

<template>
  <MetriksShell :live="null" :period-selector="false">
    <MetriksSourceFrame
      :status="status"
      :source-name="sourceName"
      @retry="refresh()"
    >
      <!-- Verdict of Google (GOU-4496) -->
      <section class="metriks-css__section" data-testid="metriks-css-verdict">
        <h2 class="metriks-css__title text-title-large">
          {{ t('metriks.googleCss.verdict.title') }}
        </h2>
        <v-card v-if="verdictNotRead" class="metriks-css__card" flat>
          <p
            class="metriks-css__muted text-body-medium"
            data-testid="metriks-css-not-read"
          >
            {{ t('metriks.googleCss.notRead') }} ·
            {{ stateNote(view.verdict.state) }}
          </p>
        </v-card>
        <template v-else>
          <p v-if="verdictLine" class="metriks-css__meta text-body-small">
            {{ verdictLine }}
          </p>
          <div class="metriks-css__cards">
            <MetriksValueCard
              v-for="card in verdictCards"
              :key="card.key"
              :label="card.label"
              :value="card.value"
              :error-message="verdictError"
              :source-name="sourceName"
              :test-id="`metriks-css-${card.key}`"
            />
          </div>
          <v-card
            v-if="view.verdict.issues.length"
            class="metriks-css__card mt-4"
            flat
          >
            <h3 class="metriks-css__subtitle text-label-large">
              {{ t('metriks.googleCss.verdict.issues') }}
            </h3>
            <div class="metriks-css__scroll">
              <v-table density="compact">
                <thead>
                  <tr>
                    <th scope="col">
                      {{ t('metriks.googleCss.columns.code') }}
                    </th>
                    <th scope="col">
                      {{ t('metriks.googleCss.columns.attribute') }}
                    </th>
                    <th scope="col" class="metriks-css__num">
                      {{ t('metriks.googleCss.columns.products') }}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="issue in view.verdict.issues"
                    :key="`${issue.code}-${issue.attribute}-${issue.servability}`"
                  >
                    <th scope="row" class="metriks-css__cell">
                      {{ issue.code }}
                    </th>
                    <td>{{ issue.attribute ?? '—' }}</td>
                    <td class="metriks-css__num">{{ count(issue.count) }}</td>
                  </tr>
                </tbody>
              </v-table>
            </div>
          </v-card>
        </template>
      </section>

      <!-- Eligibility of the last dry run, per vertical -->
      <section
        class="metriks-css__section"
        data-testid="metriks-css-eligibility"
      >
        <h2 class="metriks-css__title text-title-large">
          {{ t('metriks.googleCss.eligibility.title') }}
        </h2>
        <v-card class="metriks-css__card" flat>
          <p
            v-if="view.eligibility.error !== null"
            class="metriks-css__muted text-body-medium"
            data-testid="metriks-unavailable"
          >
            {{ t('metriks.unavailable') }} ·
            {{
              t('metriks.sourceError', {
                source: sourceName,
                message: view.eligibility.error || t('metriks.missingMeasure'),
              })
            }}
          </p>
          <p
            v-else-if="stateNote(view.eligibility.state)"
            class="metriks-css__muted text-body-medium"
          >
            {{ t('metriks.googleCss.notRead') }} ·
            {{ stateNote(view.eligibility.state) }}
          </p>
          <template v-else>
            <p class="metriks-css__meta text-body-small">
              {{
                t('metriks.googleCss.eligibility.summary', {
                  eligible: count(view.eligibility.eligible),
                  examined: count(view.eligibility.examined),
                })
              }}
              <template v-if="eligibilityLine">
                · {{ eligibilityLine }}</template
              >
            </p>
            <div class="metriks-css__scroll">
              <v-table density="compact" data-testid="metriks-css-verticals">
                <thead>
                  <tr>
                    <th scope="col">
                      {{ t('metriks.googleCss.columns.vertical') }}
                    </th>
                    <th scope="col" class="metriks-css__num">
                      {{ t('metriks.googleCss.columns.examined') }}
                    </th>
                    <th scope="col" class="metriks-css__num">
                      {{ t('metriks.googleCss.columns.eligible') }}
                    </th>
                    <th scope="col" class="metriks-css__num">
                      {{ t('metriks.googleCss.columns.held') }}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="row in view.eligibility.verticals"
                    :key="row.vertical"
                  >
                    <th scope="row" class="metriks-css__cell">
                      {{ cssVerticalLabel(row.vertical, categories) }}
                    </th>
                    <td class="metriks-css__num">{{ count(row.examined) }}</td>
                    <td class="metriks-css__num">{{ count(row.eligible) }}</td>
                    <td class="metriks-css__num">{{ count(row.held) }}</td>
                  </tr>
                </tbody>
              </v-table>
            </div>
            <template v-if="view.eligibility.reasons.length">
              <h3 class="metriks-css__subtitle text-label-large mt-4">
                {{ t('metriks.googleCss.eligibility.reasons') }}
              </h3>
              <ul class="metriks-css__list text-body-medium">
                <li v-for="reason in view.eligibility.reasons" :key="reason.id">
                  <span>{{ reasonLabel(reason) }}</span>
                  <span class="metriks-css__number">{{
                    count(reason.count)
                  }}</span>
                </li>
              </ul>
            </template>
          </template>
        </v-card>
      </section>

      <!-- Synchronisation of the last 24 h (GOU-4497) -->
      <section class="metriks-css__section" data-testid="metriks-css-sync">
        <h2 class="metriks-css__title text-title-large">
          {{ t('metriks.googleCss.sync.title') }}
        </h2>
        <v-card class="metriks-css__card" flat>
          <p
            v-if="view.sync.error !== null"
            class="metriks-css__muted text-body-medium"
            data-testid="metriks-unavailable"
          >
            {{ t('metriks.unavailable') }} ·
            {{
              t('metriks.sourceError', {
                source: sourceName,
                message: view.sync.error || t('metriks.missingMeasure'),
              })
            }}
          </p>
          <template v-else>
            <p class="metriks-css__meta text-body-small">
              <template v-if="view.sync.lastRunAt">
                {{
                  t('metriks.googleCss.sync.lastRunAt', {
                    date: formatInstant(view.sync.lastRunAt, locale),
                  })
                }}
              </template>
              <template v-else>{{
                t('metriks.googleCss.sync.noRun')
              }}</template>
              <template v-if="view.sync.state === 'sync_disabled'">
                · {{ t('metriks.googleCss.states.sync_disabled') }}</template
              >
              <template v-else-if="stateNote(view.sync.state)">
                · {{ stateNote(view.sync.state) }}</template
              >
            </p>
            <ul class="metriks-css__list text-body-medium">
              <li v-for="line in view.sync.lines" :key="line.id">
                <span>{{ syncLabel(line) }}</span>
                <span
                  :class="[
                    'metriks-css__number',
                    { 'metriks-css__number--warning': line.warning },
                  ]"
                  ><template v-if="line.warning"
                    >{{ t('metriks.googleCss.sync.warning') }} · </template
                  >{{ count(line.value) }}</span
                >
              </li>
            </ul>
          </template>
        </v-card>
      </section>
    </MetriksSourceFrame>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-css__section + .metriks-css__section
  margin-top: var(--space-24, 24px)

.metriks-css__title
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  margin-bottom: var(--space-12, 12px)

.metriks-css__subtitle
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  margin-bottom: var(--space-8, 8px)

.metriks-css__cards
  display: grid
  grid-template-columns: repeat(2, minmax(0, 1fr))
  gap: var(--space-16, 16px)

.metriks-css__card
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-css__meta
  color: rgb(var(--v-theme-text-secondary))
  margin-bottom: var(--space-12, 12px)

.metriks-css__muted
  color: rgb(var(--v-theme-text-tertiary))

.metriks-css__scroll
  overflow-x: auto

.metriks-css__scroll :deep(.v-table)
  background: transparent
  font-variant-numeric: tabular-nums

.metriks-css__scroll :deep(th),
.metriks-css__scroll :deep(td)
  white-space: nowrap

.metriks-css__cell
  font-weight: 400

.metriks-css__list
  list-style: none
  padding: 0
  color: rgb(var(--v-theme-text-primary))

  li
    display: flex
    justify-content: space-between
    gap: var(--space-16, 16px)
    padding: var(--space-4, 4px) 0
    border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

.metriks-css__num
  text-align: right

.metriks-css__number
  font-variant-numeric: tabular-nums
  font-weight: 600
  white-space: nowrap

.metriks-css__number--warning
  color: rgb(var(--v-theme-state-warning-text))

@media (min-width: 600px)
  .metriks-css__cards
    grid-template-columns: repeat(3, minmax(0, 1fr))

@media (min-width: 1280px)
  .metriks-css__cards
    grid-template-columns: repeat(5, minmax(0, 1fr))
</style>
