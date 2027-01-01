<template>
  <article class="impact-details">
    <header class="impact-details__header">
      <h3 class="impact-details__title">
        {{ $t('product.impact.detailsTitle') }}
      </h3>
      <v-btn
        v-if="hasVirtualScores"
        variant="text"
        density="compact"
        class="impact-details__virtual-toggle"
        color="action-secondary"
        :prepend-icon="
          showVirtualScores ? mdiCheckCircleOutline : mdiCircleOutline
        "
        @click="showVirtualScores = !showVirtualScores"
      >
        {{ $t('product.impact.showVirtualScores') }}
      </v-btn>
    </header>
    <v-data-table
      v-if="hasRows"
      v-model:expanded="expandedSubscores"
      :headers="headers"
      :items="tableItems"
      :items-per-page="itemsPerPage"
      :row-props="rowProps"
      class="impact-details__table"
      density="compact"
      hide-default-footer
    >
      <template #[`item.label`]="{ item }">
        <div
          class="impact-details__label"
          :class="{
            'impact-details__label--child': item.rowType === 'subscore',
            'impact-details__label--aggregate': item.rowType === 'aggregate',
            'cursor-pointer':
              item.rowType === 'aggregate' || item.rowType === 'subscore',
          }"
          @click="
            item.rowType === 'aggregate'
              ? toggleGroup(item.id)
              : toggleSubscoreExpansion(item)
          "
        >
          <v-btn
            v-if="item.rowType === 'aggregate'"
            class="impact-details__toggle"
            icon
            density="comfortable"
            variant="text"
            :aria-label="
              isGroupExpanded(item.id)
                ? $t('product.impact.hideDetails')
                : $t('product.impact.subscoreDetailsToggle')
            "
            @click.stop="toggleGroup(item.id)"
          >
            <v-icon
              :icon="isGroupExpanded(item.id) ? mdiChevronUp : mdiChevronDown"
              size="18"
            />
          </v-btn>

          <v-btn
            v-else-if="item.rowType === 'subscore'"
            class="impact-details__toggle"
            icon
            density="comfortable"
            variant="text"
            :aria-label="
              expandedSubscores.includes(item.id)
                ? $t('product.impact.hideDetails')
                : $t('product.impact.subscoreDetailsToggle')
            "
            @click.stop="toggleSubscoreExpansion(item)"
          >
            <v-icon
              :icon="
                expandedSubscores.includes(item.id)
                  ? mdiChevronUp
                  : mdiChevronDown
              "
              size="18"
            />
          </v-btn>
          <span class="impact-details__label-body">
            <span class="impact-details__indicator">
              {{ item.label }}
              <v-icon
                v-if="item.virtual"
                :icon="mdiFlaskOutline"
                size="16"
                class="ml-2 text-disabled"
                :title="$t('product.impact.showVirtualScores')"
              />
            </span>
            <!-- Value stacked under the label on phones, where the value
                 column is hidden to avoid a horizontal scroll. -->
            <span
              v-if="hasAttributeValue(item)"
              class="impact-details__label-value"
              @click.stop
            >
              <ProductAttributeSourcingLabel
                v-if="item.attributeSourcing"
                :sourcing="item.attributeSourcing"
                :value="item.attributeValue"
                :name="item.label"
              />
              <span v-else>{{ item.attributeValue }}</span>
            </span>
          </span>
        </div>
      </template>
      <template #[`item.attributeValue`]="{ item }">
        <span
          class="impact-details__attribute"
          :class="{
            'impact-details__cell--child': item.rowType === 'subscore',
          }"
        >
          <ProductAttributeSourcingLabel
            v-if="item.attributeSourcing"
            :sourcing="item.attributeSourcing"
            :value="item.attributeValue"
            :name="item.label"
          />
          <span v-else>{{ item.attributeValue }}</span>
        </span>
      </template>

      <template #[`item.scoreOn20`]="{ item }">
        <div
          class="impact-details__score-on-20"
          :class="{
            'impact-details__score-on-20--aggregate':
              item.rowType === 'aggregate',
          }"
        >
          <v-chip
            v-if="item.scoreOn20 != null"
            :color="
              item.scoreOn20 < 10
                ? 'error'
                : item.scoreOn20 < 15
                  ? 'warning'
                  : 'success'
            "
            variant="text"
            size="small"
            class="font-weight-bold"
          >
            {{ formatScoreOn20(item.scoreOn20) }}
            <span class="impact-details__score-max">/ 20</span>
          </v-chip>
          <!-- A brand criterion without value is brand data, not missing
               product data (GOU-4469): same wording as its card. -->
          <span
            v-else-if="item.notFilled && item.score?.brandCriterion"
            class="text-medium-emphasis"
            data-test="impact-details-brand-no-value"
          >
            {{ $t('components.impactScore.brandPart.noValue') }}
          </span>
          <span v-else-if="item.notFilled" class="text-medium-emphasis">
            {{ notFilledLabel(item) }}
          </span>
          <span v-else class="text-disabled">—</span>
        </div>
      </template>

      <template #expanded-row="{ columns, item }">
        <tr class="impact-details__expanded-row">
          <td :colspan="columns.length" class="pa-4 bg-surface-light">
            <ProductImpactSubscoreCard
              v-if="item.score"
              :score="item.score"
              :product-name="productName"
              :product-brand="productBrand"
              :product-model="productModel"
              :product-image="productImage"
              :vertical-title="verticalTitle"
              class="mx-auto"
              style="max-width: 800px"
            />
          </td>
        </tr>
      </template>
    </v-data-table>
    <p v-else class="impact-details__empty">
      {{ $t('product.impact.noDetailsAvailable') }}
    </p>
  </article>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  mdiCheckCircleOutline,
  mdiChevronDown,
  mdiChevronUp,
  mdiCircleOutline,
  mdiFlaskOutline,
} from '@mdi/js'
import type { DataTableHeader } from 'vuetify'
import ProductAttributeSourcingLabel from '~/components/product/attributes/ProductAttributeSourcingLabel.vue'
import ProductImpactSubscoreCard from './ProductImpactSubscoreCard.vue'
import type { ScoreView } from './impact-types'
import { resolveBrandCriterionScore } from '~/utils/_impact-score-brand-part'
import { formatAttributeText } from '~/utils/_number-formatting'
import { resolveOptionalPlural } from '~/utils/_optional-plural-unit'
import {
  buildImpactAggregateAnchorId,
  buildImpactScoreGroups,
} from './impact-score-groups'

