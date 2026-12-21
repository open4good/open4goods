<script setup lang="ts">
/**
 * /metriks/search-console (GOU-4577): clicks, impressions, CTR and position over the 28 days of Search Console,
 * which end `metriks.gsc.lag-days` days before the read (written on the page), against the 28 days before; daily
 * series, queries and pages on top and losing clicks, templates over 7 days. Read live from api
 * (`/api/metriks/seo`, `/api/metriks/seo-templates`), cached one hour by the Nuxt server.
 */
import {
  useMetriksAccess,
  useMetriksEvents,
} from '~/composables/useMetriksLive'
import { formatNumber } from '~/utils/_metriks-events'
import { formatDay, formatDelta } from '~/utils/_metriks-format'
import { relativeChange } from '~/utils/_metriks-overview'
import {
  GSC_TOPS,
  buildGscTemplates,
  buildGscView,
  gscChangeIsGood,
  type GscTotal,
} from '~/utils/_metriks-gsc'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, locale } = useI18n()

useHead({ title: t('metriks.searchConsole.title') })

const isAdmin = useMetriksAccess()
const seo = useMetriksEvents('seo', isAdmin)
const templates = useMetriksEvents('seo-templates', isAdmin)

const view = computed(() => buildGscView(seo.data.value))
const templateView = computed(() => buildGscTemplates(templates.data.value))

const sourceName = computed(() => t('metriks.searchConsole.source'))

const formatTotal = (total: GscTotal, value: number): string => {
  if (total.key === 'ctr')
    return t('metriks.searchConsole.percent', {
      value: formatNumber(value, locale.value, 2),
    })
  if (total.key === 'position') return formatNumber(value, locale.value, 1)
  return formatNumber(value, locale.value)
}

/** Clicks, impressions and pages change in %, CTR in points, position in places (lower is better). */
const deltaOf = (total: GscTotal) => {
  if (total.value === null || total.previous === null) return null
  const difference = total.value - total.previous
  let text: string | null
  if (total.key === 'ctr' || total.key === 'position') {
    text = t(
      `metriks.searchConsole.delta.${total.key}`,
      {
        value: new Intl.NumberFormat(locale.value, {
          signDisplay: 'exceptZero',
          maximumFractionDigits: total.key === 'ctr' ? 2 : 1,
        }).format(difference),
      },
      Math.abs(difference)
    )
  } else {
    const change = relativeChange(total.value, total.previous)
    text = change === null ? null : formatDelta(change, 'percent', locale.value)
  }
  if (text === null) return null
  return {
    text,
    tone:
      difference === 0
        ? ('neutral' as const)
        : gscChangeIsGood(total.key, difference)
          ? ('up' as const)
          : ('down' as const),
  }
}

const cards = computed(() =>
  view.value.totals.map(total => ({
    key: total.key,
    label: t(`metriks.searchConsole.totals.${total.key}`),
    value: total.value === null ? null : formatTotal(total, total.value),
    errorMessage: total.error,
    delta: deltaOf(total),
    detail:
      total.previous === null
        ? null
        : t('metriks.searchConsole.comparedTo', {
            value: formatTotal(total, total.previous),
          }),
  }))
)

const windowLine = computed(() => {
  const window = view.value.window
  if (!window) return null
  const day = (value: string) => formatDay(value, locale.value)
  return t('metriks.searchConsole.window', {
    start: day(window.start),
    end: day(window.end),
    previousStart: day(window.previousStart),
    previousEnd: day(window.previousEnd),
  })
})

const lagLine = computed(() => {
  const lagDays = view.value.window?.lagDays
  return lagDays === null || lagDays === undefined
    ? null
    : t('metriks.searchConsole.lag', { days: lagDays }, lagDays)
})

const dailyCharts = computed(() => {
  const current = view.value.daily.rows.filter(row => row.window === 'current')
  const failed = view.value.daily.error === null ? '' : sourceName.value
  return (['clicks', 'impressions'] as const).map(measure => ({
    measure,
    title: t(`metriks.searchConsole.daily.${measure}`),
    points: current.map(row => ({
      date: row.date,
      value: failed ? null : row[measure],
      highlighted: true,
    })),
    failedSourceNames: failed,
  }))
})

const templatesLine = computed(() => {
  const { start, end } = templateView.value
  return start && end
    ? t('metriks.searchConsole.templates.window', {
        start: formatDay(start, locale.value),
        end: formatDay(end, locale.value),
      })
    : null
})

const count = (value: number | null) =>
  value === null ? '—' : formatNumber(value, locale.value)
</script>

