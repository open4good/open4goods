<script setup lang="ts">
/**
 * /metriks/revenus (GOU-4576, maquette of GOU-4553): commissions générées, validated, pending and sales of the
 * period, then the tables per network (total = the overview card), per merchant and per page of origin, read
 * live from api (`/api/metriks/live`).
 */
import {
  buildMerchantTable,
  buildNetworkTable,
  buildOriginTable,
  buildRevenueCards,
  MERGED_ROW_ID,
  type MetriksNetworkRow,
} from '~/utils/_metriks-revenue'
import {
  formatCount,
  formatMoney,
  formatShare,
  sitePath,
  type MetriksTableRow,
} from '~/utils/_metriks-format'
import {
  useMetriksAccess,
  useMetriksLive,
  useMetriksPeriod,
  useMetriksSourceNames,
} from '~/composables/useMetriksLive'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t, locale } = useI18n()

useHead({
  title: t('metriks.revenue.seo.title'),
  meta: [
    { name: 'description', content: t('metriks.revenue.seo.description') },
  ],
})

const isAdmin = useMetriksAccess()
const { period } = useMetriksPeriod()
const { data: live, status, refresh } = useMetriksLive(isAdmin)
const { sourceName, sourceNames } = useMetriksSourceNames()

const DASH = '—'
const show = (
  value: number | null,
  format: (value: number, locale: string) => string
) => (value === null ? DASH : format(value, locale.value))
const money = (value: number | null) => show(value, formatMoney)
const count = (value: number | null) => show(value, formatCount)

const cards = computed(() =>
  live.value ? buildRevenueCards(live.value, period.value) : []
)

const networks = computed(() =>
  live.value ? buildNetworkTable(live.value, period.value) : null
)

const networkColumns = computed(() =>
  ['network', 'generated', 'validated', 'sales', 'clicks', 'revenuePerClick']
    .map((key, index) => ({
      label: t(`metriks.revenue.networks.columns.${key}`),
      numeric: index > 0,
    }))
    .concat({
      label: t(`metriks.revenue.networks.columns.previous.${period.value}`),
      numeric: true,
    })
)

const networkLabel = (id: string) =>
  id === MERGED_ROW_ID || id === 'other'
    ? t(`metriks.revenue.networks.${id}`)
    : sourceName(id)

const networkNote = (row: MetriksNetworkRow) =>
  row.kind === 'revenue'
    ? null
    : t(
        `metriks.revenue.networks.notes.${row.kind === 'clicksOnly' && row.id === 'amazon' ? 'amazon' : row.kind}`
      )

/** A total that cannot be known (networks in error) reads « Indisponible », never 0 or a dash. */
const known = (value: number | null, shown: string) =>
  value === null ? t('metriks.unavailable') : shown

/** « hors Awin, Kwanko, indisponibles »: revenue networks in error, left out of a total or a table. */
const excludedMention = (excluded: string[]) =>
  excluded.length
    ? t(
        'metriks.revenue.networks.totalExcluding',
        { networks: sourceNames(excluded) },
        excluded.length
      )
    : null

const networkCells = (row: Omit<MetriksNetworkRow, 'id' | 'kind'>) => [
  money(row.generated),
  money(row.validated),
  count(row.sales),
  row.clicks === null && networks.value?.clicksFailed
    ? t('metriks.unavailable')
    : count(row.clicks),
  money(row.revenuePerClick),
  money(row.previousGenerated),
]

const networkRows = computed<MetriksTableRow[]>(() =>
  (networks.value?.rows ?? []).map(row => {
    const cells = networkCells(row)
    if (row.kind === 'error') cells[0] = t('metriks.unavailable')
    return {
      key: row.id,
      label: networkLabel(row.id),
      sub: networkNote(row),
      cells,
    }
  })
)

const networkTotal = computed<MetriksTableRow | null>(() => {
  const table = networks.value
  if (!table) return null
  const { total } = table
  return {
    key: 'total',
    label: t('metriks.revenue.networks.total'),
    sub: excludedMention(table.excluded),
    cells: [
      known(total.generated, money(total.generated)),
      known(total.validated, money(total.validated)),
      known(total.sales, count(total.sales)),
      known(total.clicks, count(total.clicks)),
      known(
        total.generated === null ? null : total.clicks,
        money(total.revenuePerClick)
      ),
      known(total.previousGenerated, money(total.previousGenerated)),
    ],
  }
})

const merchants = computed(() =>
  live.value ? buildMerchantTable(live.value, period.value) : null
)

const merchantColumns = computed(() =>
  ['merchant', 'commission', 'sales', 'clicks', 'conversion'].map(
    (key, index) => ({
      label: t(`metriks.revenue.merchants.columns.${key}`),
      numeric: index > 0,
    })
  )
)

const merchantRows = computed<MetriksTableRow[]>(() =>
  (merchants.value?.rows ?? []).map(row => ({
    key: `${row.network}-${row.merchant}`,
    label: row.merchant,
    sub: sourceName(row.network),
    cells: [
      money(row.commission),
      count(row.sales),
      count(row.clicks),
      show(row.conversion, formatShare),
    ],
  }))
)