const props = defineProps<{
  scores: ScoreView[]
  productName?: string
  productBrand?: string
  productModel?: string
  productImage?: string
  verticalTitle?: string
  expandedScoreId?: string | null
}>()

const productName = computed(() => props.productName ?? '')
const productBrand = computed(() => props.productBrand ?? '')
const productModel = computed(() => props.productModel ?? '')
const productImage = computed(() => props.productImage ?? '')
const verticalTitle = computed(() => props.verticalTitle ?? '')

type DetailedScore = ScoreView & {
  displayValue: number | null
  coefficient: number | null
  scoreOn20: number | null
  virtual?: boolean
}
type TableRow = {
  id: string
  label: string
  attributeValue: string
  attributeSourcing: ScoreView['attributeSourcing']
  displayValue: number | null
  coefficient: number | null
  scoreOn20: number | null

  virtual?: boolean
  rowType: 'aggregate' | 'subscore' | 'standalone'
  parentId?: string
  notFilled?: boolean
  /** Source score, set on score rows (aggregate rows have none). */
  score?: DetailedScore
}

const resolveScoreValue = (score: ScoreView | null): number | null => {
  if (!score) {
    return null
  }

  if (score.relativeValue != null && Number.isFinite(score.relativeValue)) {
    return Number(score.relativeValue)
  }

  if (score.value != null && Number.isFinite(score.value)) {
    return Number(score.value)
  }

  return null
}

const resolveCoefficientValue = (
  value: number | null | undefined
): number | null => {
  if (value == null) {
    return null
  }

  const numeric = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(numeric)) {
    return null
  }

  return Math.min(Math.max(numeric, 0), 1)
}

const { t, n, locale } = useI18n()

// Locale decimal separator ("11,0" in French), like the score of the hero.
const formatScoreOn20 = (value: number) =>
  n(value, { minimumFractionDigits: 1, maximumFractionDigits: 1 })

/** Version 3 tells an unknown criterion from one that does not apply. */
const notFilledLabel = (item: TableRow) => {
  const status = item.score?.frozen?.criterion?.status
  if (status === 'unknown') return t('components.impactScore.v3.unknownShort')
  return status === 'notApplicable'
    ? t('components.impactScore.v3.notApplicableShort')
    : t('components.impactScore.v2.criterionNotFilled')
}

