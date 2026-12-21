<script setup lang="ts">
/**
 * One top of /metriks/search-console (GOU-4577): queries or pages by clicks, or losing clicks, over the 28 days of
 * Search Console against the 28 days before. Page URLs are shortened to their path and cut with an ellipsis (full
 * URL in the link title), never broken letter by letter; the table scrolls inside its card at 390 px.
 */
import type { GscTable, GscTopRow } from '~/utils/_metriks-gsc'
import { shortPageUrl } from '~/utils/_metriks-gsc'
import { formatNumber } from '~/utils/_metriks-events'

const props = defineProps<{
  title: string
  table: GscTable<GscTopRow>
  kind: 'query' | 'page'
  testId?: string
}>()

const { t, locale } = useI18n()

const number = (value: number | null | undefined, digits = 0) =>
  value === null || value === undefined
    ? '—'
    : formatNumber(value, locale.value, digits)

const signed = (value: number | null | undefined) =>
  value === null || value === undefined
    ? '—'
    : new Intl.NumberFormat(locale.value, {
        signDisplay: 'exceptZero',
        maximumFractionDigits: 0,
      }).format(value)

const rows = computed(() =>
  props.table.rows.map(row => ({
    ...row,
    label: props.kind === 'page' ? shortPageUrl(row.key) : row.key,
    delta:
      row.clicksDelta ??
      (row.previousClicks === null ? null : row.clicks - row.previousClicks),
  }))
)
</script>

<template>
  <v-card class="metriks-top" flat :data-testid="testId">
    <h3 class="metriks-top__title text-label-large">{{ title }}</h3>

    <p
      v-if="table.error !== null"
      class="metriks-top__empty text-body-small"
      data-testid="metriks-unavailable"
    >
      {{ t('metriks.unavailable') }} ·
      {{
        table.error ||
        t('metriks.unavailableSources', {
          sources: t('metriks.searchConsole.source'),
        })
      }}
    </p>
    <p v-else-if="!rows.length" class="metriks-top__empty text-body-small">
      {{ t('metriks.searchConsole.noRows') }}
    </p>

    <div v-else class="metriks-top__scroll">
      <v-table density="compact">
        <thead>
          <tr>
            <th scope="col">
              {{ t(`metriks.searchConsole.columns.${kind}`) }}
            </th>
            <th scope="col" class="metriks-top__num">
              {{ t('metriks.searchConsole.columns.clicks') }}
            </th>
            <th scope="col" class="metriks-top__num">
              {{ t('metriks.searchConsole.columns.delta') }}
            </th>
            <th scope="col" class="metriks-top__num">
              {{ t('metriks.searchConsole.columns.impressions') }}
            </th>
            <th scope="col" class="metriks-top__num">
              {{ t('metriks.searchConsole.columns.position') }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.key">
            <th scope="row" class="metriks-top__key">
              <a
                v-if="kind === 'page'"
                :href="row.key"
                :title="row.key"
                target="_blank"
                rel="noopener"
                >{{ row.label }}</a
              >
              <span v-else :title="row.key">{{ row.label }}</span>
            </th>
            <td class="metriks-top__num">{{ number(row.clicks) }}</td>
            <td
              :class="[
                'metriks-top__num',
                {
                  'metriks-top__delta--down': (row.delta ?? 0) < 0,
                  'metriks-top__delta--up': (row.delta ?? 0) > 0,
                },
              ]"
            >
              {{ signed(row.delta) }}
            </td>
            <td class="metriks-top__num">{{ number(row.impressions) }}</td>
            <td class="metriks-top__num">{{ number(row.position, 1) }}</td>
          </tr>
        </tbody>
      </v-table>
    </div>
  </v-card>
</template>

<style scoped lang="sass">
.metriks-top
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))
  min-width: 0

.metriks-top__title
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  margin-bottom: var(--space-8, 8px)

.metriks-top__empty
  color: rgb(var(--v-theme-text-tertiary))

.metriks-top__scroll
  overflow-x: auto

.metriks-top__scroll :deep(.v-table)
  background: transparent
  font-variant-numeric: tabular-nums

.metriks-top__scroll :deep(td),
.metriks-top__scroll :deep(th)
  white-space: nowrap

// Narrow cells: the five columns fit a half-width card at 1440 px (above the Vuetify cell padding).
.metriks-top__scroll :deep(.v-table > .v-table__wrapper > table > * > tr > *)
  padding: 0 var(--space-8, 8px)

// A query or a path is cut with an ellipsis, never broken letter by letter.
.metriks-top__key
  max-width: 200px
  overflow: hidden
  text-overflow: ellipsis
  font-weight: 400

.metriks-top__key a
  color: rgb(var(--v-theme-text-link))

.metriks-top__delta--up
  color: rgb(var(--v-theme-state-success-text))

.metriks-top__delta--down
  color: rgb(var(--v-theme-state-error-text))

// Above the `text-align: start` of the Vuetify table cells.
.metriks-top__scroll th.metriks-top__num,
.metriks-top__scroll td.metriks-top__num
  text-align: right
</style>
