<script setup lang="ts">
/**
 * MetriksTable — Vuetify data table showing all metrics with filtering, search, and sorting.
 *
 * Clicking a row emits 'select' to add a metric to the chart.
 * Supports provider, group, and tag filtering.
 */
import type { MetrikWithTrend } from '~/types/metriks'
import {
  formatMetrikValue,
  getParamsPreviousValue,
} from '~/composables/useMetriks'

const props = withDefaults(
  defineProps<{
    /** Full list of enriched metrics. */
    metriks: MetrikWithTrend[]
    loading?: boolean
    compareLabel?: string
    /** Optional: only show metrics matching these tags. */
    filterTags?: string[]
    /** Optional: only show metrics matching these groups. */
    filterGroups?: string[]
    /** Optional: only show metrics matching these providers. */
    filterProviders?: string[]
    /** Set of currently selected metric IDs (shown in chart). */
    selectedIds?: Set<string>
  }>(),
  {
    filterTags: () => [],
    filterGroups: () => [],
    filterProviders: () => [],
    selectedIds: () => new Set<string>(),
    compareLabel: undefined,
  }
)

const emit = defineEmits<{
  select: [metrik: MetrikWithTrend]
}>()

const { t, locale } = useI18n()

const search = ref('')

/** Filtered metrics based on search, provider, group and tag filters. */
const filteredMetriks = computed(() => {
  let result = props.metriks

  // Apply provider filter
  if (props.filterProviders.length > 0) {
    result = result.filter(m => props.filterProviders.includes(m.provider))
  }

  // Apply group filter
  if (props.filterGroups.length > 0) {
    result = result.filter(m =>
      props.filterGroups.some((grp: string) => m.groups.includes(grp))
    )
  }

  // Apply tag filter
  if (props.filterTags.length > 0) {
    result = result.filter(m =>
      props.filterTags.some((tag: string) => m.tags.includes(tag))
    )
  }

  // Apply text search
  if (search.value.trim()) {
    const q = search.value.toLowerCase()
    result = result.filter(
      m =>
        m.name.toLowerCase().includes(q) ||
        m.id.toLowerCase().includes(q) ||
        m.description.toLowerCase().includes(q) ||
        m.providerDisplayName.toLowerCase().includes(q)
    )
  }

  return result
})

const headers = computed(() => [
  { title: '', key: 'data-table-expand', sortable: false, width: '40px' },
  { title: '', key: 'selected', sortable: false, width: '40px' },
  {
    title: t('metriks.table.provider'),
    key: 'providerDisplayName',
    sortable: true,
  },
  { title: t('metriks.table.name'), key: 'name', sortable: true },
  { title: t('metriks.table.value'), key: 'value', sortable: true },
  { title: t('metriks.table.trend'), key: 'percentChange', sortable: true },
  { title: t('metriks.table.unit'), key: 'unit', sortable: true },
  { title: t('metriks.table.status'), key: 'status', sortable: true },
  { title: '', key: 'drilldown', sortable: false, width: '40px' },
])

function trendDisplay(m: MetrikWithTrend): string {
  if (m.percentChange === null) return '—'
  const sign = m.percentChange > 0 ? '+' : ''
  return `${sign}${m.percentChange.toFixed(1)}%`
}

function trendColor(m: MetrikWithTrend): string {
  if (m.percentChange === null) return 'grey'
  if (m.percentChange > 0) return 'success'
  if (m.percentChange < 0) return 'error'
  return 'grey'
}
</script>