const hasAttributeValue = (item: TableRow) =>
  item.rowType !== 'aggregate' &&
  Boolean(item.attributeValue) &&
  item.attributeValue !== '—'

const expandedGroups = ref<Set<string>>(new Set())
const expandedSubscores = ref<string[]>([])
const showVirtualScores = ref(false)

const formatAttributeValue = (score: ScoreView) => {
  const raw = score.attributeValue?.toString().trim()
  if (!raw) {
    return '—'
  }
  const text = formatAttributeText(raw, n)

  const suffix =
    score.attributeSuffix?.toString().trim() ||
    score.unit?.toString().trim() ||
    ''
  return suffix.length
    ? `${text} ${resolveOptionalPlural(suffix, raw, locale.value)}`
    : text
}

const displayScores = computed<DetailedScore[]>(() =>
  props.scores
    .filter(score => {
      if (score.id === 'ECOSCORE') return false
      if (!showVirtualScores.value && score.virtual) return false
      return true
    })
    .map(score => ({
      ...score,
      displayValue: resolveScoreValue(score),
      coefficient: resolveCoefficientValue(score.coefficient ?? null),
      // A brand criterion reads the value of its card (14,6), not the on20 rounded
      // by the api (15), GOU-4675. The DIVERS mean below averages these values.
      scoreOn20: resolveBrandCriterionScore(score).on20,
      virtual: score.virtual,
    }))
)

const hasVirtualScores = computed(() =>
  props.scores.some(score => score.virtual && score.id !== 'ECOSCORE')
)

const groupedScores = computed(() =>
  buildImpactScoreGroups(displayScores.value, t)
)

const headers = computed<DataTableHeader<TableRow>[]>(() => [
  {
    key: 'scoreOn20',
    title: t('product.impact.tableHeaders.scoreOn20'),
    align: 'start', // Changed align to start since it's now first column
    sortable: false,
  },
  {
    key: 'label',
    title: t('product.impact.tableHeaders.scoreName'),
    sortable: false,
  },
  {
    key: 'attributeValue',
    title: t('product.impact.tableHeaders.attributeValue'),
    sortable: false,
    // Hidden on phones, where the value is stacked under the label.
    headerProps: { class: 'impact-details__col-value' },
    cellProps: { class: 'impact-details__col-value' },
  },
])

const buildTableRow = (
  score: DetailedScore,
  rowType: TableRow['rowType'],
  parentId?: string
): TableRow => ({
  ...score,
  id: score.id,
  label: score.label,
  attributeValue: formatAttributeValue(score),
  attributeSourcing: score.attributeSourcing ?? null,
  displayValue: score.displayValue,
  coefficient: score.coefficient,
  scoreOn20: score.scoreOn20,
  notFilled: score.notFilled ?? false,
  virtual: score.virtual,
  rowType,
  parentId,
  score,
})

const resolveAverage = (values: number[]) =>
  values.reduce((sum, value) => sum + value, 0) / values.length

const resolveAggregateDisplayValue = (
  aggregateId: string,
  aggregateScore: DetailedScore | null,
  subscores: DetailedScore[]
): { displayValue: number | null; scoreOn20: number | null } => {
  const result = {
    displayValue: null as number | null,
    scoreOn20: null as number | null,
  }

  const directValue = resolveScoreValue(aggregateScore)
  if (directValue != null) {
    result.displayValue = directValue
  }

  if (
    aggregateScore?.on20 != null &&
    Number.isFinite(Number(aggregateScore.on20))
  ) {
    result.scoreOn20 = Number(aggregateScore.on20)
  }

  if (result.displayValue == null) {
    const aggregateValues = subscores
      .map(score =>
        score.aggregates?.[aggregateId] &&
        Number.isFinite(Number(score.aggregates[aggregateId]))
          ? Number(score.aggregates[aggregateId])
          : null
      )
      .filter((value): value is number => value != null)

    if (aggregateValues.length) {
      result.displayValue = resolveAverage(aggregateValues)
    } else {
      const childValues = subscores
        .map(score => score.displayValue)
        .filter((value): value is number => value != null)

      if (childValues.length) {
        result.displayValue = resolveAverage(childValues)
      }
    }
  }

  // Fallback for aggregations if not present on parent
  // We prioritize direct value, but if missing we might need to compute
  // For scoreOn20, usually it is on the aggregate score. If not, average subscores.

  if (result.scoreOn20 == null) {
    const subScoresOn20 = subscores
      .map(s => s.scoreOn20)
      .filter((v): v is number => v != null)

    if (subScoresOn20.length) {
      result.scoreOn20 = resolveAverage(subScoresOn20)
    }
  }

  return result
}