<template>
  <MetriksShell :live="null" :period-selector="false">
    <MetriksSourceFrame
      :status="seo.status.value"
      :source-name="sourceName"
      @retry="seo.refresh()"
    >
      <p
        v-if="windowLine"
        class="metriks-gsc__window text-body-small"
        data-testid="metriks-gsc-window"
      >
        {{ windowLine }}
        <template v-if="lagLine"> · {{ lagLine }}</template>
      </p>

      <section
        class="metriks-gsc__cards"
        :aria-label="t('metriks.searchConsole.title')"
      >
        <MetriksValueCard
          v-for="card in cards"
          :key="card.key"
          :label="card.label"
          :value="card.value"
          :error-message="card.errorMessage"
          :delta="card.delta"
          :detail="card.detail"
          :source-name="sourceName"
          :test-id="`metriks-gsc-${card.key}`"
        />
      </section>

      <section class="metriks-gsc__charts">
        <MetriksDailyChart
          v-for="chart in dailyCharts"
          :key="chart.measure"
          :title="chart.title"
          :points="chart.points"
          kind="count"
          :failed-source-names="chart.failedSourceNames"
          :height="200"
        />
      </section>

      <section class="metriks-gsc__tops">
        <MetriksGscTopTable
          v-for="top in GSC_TOPS"
          :key="top.key"
          :title="t(`metriks.searchConsole.tops.${top.key}`)"
          :table="view.tops[top.key]"
          :kind="top.kind"
          :test-id="`metriks-gsc-top-${top.key}`"
        />
      </section>
    </MetriksSourceFrame>

    <section class="metriks-gsc__templates">
      <h2 class="metriks-gsc__title text-title-large">
        {{ t('metriks.searchConsole.templates.title') }}
      </h2>
      <MetriksSourceFrame
        :status="templates.status.value"
        :source-name="sourceName"
        @retry="templates.refresh()"
      >
        <v-card
          class="metriks-gsc__card"
          flat
          data-testid="metriks-gsc-templates"
        >
          <p v-if="templatesLine" class="metriks-gsc__window text-body-small">
            {{ templatesLine }}
          </p>
          <p
            v-if="templateView.error !== null"
            class="metriks-gsc__window text-body-small"
            data-testid="metriks-unavailable"
          >
            {{
              t('metriks.sourceError', {
                source: sourceName,
                message: templateView.error || t('metriks.missingMeasure'),
              })
            }}
          </p>
          <div v-else class="metriks-gsc__scroll">
            <v-table density="compact">
              <thead>
                <tr>
                  <th scope="col">
                    {{ t('metriks.searchConsole.templates.template') }}
                  </th>
                  <th scope="col" class="metriks-gsc__num">
                    {{ t('metriks.searchConsole.templates.impressions') }}
                  </th>
                  <th scope="col" class="metriks-gsc__num">
                    {{ t('metriks.searchConsole.templates.baseline') }}
                  </th>
                  <th scope="col" class="metriks-gsc__num">
                    {{ t('metriks.searchConsole.templates.clicks') }}
                  </th>
                  <th scope="col" class="metriks-gsc__num">
                    {{ t('metriks.searchConsole.templates.baseline') }}
                  </th>
                  <th scope="col">
                    {{ t('metriks.searchConsole.templates.alert') }}
                  </th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in templateView.rows" :key="row.template">
                  <th scope="row" class="metriks-gsc__template">
                    {{
                      t(
                        `metriks.searchConsole.templates.names.${row.template}`,
                        row.template
                      )
                    }}
                  </th>
                  <td class="metriks-gsc__num">{{ count(row.impressions) }}</td>
                  <td class="metriks-gsc__num">
                    {{ count(row.baselineImpressions) }}
                  </td>
                  <td class="metriks-gsc__num">{{ count(row.clicks) }}</td>
                  <td class="metriks-gsc__num">
                    {{ count(row.baselineClicks) }}
                  </td>
                  <td>
                    <v-chip
                      v-if="row.alert"
                      size="x-small"
                      color="state-error-bg"
                      variant="flat"
                    >
                      {{
                        t('metriks.searchConsole.templates.loss', {
                          share: formatDelta(
                            -(row.lossRatio ?? 0),
                            'percent',
                            locale
                          ),
                        })
                      }}
                    </v-chip>
                  </td>
                </tr>
              </tbody>
            </v-table>
          </div>
        </v-card>
      </MetriksSourceFrame>
    </section>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-gsc__window
  color: rgb(var(--v-theme-text-secondary))
  margin-bottom: var(--space-12, 12px)

.metriks-gsc__cards,
.metriks-gsc__charts,
.metriks-gsc__tops
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)
  margin-bottom: var(--space-16, 16px)

.metriks-gsc__templates
  margin-top: var(--space-24, 24px)

.metriks-gsc__title
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  margin-bottom: var(--space-12, 12px)

.metriks-gsc__card
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-gsc__scroll
  overflow-x: auto

.metriks-gsc__scroll :deep(.v-table)
  background: transparent
  font-variant-numeric: tabular-nums

.metriks-gsc__scroll :deep(th),
.metriks-gsc__scroll :deep(td)
  white-space: nowrap

.metriks-gsc__template
  font-weight: 400

@media (min-width: 600px)
  .metriks-gsc__cards
    grid-template-columns: repeat(2, minmax(0, 1fr))

@media (min-width: 960px)
  .metriks-gsc__cards
    grid-template-columns: repeat(5, minmax(0, 1fr))

  .metriks-gsc__charts,
  .metriks-gsc__tops
    grid-template-columns: repeat(2, minmax(0, 1fr))

// Above the `text-align: start` of the Vuetify table cells.
.metriks-gsc__scroll th.metriks-gsc__num,
.metriks-gsc__scroll td.metriks-gsc__num
  text-align: right
</style>