const origins = computed(() =>
  live.value ? buildOriginTable(live.value, period.value) : null
)

const originColumns = computed(() =>
  ['page', 'sales', 'commission', 'clicks'].map((key, index) => ({
    label: t(`metriks.revenue.origins.columns.${key}`),
    numeric: index > 0,
  }))
)

const originRows = computed<MetriksTableRow[]>(() => {
  const table = origins.value
  if (!table) return []
  return [
    ...table.rows.map(row => ({
      key: row.origin ?? '',
      label:
        row.origin === '(none)'
          ? t('metriks.revenue.origins.noPath')
          : (row.origin ?? ''),
      href: sitePath(row.origin),
      cells: [count(row.sales), money(row.commission), count(row.clicks)],
    })),
    {
      key: 'unattached',
      label: t('metriks.revenue.origins.unattached'),
      sub: t('metriks.revenue.origins.unattachedNote'),
      cells: [
        count(table.unattached.sales),
        money(table.unattached.commission),
        DASH,
      ],
    },
  ]
})

const originTotal = computed<MetriksTableRow | null>(() => {
  const total = origins.value?.total
  if (!total) return null
  return {
    key: 'total',
    label: t('metriks.revenue.origins.total'),
    sub: excludedMention(origins.value?.excluded ?? []),
    cells: [
      known(total.sales, count(total.sales)),
      known(total.commission, money(total.commission)),
      count(total.clicks),
    ],
  }
})

const withoutSaleNote = (
  table: 'merchants' | 'origins',
  count: number | undefined
) =>
  count ? t(`metriks.revenue.${table}.withoutSale`, { count }, count) : null

// No note under an unavailable table: its sales are unknown, « clicks without a sale » would be wrong.
const merchantNote = computed(() =>
  !merchants.value || merchants.value.unavailable
    ? null
    : [
        excludedMention(merchants.value.excluded),
        withoutSaleNote('merchants', merchants.value.withoutSale),
      ]
        .filter(Boolean)
        .join(' · ') || null
)

const originNote = computed(() =>
  !origins.value || origins.value.unavailable
    ? null
    : withoutSaleNote('origins', origins.value.withoutSale)
)

/**
 * Why a merchant or origin table is not shown: the outbound clicks in error (api then sends no list), or no
 * revenue network read while some are in error (no sale known, which is not « no sale »).
 */
const tableUnavailable = (
  table: { unavailable: boolean; excluded: string[] } | null
) =>
  !table
    ? t('metriks.unavailableSources', { sources: sourceName('clicks') })
    : table.unavailable
      ? t('metriks.unavailableSources', {
          sources: sourceNames(table.excluded),
        })
      : null
</script>

<template>
  <MetriksShell :live="live ?? null" :status="status" @retry="refresh()">
    <section
      class="metriks-revenue__cards"
      :aria-label="t('metriks.overview.cardsLabel')"
    >
      <MetriksOverviewCard
        v-for="card in cards"
        :key="card.id"
        :card="card"
        :failed-source-names="sourceNames(card.failedSources)"
      />
    </section>

    <MetriksTable
      class="metriks-revenue__networks"
      data-testid="metriks-networks"
      :title="t('metriks.revenue.networks.title')"
      :columns="networkColumns"
      :rows="networkRows"
      :footer="networkTotal"
    />

    <div class="metriks-revenue__details">
      <MetriksTable
        data-testid="metriks-merchants"
        :title="t('metriks.revenue.merchants.title')"
        :columns="merchantColumns"
        :rows="merchantRows"
        :unavailable="tableUnavailable(merchants)"
        :empty="t('metriks.revenue.noSale')"
        :note="merchantNote"
      />
      <MetriksTable
        data-testid="metriks-origins"
        :title="t('metriks.revenue.origins.title')"
        :columns="originColumns"
        :rows="originRows"
        :footer="originTotal"
        :unavailable="tableUnavailable(origins)"
        :note="originNote"
      />
    </div>

    <p class="metriks-revenue__note text-body-small">
      {{ t('metriks.overview.note') }}
    </p>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-revenue__cards,
.metriks-revenue__details
  display: grid
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-16, 16px)
  margin-bottom: var(--space-16, 16px)

.metriks-revenue__networks
  margin-bottom: var(--space-16, 16px)

.metriks-revenue__note
  color: rgb(var(--v-theme-text-tertiary))

@media (min-width: 600px)
  .metriks-revenue__cards
    grid-template-columns: repeat(2, minmax(0, 1fr))

@media (min-width: 960px)
  .metriks-revenue__cards
    grid-template-columns: repeat(4, minmax(0, 1fr))

  // « Par marchand » and « Par page d'origine » side by side (maquette).
  .metriks-revenue__details
    grid-template-columns: repeat(2, minmax(0, 1fr))
</style>