const buildAggregateRow = (
  aggregateId: string,
  label: string,
  aggregateScore: DetailedScore | null,
  subscores: DetailedScore[]
): TableRow => {
  const { displayValue, scoreOn20 } = resolveAggregateDisplayValue(
    aggregateId,
    aggregateScore,
    subscores
  )
  return {
    id: aggregateId,
    label,
    attributeValue: '',
    attributeSourcing: null,
    displayValue: displayValue,
    coefficient: aggregateScore?.coefficient ?? null,
    scoreOn20: scoreOn20,

    virtual: aggregateScore?.virtual,
    rowType: 'aggregate',
  }
}

const tableItems = computed<TableRow[]>(() => {
  const rows: TableRow[] = []
  const expanded = new Set(expandedGroups.value)

  groupedScores.value.groups.forEach(group => {
    rows.push(
      buildAggregateRow(group.id, group.label, group.aggregate, group.subscores)
    )

    if (expanded.has(group.id)) {
      rows.push(
        ...group.subscores.map(score =>
          buildTableRow(score, 'subscore', group.id)
        )
      )
    }
  })

  if (groupedScores.value.divers) {
    rows.push(
      buildAggregateRow(
        groupedScores.value.divers.id,
        groupedScores.value.divers.label,
        null,
        groupedScores.value.divers.subscores
      )
    )

    if (expanded.has(groupedScores.value.divers.id)) {
      rows.push(
        ...groupedScores.value.divers.subscores.map(score =>
          buildTableRow(score, 'subscore', groupedScores.value.divers?.id)
        )
      )
    }
  }

  return rows
})

const hasRows = computed(() => tableItems.value.length > 0)
const itemsPerPage = computed(() => Math.max(tableItems.value.length, 1))

const rowProps = ({ item }: { item: TableRow }) => ({
  id:
    item.rowType === 'aggregate'
      ? buildImpactAggregateAnchorId(item.id)
      : undefined,
})

const toggleGroup = (groupId: string) => {
  const next = new Set(expandedGroups.value)
  if (next.has(groupId)) {
    next.delete(groupId)
  } else {
    next.add(groupId)
  }

  expandedGroups.value = next
}

const isGroupExpanded = (groupId: string) => expandedGroups.value.has(groupId)

const toggleSubscoreExpansion = (item: TableRow) => {
  if (item.rowType !== 'subscore') return

  const id = item.id
  const index = expandedSubscores.value.indexOf(id)

  if (index === -1) {
    expandedSubscores.value.push(id)
  } else {
    expandedSubscores.value.splice(index, 1)
  }
}

const expandScore = (scoreId: string) => {
  // Check if it's a group ID
  if (groupedScores.value.groups.some(g => g.id === scoreId)) {
    if (!expandedGroups.value.has(scoreId)) {
      expandedGroups.value.add(scoreId)
      // Trigger reactivity
      expandedGroups.value = new Set(expandedGroups.value)
    }
    return
  }

  // Check if it's the 'divers' group ID
  if (groupedScores.value.divers?.id === scoreId) {
    if (!expandedGroups.value.has(scoreId)) {
      expandedGroups.value.add(scoreId)
      expandedGroups.value = new Set(expandedGroups.value)
    }
    return
  }

  // Check if it's a subscore
  let foundGroup = groupedScores.value.groups.find(g =>
    g.subscores.some(s => s.id === scoreId)
  )

  if (
    !foundGroup &&
    groupedScores.value.divers?.subscores.some(s => s.id === scoreId)
  ) {
    foundGroup = groupedScores.value.divers
  }

  if (foundGroup) {
    // Expand the group
    if (!expandedGroups.value.has(foundGroup.id)) {
      expandedGroups.value.add(foundGroup.id)
      expandedGroups.value = new Set(expandedGroups.value)
    }

    // Expand the subscore (add to expandedSubscores if not present)
    if (!expandedSubscores.value.includes(scoreId)) {
      expandedSubscores.value.push(scoreId)
    }

    // Also expand all sibling subscores if the target was the group itself (via navigation anchor assumption) or if we want to be generous
    // If the input scoreId MATCHES the group ID (which matches foundGroup.id), we should expand ALL subscores
    if (scoreId === foundGroup.id) {
      foundGroup.subscores.forEach(s => {
        if (!expandedSubscores.value.includes(s.id)) {
          expandedSubscores.value.push(s.id)
        }
      })
    }
  }
}

