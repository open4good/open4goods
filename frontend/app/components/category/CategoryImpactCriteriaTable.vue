<template>
  <!-- On a phone the rows are grids, which drops the table semantics in some browsers: the roles are explicit. -->
  <table
    class="impact-criteria-table"
    role="table"
    data-test="impact-criteria-table"
  >
    <caption class="d-sr-only">
      {{
        t('category.ecoscorePage.criteriaTable.caption')
      }}
    </caption>
    <thead role="rowgroup">
      <tr role="row">
        <th scope="col" role="columnheader">
          {{ t('category.ecoscorePage.method.method.criterion') }}
        </th>
        <th
          scope="col"
          role="columnheader"
          class="impact-criteria-table__description-head"
        >
          {{ t('category.ecoscorePage.criteriaTable.description') }}
        </th>
        <th
          scope="col"
          role="columnheader"
          class="impact-criteria-table__weight"
        >
          {{ t('category.ecoscorePage.method.method.weight') }}
        </th>
      </tr>
    </thead>
    <tbody role="rowgroup">
      <tr
        v-for="row in rows"
        :key="row.key"
        role="row"
        data-test="impact-criteria-row"
      >
        <th scope="row" role="rowheader">{{ row.label }}</th>
        <td role="cell" class="impact-criteria-table__description">
          {{ row.description }}
        </td>
        <td role="cell" class="impact-criteria-table__weight">
          {{ row.weightLabel }}
          <span
            v-if="row.percent"
            class="impact-criteria-table__bar"
            aria-hidden="true"
            :style="{ width: `${(row.percent / heaviest) * 100}%` }"
          />
        </td>
      </tr>
    </tbody>
  </table>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

export interface ImpactCriteriaTableRow {
  key: string
  label: string
  description: string
  /** Displayed weight, integer percentage; null when the matrix does not weigh the criterion. */
  percent: number | null
  weightLabel: string
}

const props = defineProps<{
  /** Criteria, heaviest first. */
  rows: ImpactCriteriaTableRow[]
}>()

const { t } = useI18n()

/** Reference of the bars: the heaviest criterion fills its cell. */
const heaviest = computed(() =>
  Math.max(1, ...props.rows.map(row => row.percent ?? 0))
)
</script>

<style scoped>
.impact-criteria-table {
  width: 100%;
  border-collapse: collapse;
  color: rgb(var(--v-theme-text-primary));
}

.impact-criteria-table th,
.impact-criteria-table td {
  padding: var(--space-12) var(--space-16) var(--space-12) 0;
  text-align: left;
  vertical-align: top;
  overflow-wrap: anywhere;
}

.impact-criteria-table tr {
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle));
}

.impact-criteria-table thead th {
  font-size: 0.875rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-secondary));
}

.impact-criteria-table tbody th {
  width: 30%;
  font-weight: 600;
}

.impact-criteria-table td.impact-criteria-table__description {
  color: rgb(var(--v-theme-text-secondary));
}

.impact-criteria-table th.impact-criteria-table__weight,
.impact-criteria-table td.impact-criteria-table__weight {
  width: 7rem;
  padding-right: 0;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.impact-criteria-table td.impact-criteria-table__weight {
  font-weight: 700;
}

.impact-criteria-table__bar {
  display: block;
  height: 0.375rem;
  margin: var(--space-4) 0 0 auto;
  border-radius: 999px;
  background: rgb(var(--v-theme-action-secondary));
}

@media (max-width: 599.98px) {
  .impact-criteria-table,
  .impact-criteria-table thead,
  .impact-criteria-table tbody {
    display: block;
  }

  .impact-criteria-table tr {
    display: grid;
    grid-template-columns: minmax(0, 1fr) 5.5rem;
    column-gap: var(--space-12);
    padding: var(--space-12) 0;
  }

  .impact-criteria-table th,
  .impact-criteria-table td {
    padding: 0;
  }

  .impact-criteria-table tbody th,
  .impact-criteria-table th.impact-criteria-table__weight,
  .impact-criteria-table td.impact-criteria-table__weight {
    width: auto;
  }

  .impact-criteria-table .impact-criteria-table__weight {
    grid-area: 1 / 2;
  }

  .impact-criteria-table td.impact-criteria-table__description {
    grid-column: 1 / -1;
    margin-top: var(--space-4);
  }

  .impact-criteria-table td.impact-criteria-table__description:empty {
    display: none;
  }

  .impact-criteria-table .impact-criteria-table__description-head {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
  }
}
</style>
