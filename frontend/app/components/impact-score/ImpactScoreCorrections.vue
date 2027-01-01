<template>
  <section class="impact-corrections" :aria-labelledby="titleId">
    <h2 :id="titleId" class="text-title-large font-weight-bold mt-8 mb-2">
      {{ t('impactScoreVersionsPage.corrections.title') }}
    </h2>
    <p class="text-body-large mb-4">
      {{ t('impactScoreVersionsPage.corrections.intro') }}
    </p>
    <!-- On a phone each cell is a line with its head: explicit roles keep the table readable. -->
    <table role="table" :aria-labelledby="titleId">
      <thead role="rowgroup">
        <tr role="row">
          <th
            v-for="column in COLUMNS"
            :key="column"
            scope="col"
            role="columnheader"
          >
            {{ t(`impactScoreVersionsPage.corrections.${column}`) }}
          </th>
        </tr>
      </thead>
      <tbody role="rowgroup">
        <tr
          v-for="{ id, date } in IMPACT_SCORE_CORRECTIONS"
          :key="id"
          role="row"
        >
          <td role="cell">
            <time :datetime="date">{{ formatDate(date) }}</time>
          </td>
          <td v-for="column in TEXT_COLUMNS" :key="column" role="cell">
            <span class="impact-corrections__head" aria-hidden="true">
              {{ t(`impactScoreVersionsPage.corrections.${column}`) }}
            </span>
            {{
              t(`impactScoreVersionsPage.corrections.entries.${id}.${column}`)
            }}
          </td>
        </tr>
      </tbody>
    </table>
    <p class="mt-4">
      <NuxtLink
        :to="resolveLocalizedRoutePath('feedback', locale)"
        class="impact-corrections__link"
      >
        {{ t('impactScoreVersionsPage.corrections.report') }}
      </NuxtLink>
    </p>
  </section>
</template>

<script setup lang="ts">
import { useId } from 'vue'
import { useI18n } from 'vue-i18n'
import { IMPACT_SCORE_CORRECTIONS } from '~~/shared/utils/impact-score-corrections'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const TEXT_COLUMNS = ['scope', 'wrong', 'changed'] as const
const COLUMNS = ['date', ...TEXT_COLUMNS] as const

const { t, locale } = useI18n()
const titleId = useId()

const formatDate = (iso: string) =>
  new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'long',
    timeZone: 'UTC',
  }).format(new Date(iso))
</script>

<style scoped lang="sass">
.impact-corrections
  > p
    max-width: var(--layout-reading-max-width)

  table
    width: 100%
    border-collapse: collapse

  th,
  td
    padding: var(--space-12) var(--space-12) var(--space-12) 0
    text-align: left
    vertical-align: top
    overflow-wrap: anywhere

  tr
    border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

.impact-corrections__head
  display: none

.impact-corrections__link
  color: rgb(var(--v-theme-text-link))

@media (max-width: 599.98px)
  .impact-corrections
    table,
    tbody,
    tr,
    td
      display: block

    thead
      position: absolute
      width: 1px
      height: 1px
      overflow: hidden
      clip: rect(0, 0, 0, 0)

    tr
      padding: var(--space-12) 0

    td
      padding: var(--space-4) 0

  .impact-corrections__head
    display: block
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-secondary))
</style>
