<script setup lang="ts">
/**
 * /metriks/rapports-hebdo (GOU-4577): the latest weekly report of the Metriks run (open4goods-config), rendered to
 * sanitised HTML by the server (`/api/metriks/weekly/latest`), as text on `surface.card`. Wide tables scroll
 * inside the card at 390 px instead of widening the page.
 */
import {
  useMetriksAccess,
  useMetriksWeekly,
} from '~/composables/useMetriksLive'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t } = useI18n()

useHead({ title: t('metriks.weekly.title') })

const isAdmin = useMetriksAccess()
const { data: digest, status, refresh } = useMetriksWeekly(isAdmin)
</script>

<template>
  <MetriksShell :live="null" :period-selector="false">
    <MetriksSourceFrame
      :status="status"
      :source-name="t('metriks.weekly.source')"
      @retry="refresh()"
    >
      <v-card class="metriks-weekly" flat data-testid="metriks-weekly">
        <!-- eslint-disable vue/no-v-html -- HTML sanitised by DOMPurify in server/utils/metriks.ts -->
        <div
          v-if="digest"
          class="metriks-weekly__content text-body-medium"
          v-html="digest.contentHtml"
        />
        <!-- eslint-enable vue/no-v-html -->
        <p v-else class="metriks-weekly__empty text-body-medium">
          {{ t('metriks.weekly.empty') }}
        </p>
      </v-card>
    </MetriksSourceFrame>
  </MetriksShell>
</template>

<style scoped lang="sass">
.metriks-weekly
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))
  color: rgb(var(--v-theme-text-primary))

.metriks-weekly__empty
  color: rgb(var(--v-theme-text-secondary))

.metriks-weekly__content
  overflow-wrap: break-word

  :deep(h1),
  :deep(h2),
  :deep(h3)
    color: rgb(var(--v-theme-text-primary))
    font-weight: 700
    line-height: 1.3
    margin: var(--space-24, 24px) 0 var(--space-8, 8px)

  :deep(h1)
    font-size: 1.375rem
    margin-top: 0

  :deep(h2)
    font-size: 1.125rem

  :deep(h3)
    font-size: 1rem

  :deep(p),
  :deep(ul),
  :deep(ol)
    margin-bottom: var(--space-12, 12px)

  :deep(ul),
  :deep(ol)
    padding-left: var(--space-20, 20px)

  :deep(a)
    color: rgb(var(--v-theme-text-link))

  :deep(code)
    background: rgb(var(--v-theme-surface-page))
    border-radius: 4px
    padding: 0 var(--space-4, 4px)

  // A table scrolls in its own box: the page never scrolls sideways at 390 px.
  :deep(table)
    display: block
    max-width: 100%
    overflow-x: auto
    border-collapse: collapse
    margin-bottom: var(--space-16, 16px)
    font-variant-numeric: tabular-nums

  :deep(th),
  :deep(td)
    padding: var(--space-4, 4px) var(--space-12, 12px)
    border-bottom: 1px solid rgb(var(--v-theme-border-subtle))
    text-align: left
    white-space: nowrap

  :deep(th)
    color: rgb(var(--v-theme-text-secondary))
    font-weight: 600
</style>
