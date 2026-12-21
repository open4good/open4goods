<script setup lang="ts">
/**
 * Loading and failure states of a /metriks sub-page (GOU-4577): a spinner while its source is read, « Indisponible »
 * with the name of the source when the route fails (upstream down, key missing), never an empty or zero page.
 * Without a source name (`/live`, read by `MetriksShell`), the error is the common load error.
 */
import type { AsyncDataRequestStatus } from '#app'

defineProps<{
  /** Status of the read: `idle` until admin access is known and the page is mounted. */
  status: AsyncDataRequestStatus
  /** Name of the source, as written to the reader (« Search Console », « front-api (Google CSS) »). */
  sourceName?: string
}>()

const emit = defineEmits<{ retry: [] }>()

const { t } = useI18n()
</script>

<template>
  <div
    v-if="status === 'pending' || status === 'idle'"
    class="metriks-source-frame__loading"
  >
    <v-progress-circular
      indeterminate
      size="40"
      color="primary"
      :aria-label="t('metriks.loading')"
    />
  </div>

  <v-alert
    v-else-if="status === 'error'"
    color="state-error-bg"
    variant="flat"
    class="mb-4"
    :data-testid="
      sourceName ? 'metriks-source-unavailable' : 'metriks-load-error'
    "
  >
    {{
      sourceName
        ? t('metriks.sourceUnavailable', { source: sourceName })
        : t('metriks.loadError')
    }}
    <template #append>
      <v-btn variant="text" @click="emit('retry')">{{
        t('metriks.retry')
      }}</v-btn>
    </template>
  </v-alert>

  <slot v-else />
</template>

<style scoped lang="sass">
.metriks-source-frame__loading
  display: flex
  justify-content: center
  padding: var(--space-48, 48px) 0
</style>