<template>
  <v-card variant="outlined" rounded="lg">
    <v-card-title class="d-flex align-center ga-3 flex-wrap pa-4">
      <v-icon icon="mdi-table-large" color="primary" />
      <span>{{ t('metriks.table.title') }}</span>
      <v-spacer />
      <v-text-field
        v-model="search"
        :label="t('metriks.table.search')"
        prepend-inner-icon="mdi-magnify"
        variant="outlined"
        density="compact"
        hide-details
        clearable
        style="max-width: 300px"
      />
    </v-card-title>

    <v-data-table
      :items="filteredMetriks"
      :headers="headers"
      :search="undefined"
      density="comfortable"
      hover
      items-per-page="-1"
      show-expand
      expand-on-click
      class="metriks-table"
      :no-data-text="t('metriks.table.noData')"
      :items-per-page-text="t('metriks.table.itemsPerPage')"
    >
      <!-- Chart selection toggle -->
      <template #[`item.selected`]="{ item }">
        <v-btn
          icon
          size="x-small"
          variant="text"
          :color="selectedIds.has(item.id) ? 'primary' : undefined"
          @click.stop="emit('select', item)"
        >
          <v-icon
            :icon="
              selectedIds.has(item.id)
                ? 'mdi-chart-line'
                : 'mdi-chart-line-variant'
            "
            size="18"
          />
        </v-btn>
      </template>

      <!-- Value column -->
      <template #[`item.value`]="{ item }">
        <div class="text-right font-weight-bold">
          <v-tooltip location="top" activator="parent">
            <div class="text-body-small font-weight-bold mb-1">
              {{ t('metriks.table.historyTooltipTitle') }}
            </div>
            <table class="history-table">
              <tbody>
                <tr
                  v-for="(point, i) in item.history.slice(-10).reverse()"
                  :key="i"
                >
                  <td class="pr-2">{{ point.date }}</td>
                  <td class="text-right">
                    {{ formatMetrikValue(point.value, item.unit, locale) }}
                  </td>
                </tr>
              </tbody>
            </table>
          </v-tooltip>
          <span
            v-if="item.status === 'error'"
            class="text-error metrik-error"
            data-testid="metrik-error"
          >
            {{ t('metriks.error.label') }} —
            {{ item.errorMessage || t('metriks.error.unknown') }}
          </span>
          <template v-else>
            <span>{{ formatMetrikValue(item.value, item.unit, locale) }}</span>
            <span class="text-body-small text-medium-emphasis ml-1">{{
              item.unit
            }}</span>
            <div
              v-if="getParamsPreviousValue(item.params) !== null"
              class="text-body-small text-medium-emphasis font-weight-normal"
            >
              {{
                t('metriks.previousWindow', {
                  value: formatMetrikValue(
                    getParamsPreviousValue(item.params),
                    item.unit,
                    locale
                  ),
                })
              }}
            </div>
          </template>
        </div>
      </template>

      <template #[`header.percentChange`]>
        <div class="text-right">
          {{ t('metriks.table.trend') }}
          <div
            v-if="compareLabel"
            class="text-body-small text-medium-emphasis font-weight-normal"
          >
            {{ compareLabel }}
          </div>
        </div>
      </template>

      <!-- Trend column -->
      <template #[`item.percentChange`]="{ item }">
        <v-chip
          v-if="item.percentChange !== null"
          :color="trendColor(item)"
          size="x-small"
          variant="tonal"
        >
          {{ trendDisplay(item) }}
        </v-chip>
        <span v-else class="text-medium-emphasis">—</span>
      </template>

      <!-- Status column -->
      <template #[`item.status`]="{ item }">
        <v-icon
          :icon="item.status === 'ok' ? 'mdi-check-circle' : 'mdi-alert-circle'"
          :color="item.status === 'ok' ? 'success' : 'error'"
          size="18"
        />
      </template>

      <!-- Name column with tooltip -->
      <template #[`item.name`]="{ item }">
        <v-tooltip :text="item.description" location="top" max-width="400">
          <template #activator="{ props: tp }">
            <span
              v-bind="tp"
              class="text-truncate d-inline-block"
              style="max-width: 350px; cursor: pointer"
            >
              {{ item.name }}
            </span>
          </template>
        </v-tooltip>
      </template>

      <!-- Drilldown link column -->
      <template #[`item.drilldown`]="{ item }">
        <v-tooltip
          v-if="item.url"
          :text="t('metriks.toolbar.drilldown')"
          location="top"
        >
          <template #activator="{ props: tp }">
            <v-btn
              v-bind="tp"
              :href="item.url"
              target="_blank"
              rel="noopener noreferrer"
              icon
              size="x-small"
              variant="text"
              @click.stop
            >
              <v-icon icon="mdi-open-in-new" size="16" />
            </v-btn>
          </template>
        </v-tooltip>
      </template>

      <!-- Expanded row with timeline -->
      <template #expanded-row="{ item, columns }">
        <tr>
          <td :colspan="columns.length" class="pa-0">
            <MetriksTimeline :metrik="item" :height="140" />
          </td>
        </tr>
      </template>
    </v-data-table>
  </v-card>
</template>

<style scoped>
.metriks-table :deep(tr) {
  cursor: pointer;
}

.history-table {
  border-collapse: collapse;
  font-size: 0.75rem;
}
.history-table td {
  padding: 2px 4px;
}
</style>
