<script setup lang="ts">
/**
 * /metriks/technique (GOU-4577): disk and Elasticsearch of api (`GET /api/metriks/system`) and the weekly
 * PageSpeed Insights snapshot of the representative URLs (`GET /api/metriks/psi`), both cached one hour by the Nuxt
 * server. Each source has its own state: one failing leaves the other readable.
 */
import {
  useMetriksAccess,
  useMetriksEvents,
} from '~/composables/useMetriksLive'
import {
  eventError,
  eventValue,
  findEvent,
  formatInstant,
  formatNumber,
} from '~/utils/_metriks-events'
import { formatShare } from '~/utils/_metriks-format'
import {
  PSI_DISPLAY,
  PSI_FIELD_METRICS,
  PSI_METRICS,
  buildPsiTable,
  type PsiMetric,
} from '~/utils/_metriks-technical'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, locale } = useI18n()

useHead({ title: t('metriks.technical.title') })

const isAdmin = useMetriksAccess()
const system = useMetriksEvents('system', isAdmin)
const psi = useMetriksEvents('psi', isAdmin)

const GIGABYTE = 1e9

const systemCards = computed(() => {
  const data = system.data.value
  const total = findEvent(data, 'system.disk.total')
  const used = findEvent(data, 'system.disk.used')
  const free = findEvent(data, 'system.disk.free')
  const docs = findEvent(data, 'infrastructure.elastic.docs')
  const totalValue = eventValue(total)
  const usedValue = eventValue(used)
  const freeValue = eventValue(free)
  const gb = (value: number) => formatNumber(value / GIGABYTE, locale.value)
  const disk =
    totalValue && usedValue !== null && freeValue !== null
      ? { total: totalValue, used: usedValue, free: freeValue }
      : null
  const docsValue = eventValue(docs)
  return [
    {
      key: 'disk',
      label: t('metriks.technical.disk.label'),
      value: disk ? formatShare(disk.used / disk.total, locale.value) : null,
      errorMessage:
        eventError(total) ?? eventError(used) ?? eventError(free) ?? null,
      detail: disk
        ? t('metriks.technical.disk.detail', {
            used: gb(disk.used),
            total: gb(disk.total),
            free: gb(disk.free),
          })
        : null,
    },
    {
      key: 'elastic',
      label: t('metriks.technical.elastic.label'),
      value: docsValue === null ? null : formatNumber(docsValue, locale.value),
      errorMessage: eventError(docs),
      detail: t('metriks.technical.elastic.detail'),
    },
  ]
})

const psiTable = computed(() => buildPsiTable(psi.data.value))

const psiColumns = computed<PsiMetric[]>(() =>
  PSI_METRICS.filter(
    metric => psiTable.value.hasFieldData || !PSI_FIELD_METRICS.includes(metric)
  )
)

const psiCell = (value: number | null, metric: PsiMetric): string =>
  value === null
    ? '—'
    : formatNumber(value, locale.value, PSI_DISPLAY[metric].digits)
</script>

<template>
  <MetriksShell :live="null" :period-selector="false">
    <section class="metriks-technical__section">
      <h2 class="metriks-technical__title text-title-large">
        {{ t('metriks.technical.server') }}
      </h2>
      <MetriksSourceFrame
        :status="system.status.value"
        :source-name="t('metriks.technical.systemSource')"
        @retry="system.refresh()"
      >
        <div class="metriks-technical__cards">
          <MetriksValueCard
            v-for="card in systemCards"
            :key="card.key"
            :label="card.label"
            :value="card.value"
            :error-message="card.errorMessage"
            :detail="card.detail"
            :source-name="t('metriks.technical.systemSource')"
            :test-id="`metriks-technical-${card.key}`"
          />
        </div>
      </MetriksSourceFrame>
    </section>

    <section class="metriks-technical__section">
      <h2 class="metriks-technical__title text-title-large">
        {{ t('metriks.technical.psi.title') }}
      </h2>
      <MetriksSourceFrame
        :status="psi.status.value"
        :source-name="t('metriks.technical.psi.source')"
        @retry="psi.refresh()"
      >
        <v-alert
          v-if="psiTable.snapshotError !== null || !psiTable.rows.length"
          color="state-warning-bg"
          variant="flat"
          data-testid="metriks-psi-unavailable"
        >
          {{
            t('metriks.sourceError', {
              source: t('metriks.technical.psi.source'),
              message:
                psiTable.snapshotError || t('metriks.technical.psi.none'),
            })
          }}
        </v-alert>

        <v-card v-else class="metriks-technical__card" flat>
          <p
            v-if="psiTable.measuredAt"
            class="metriks-technical__meta text-body-small"
          >
            {{
              t('metriks.technical.psi.measuredAt', {
                date: formatInstant(psiTable.measuredAt, locale),
              })
            }}
          </p>
          <div class="metriks-technical__scroll">
            <v-table density="compact" data-testid="metriks-psi-table">
              <thead>
                <tr>
                  <th scope="col">{{ t('metriks.technical.psi.page') }}</th>
                  <th
                    v-for="metric in psiColumns"
                    :key="metric"
                    scope="col"
                    class="metriks-technical__num"
                  >
                    {{ t(`metriks.technical.psi.columns.${metric}`) }}
                  </th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in psiTable.rows" :key="row.key">
                  <th scope="row" class="metriks-technical__page">
                    <a
                      v-if="row.url"
                      :href="row.url"
                      :title="row.url"
                      target="_blank"
                      rel="noopener"
                      >{{ row.path }}</a
                    >
                    <span v-else>{{ row.path }}</span>
                  </th>
                  <td
                    v-if="row.error !== null"
                    :colspan="psiColumns.length"
                    class="metriks-technical__error"
                  >
                    {{ t('metriks.unavailable') }} · {{ row.error }}
                  </td>
                  <template v-else>
                    <td
                      v-for="metric in psiColumns"
                      :key="metric"
                      class="metriks-technical__num"
                    >
                      {{ psiCell(row.values[metric], metric) }}
                    </td>
                  </template>
                </tr>
              </tbody>
            </v-table>
          </div>
          <p class="metriks-technical__meta text-body-small">
            {{ t('metriks.technical.psi.note') }}
          </p>
        </v-card>
      </MetriksSourceFrame>
    </section>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-technical__section + .metriks-technical__section
  margin-top: var(--space-24, 24px)

.metriks-technical__title
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700
  margin-bottom: var(--space-12, 12px)

.metriks-technical__cards
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)

.metriks-technical__card
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-technical__scroll
  overflow-x: auto

.metriks-technical__scroll :deep(.v-table)
  background: transparent
  font-variant-numeric: tabular-nums

.metriks-technical__scroll :deep(th),
.metriks-technical__scroll :deep(td)
  white-space: nowrap

// Paths are cut at the end with an ellipsis, never broken letter by letter.
.metriks-technical__page
  max-width: 160px
  overflow: hidden
  text-overflow: ellipsis
  font-weight: 400

.metriks-technical__page a
  color: rgb(var(--v-theme-text-link))

.metriks-technical__error
  color: rgb(var(--v-theme-text-tertiary))

.metriks-technical__meta
  color: rgb(var(--v-theme-text-tertiary))
  margin: var(--space-8, 8px) 0

@media (min-width: 600px)
  .metriks-technical__page
    max-width: 280px

  .metriks-technical__cards
    grid-template-columns: repeat(2, minmax(0, 1fr))

// Above the `text-align: start` of the Vuetify table cells.
.metriks-technical__scroll th.metriks-technical__num,
.metriks-technical__scroll td.metriks-technical__num
  text-align: right
</style>
