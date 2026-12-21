<script setup lang="ts">
/**
 * Table card of the /metriks sub-pages (GOU-4576): a title, a table whose first column names the row (with an
 * optional link and a second line), formatted cells, an optional total in the footer and a note. On a phone
 * the table scrolls inside its card, never the page. `unavailable` replaces the table when its source is in
 * error: never an empty table that would read as « nothing ».
 */
import type {
  MetriksTableColumn,
  MetriksTableRow,
} from '~/utils/_metriks-format'

defineProps<{
  title: string
  /** Header of the label column first, then one per cell. */
  columns: MetriksTableColumn[]
  rows: MetriksTableRow[]
  footer?: MetriksTableRow | null
  /** Text shown instead of the table, e.g. the source in error. */
  unavailable?: string | null
  /** Text shown when there is no row. */
  empty?: string
  note?: string | null
}>()
</script>

<template>
  <v-card class="metriks-table" flat>
    <h2 class="metriks-table__title text-label-large">{{ title }}</h2>
    <p
      v-if="unavailable"
      class="metriks-table__message text-body-small"
      data-testid="metriks-table-unavailable"
    >
      {{ unavailable }}
    </p>
    <p
      v-else-if="rows.length === 0 && !footer"
      class="metriks-table__message text-body-small"
    >
      {{ empty }}
    </p>
    <v-table v-else density="compact" class="metriks-table__table">
      <caption class="metriks-table__caption">
        {{
          title
        }}
      </caption>
      <thead>
        <tr>
          <th
            v-for="(column, index) in columns"
            :key="index"
            scope="col"
            :class="{ 'metriks-table__number': column.numeric }"
          >
            {{ column.label }}
          </th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.key" data-testid="metriks-table-row">
          <th scope="row" class="metriks-table__label">
            <NuxtLink
              v-if="row.href"
              :to="row.href"
              :prefetch="false"
              class="metriks-table__link"
              >{{ row.label }}</NuxtLink
            >
            <template v-else>{{ row.label }}</template>
            <span v-if="row.sub" class="metriks-table__sub text-body-small">{{
              row.sub
            }}</span>
          </th>
          <td
            v-for="(cell, index) in row.cells"
            :key="index"
            :class="{ 'metriks-table__number': columns[index + 1]?.numeric }"
          >
            {{ cell }}
          </td>
        </tr>
      </tbody>
      <tfoot v-if="footer">
        <tr data-testid="metriks-table-total">
          <th scope="row" class="metriks-table__label">
            {{ footer.label }}
            <span
              v-if="footer.sub"
              class="metriks-table__sub text-body-small"
              >{{ footer.sub }}</span
            >
          </th>
          <td
            v-for="(cell, index) in footer.cells"
            :key="index"
            :class="{ 'metriks-table__number': columns[index + 1]?.numeric }"
          >
            {{ cell }}
          </td>
        </tr>
      </tfoot>
    </v-table>
    <p v-if="note" class="metriks-table__note text-body-small">{{ note }}</p>
  </v-card>
</template>

<style scoped lang="sass">
.metriks-table
  min-width: 0
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))

.metriks-table__title
  color: rgb(var(--v-theme-text-secondary))
  font-weight: 600
  margin-bottom: var(--space-8, 8px)

.metriks-table__table
  background: transparent

// The title is the visible h2; the caption names the table for screen readers.
.metriks-table__caption
  position: absolute
  width: 1px
  height: 1px
  overflow: hidden
  clip-path: inset(50%)
  white-space: nowrap

.metriks-table__table :deep(th),
.metriks-table__table :deep(td)
  color: rgb(var(--v-theme-text-primary))

.metriks-table__table :deep(thead th)
  color: rgb(var(--v-theme-text-secondary))
  font-weight: 600

.metriks-table__label
  font-weight: 400
  text-align: start
  overflow-wrap: anywhere
  min-width: 128px

.metriks-table__number
  text-align: end !important
  white-space: nowrap
  font-variant-numeric: tabular-nums

.metriks-table__table tfoot th,
.metriks-table__table tfoot td
  font-weight: 700

.metriks-table__sub
  display: block
  color: rgb(var(--v-theme-text-tertiary))

.metriks-table__link
  color: rgb(var(--v-theme-text-link))

.metriks-table__message,
.metriks-table__note
  color: rgb(var(--v-theme-text-tertiary))

.metriks-table__note
  margin-top: var(--space-8, 8px)
</style>
