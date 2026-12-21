<script setup lang="ts">
/**
 * Common frame of the /metriks pages (GOU-4575, maquette of GOU-4553): title, period selector
 * (Hier | 7 jours | 28 jours, kept in `?periode=`), the dates of the period and of its comparison, the age of
 * the live figures, then the tabs. Pages that read `/live` render their content in the default slot once the live
 * figures are loaded (loader and error with retry through `MetriksSourceFrame`); a sub-page that reads another
 * source passes no `status` and handles its own state. A visitor without admin access gets the login prompt instead.
 */
import type { AsyncDataRequestStatus } from '#app'
import type { MetriksLiveResponse } from '~~/shared/types/metriks-live'
import {
  METRIKS_PERIODS,
  METRIKS_PERIOD_QUERY,
  periodSpans,
  type MetriksPeriod,
} from '~/utils/_metriks-overview'
import { formatDay, minutesSince } from '~/utils/_metriks-format'
import {
  useMetriksAccess,
  useMetriksPeriod,
} from '~/composables/useMetriksLive'

const props = withDefaults(
  defineProps<{
    /** Live response, for the dates and the age of the figures; `null` while it loads, absent on a sub-page that does not read `/live`. */
    live?: MetriksLiveResponse | null
    /** Status of the `useMetriksLive` fetch; absent on a sub-page that does not read `/live`, whose slot renders at once. */
    status?: AsyncDataRequestStatus
    /** Hidden on the sub-pages whose figures have their own window (Search Console, Google CSS, …). */
    periodSelector?: boolean
  }>(),
  { live: null, status: undefined, periodSelector: true }
)

const emit = defineEmits<{ retry: [] }>()

const { t, locale } = useI18n()
const isAdmin = useMetriksAccess()
const { period, setPeriod } = useMetriksPeriod()

/** State of `/live` for the frame (GOU-4576): loading until read, a read without a response is an error. */
const liveStatus = computed<AsyncDataRequestStatus | null>(() => {
  const { status, live } = props
  if (!status) return null
  if (status === 'pending' || (status === 'idle' && !live)) return 'pending'
  return status === 'error' || !live ? 'error' : 'success'
})

const TABS = [
  { key: 'overview', path: '/metriks' },
  { key: 'revenue', path: '/metriks/revenus' },
  { key: 'traffic', path: '/metriks/trafic' },
  { key: 'searchConsole', path: '/metriks/search-console' },
  { key: 'googleCss', path: '/metriks/google-css' },
  { key: 'catalog', path: '/metriks/catalogue' },
  { key: 'technical', path: '/metriks/technique' },
  { key: 'weekly', path: '/metriks/rapports-hebdo' },
] as const

const tabs = computed(() =>
  TABS.map(tab => ({
    key: tab.key,
    label: t(`metriks.tabs.${tab.key}`),
    to: { path: tab.path, query: { [METRIKS_PERIOD_QUERY]: period.value } },
  }))
)

const selectedPeriod = computed<MetriksPeriod>({
  get: () => period.value,
  set: value => {
    if (value) void setPeriod(value)
  },
})

const rangeLine = computed(() => {
  if (!props.live) return null
  const { current, previous } = periodSpans(props.live.lastDay, period.value)
  const day = (value: string) => formatDay(value, locale.value)
  return t(`metriks.range.${period.value}`, {
    day: day(current.end),
    previousDay: day(previous.end),
    start: day(current.start),
    end: day(current.end),
    previousStart: day(previous.start),
    previousEnd: day(previous.end),
  })
})

// The figures are fetched by the browser: `now` only runs client-side, refreshed every minute.
const now = useNow({ interval: 60_000 })
const updatedLine = computed(() => {
  if (!props.live?.generatedAt) return null
  const minutes = minutesSince(props.live.generatedAt, now.value.getTime())
  return minutes < 1
    ? t('metriks.updatedNow')
    : t('metriks.updated', { minutes })
})
</script>