watch(
  groupedScores,
  files => {
    const groups = files.groups.map(g => g.id)

    if (files.divers) {
      groups.push(files.divers.id)
    }

    // Expand all groups (Level 1)
    expandedGroups.value = new Set([...expandedGroups.value, ...groups])
  },
  { immediate: true }
)

watch(
  () => props.expandedScoreId,
  newId => {
    if (newId) {
      expandScore(newId)
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.impact-details {
  background: rgba(var(--v-theme-surface-glass), 0.9);
  border-radius: 24px;
  padding: 1.5rem;
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.05);
  overflow-x: auto;
}

.impact-details__header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 1rem;
  flex-wrap: wrap;
  gap: 1rem;
}

.impact-details__title {
  margin: 0;
  font-size: 1.2rem;
  font-weight: 600;
}

.impact-details__virtual-toggle {
  text-transform: none;
  font-weight: 600;
  letter-spacing: normal;
}

.impact-details__table {
  background: transparent;
  --v-data-table-header-background: transparent;
}

.impact-details__table :deep(.v-data-table__tr) {
  border-color: rgba(var(--v-theme-border-primary-strong), 0.08);
}

.impact-details__table :deep(th) {
  font-weight: 600;
  color: rgba(var(--v-theme-text-secondary), 0.95);
  font-size: 1.1rem;
}

.impact-details__table :deep(td) {
  font-weight: 400;
  color: rgb(var(--v-theme-text-primary));
  font-size: 1.1rem;
}

.impact-details__indicator {
  display: inline-flex;
  align-items: center;
  font-weight: 600;
}

.impact-details__label {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
}

.impact-details__label--aggregate {
  font-weight: 700;
}

.impact-details__label--child {
  padding-left: 1.75rem;
  font-size: 0.95rem;
  font-weight: 400;
  color: rgba(var(--v-theme-text-primary), 0.85);
}

.impact-details__toggle {
  margin-left: -0.25rem;
}

.impact-details__attribute {
  display: inline-flex;
  align-items: center;
}

.impact-details__value {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
}

.impact-details__value-text {
  font-weight: 400;
  color: rgb(var(--v-theme-text-primary));
}

.impact-details__coefficient-empty {
  color: rgba(var(--v-theme-text-secondary), 0.6);
}

.impact-details__coefficient {
  display: inline-flex;
  align-items: center;
}

.impact-details__lifecycle {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.4rem;
}

.impact-details__cell--child {
  padding-left: 1.75rem;
}

.impact-details__empty {
  margin: 0;
  color: rgba(var(--v-theme-text-secondary), 0.85);
  font-size: 0.95rem;
}

.impact-details__label-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.impact-details__label-value {
  display: none;
}

/* The chip content is a flex box, which drops the space before the span. */
.impact-details__score-max {
  margin-inline-start: 0.25em;
}

/* Phones (360-390px): the three columns needed about 420px. The value column
 * is hidden and its value stacked under the label, the score drops its "/ 20"
 * (the column header says it) and the cells get tighter, so the table fits
 * without a horizontal scroll. */
@media (max-width: 599.98px) {
  .impact-details {
    padding: 1rem 0.75rem;
  }

  .impact-details__table :deep(.v-data-table__th),
  .impact-details__table :deep(.v-data-table__td) {
    padding: 0 0.5rem;
    font-size: 0.95rem;
  }

  .impact-details__table :deep(.impact-details__col-value) {
    display: none;
  }

  .impact-details__label-value {
    display: block;
    font-size: 0.85rem;
    font-weight: 400;
    color: rgba(var(--v-theme-text-secondary), 0.95);
  }

  .impact-details__label--child {
    padding-left: 0.5rem;
  }

  .impact-details__toggle {
    width: 32px;
    height: 32px;
  }

  .impact-details__score-max {
    display: none;
  }
}
</style>