<template>
  <v-container class="metriks-shell page-column pa-4 pa-md-6">
    <v-empty-state
      v-if="!isAdmin"
      icon="mdi-lock"
      :headline="t('metriks.accessDenied')"
      :title="t('metriks.pageSubtitle')"
    >
      <template #actions>
        <v-btn color="primary" to="/auth/login">{{
          t('metriks.loginCta')
        }}</v-btn>
      </template>
    </v-empty-state>

    <template v-else>
      <header class="metriks-shell__header">
        <div>
          <h1 class="metriks-shell__title text-headline-small">
            {{ t('metriks.pageTitle') }}
          </h1>
          <p class="metriks-shell__subtitle text-body-medium">
            {{ t('metriks.pageSubtitle') }}
          </p>
        </div>
        <div v-if="periodSelector" class="metriks-shell__period">
          <v-btn-toggle
            v-model="selectedPeriod"
            mandatory
            density="compact"
            rounded="lg"
            color="action-bg"
            class="metriks-shell__toggle"
            :aria-label="t('metriks.periodLabel')"
            data-testid="metriks-period"
          >
            <v-btn
              v-for="value in METRIKS_PERIODS"
              :key="value"
              :value="value"
              class="metriks-shell__toggle-btn"
            >
              {{ t(`metriks.periods.${value}`) }}
            </v-btn>
          </v-btn-toggle>
          <p
            v-if="rangeLine"
            class="metriks-shell__dates text-body-small"
            data-testid="metriks-range"
          >
            {{ rangeLine }}
          </p>
          <p
            v-if="updatedLine"
            class="metriks-shell__updated text-body-small"
            data-testid="metriks-updated"
          >
            {{ updatedLine }}
          </p>
        </div>
      </header>

      <v-tabs
        class="metriks-shell__tabs"
        density="compact"
        show-arrows
        :aria-label="t('metriks.tabs.label')"
      >
        <v-tab
          v-for="tab in tabs"
          :key="tab.key"
          :to="tab.to"
          class="metriks-shell__tab"
        >
          {{ tab.label }}
        </v-tab>
      </v-tabs>

      <slot v-if="!liveStatus" />
      <MetriksSourceFrame v-else :status="liveStatus" @retry="emit('retry')">
        <slot />
      </MetriksSourceFrame>
    </template>
  </v-container>
</template>

<style scoped lang="sass">
.metriks-shell__header
  display: flex
  flex-wrap: wrap
  align-items: flex-start
  justify-content: space-between
  gap: var(--space-16, 16px)
  margin-bottom: var(--space-16, 16px)

.metriks-shell__title
  color: rgb(var(--v-theme-text-primary))
  font-weight: 700

.metriks-shell__subtitle
  color: rgb(var(--v-theme-text-secondary))
  margin-top: var(--space-4, 4px)

.metriks-shell__period
  display: flex
  flex-direction: column
  align-items: flex-end
  gap: var(--space-4, 4px)
  max-width: 100%

.metriks-shell__toggle
  border: 1px solid rgb(var(--v-theme-border-subtle))
  background: rgb(var(--v-theme-surface-card))

// A filled button reads `text.on-action` on `action.bg` (DA v1).
.metriks-shell__toggle-btn.v-btn--active
  color: rgb(var(--v-theme-text-on-action)) !important

.metriks-shell__dates,
.metriks-shell__updated
  color: rgb(var(--v-theme-text-secondary))
  text-align: right

.metriks-shell__updated
  color: rgb(var(--v-theme-text-tertiary))

.metriks-shell__tabs
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle))
  margin-bottom: var(--space-16, 16px)

.metriks-shell__tab
  color: rgb(var(--v-theme-text-secondary))
  text-transform: none
  letter-spacing: normal

@media (max-width: 599px)
  .metriks-shell__period
    align-items: flex-start

  .metriks-shell__dates,
  .metriks-shell__updated
    text-align: left
</style>
