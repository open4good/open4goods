import type { GrillAnswerDto, QuestionTrackingDto } from '~~/shared/api-client'

export type TrackingStatus = NonNullable<QuestionTrackingDto['status']>

/** Statuses after which nothing changes any more. */
const FINAL_STATUSES: readonly TrackingStatus[] = [
  'grill_ready',
  'published',
  'rejected',
  'expired',
  'failed',
]

/** Polling interval by status, in ms: the grill takes 20 to 60 s, the article minutes, the review hours. */
const POLL_INTERVAL_MS: Partial<Record<TrackingStatus, number>> = {
  submitted: 2000,
  grill_answered: 3000,
  generating: 4000,
  awaiting_review: 300000,
}
const DEFAULT_POLL_INTERVAL_MS = 3000
/** Backend queue: the grill then takes 20 to 60 s, so a 2 s poll is pointless. */
const QUEUED_INTERVAL_MS = 10000
const QUEUED_MAX_INTERVAL_MS = 30000
const ERROR_BACKOFF_BASE_MS = 2000
const ERROR_BACKOFF_MAX_MS = 60000
const RETRY_AFTER_MAX_MS = 120000
const MAX_CONSECUTIVE_ERRORS = 5

export type TrackingFailure = 'unknown' | 'unavailable' | 'answer' | 'failed'

/** Whether the visitor has to act, or the page has to keep polling. */
export const isPollingStatus = (status?: TrackingStatus) =>
  !!status && !FINAL_STATUSES.includes(status)

export const pollIntervalFor = (status?: TrackingStatus) =>
  (status && POLL_INTERVAL_MS[status]) || DEFAULT_POLL_INTERVAL_MS

/** `Retry-After` of an error response, in ms (seconds only), capped. */
const retryAfterOf = (error: unknown): number | undefined => {
  const candidate = error as {
    response?: { headers?: { get?: (name: string) => string | null } }
  }
  const seconds = Number(candidate?.response?.headers?.get?.('retry-after'))
  return Number.isFinite(seconds) && seconds > 0
    ? Math.min(seconds * 1000, RETRY_AFTER_MAX_MS)
    : undefined
}

const statusCodeOf = (error: unknown): number | undefined => {
  const candidate = error as {
    statusCode?: number
    status?: number
    response?: { status?: number }
  }
  return (
    candidate?.statusCode ?? candidate?.status ?? candidate?.response?.status
  )
}

/**
 * Follows a visitor question by its tracking token (GOU-2818). Polls the Nuxt
 * route, never the backend, and stops on a status that needs the visitor
 * (grill) or that is final. The token is never put in a URL other than the
 * tracking page itself.
 */
export const useQuestionTracking = (token: string) => {
  const { $fetch: csrfFetch } = useNuxtApp()
  const tracking = ref<QuestionTrackingDto | null>(null)
  const failure = ref<TrackingFailure | null>(null)
  const answering = ref(false)

  let timer: ReturnType<typeof setTimeout> | undefined
  let consecutiveErrors = 0
  let queuedPolls = 0
  let retryAfterMs: number | undefined
  let stopped = false
  let hiddenPause = false

  const path = `/api/questions/suivi/${encodeURIComponent(token)}`

  const clearTimer = () => {
    if (timer) {
      clearTimeout(timer)
      timer = undefined
    }
  }

  const nextDelay = () => {
    if (consecutiveErrors > 0) {
      const backoff = Math.min(
        ERROR_BACKOFF_BASE_MS * 2 ** (consecutiveErrors - 1),
        ERROR_BACKOFF_MAX_MS
      )
      return Math.max(backoff, retryAfterMs ?? 0)
    }
    const status = tracking.value?.status
    if (tracking.value?.queued && status !== 'awaiting_review') {
      return Math.min(
        QUEUED_INTERVAL_MS * 1.5 ** Math.max(queuedPolls - 1, 0),
        QUEUED_MAX_INTERVAL_MS
      )
    }
    return pollIntervalFor(status)
  }

  const schedule = () => {
    clearTimer()
    if (
      stopped ||
      failure.value === 'unknown' ||
      failure.value === 'unavailable'
    ) {
      return
    }
    // Before the first answer (tracking === null) a failed poll is retried too.
    if (tracking.value && !isPollingStatus(tracking.value.status)) {
      return
    }
    if (
      tracking.value?.status === 'awaiting_review' &&
      typeof document !== 'undefined' &&
      document.hidden
    ) {
      hiddenPause = true
      return
    }
    timer = setTimeout(refresh, nextDelay())
  }

  const refresh = async () => {
    clearTimer()
    try {
      const next = await $fetch<QuestionTrackingDto>(path)
      queuedPolls = next.queued ? queuedPolls + 1 : 0
      tracking.value = next
      consecutiveErrors = 0
      retryAfterMs = undefined
      failure.value = next.status === 'failed' ? 'failed' : null
    } catch (error) {
      if (statusCodeOf(error) === 404) {
        failure.value = 'unknown'
        return
      }
      consecutiveErrors += 1
      retryAfterMs =
        statusCodeOf(error) === 429 ? retryAfterOf(error) : undefined
      if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
        failure.value = 'unavailable'
        return
      }
    }
    schedule()
  }

  const onVisibilityChange = () => {
    if (document.hidden) {
      if (tracking.value?.status === 'awaiting_review') {
        clearTimer()
        hiddenPause = true
      }
    } else if (hiddenPause && !stopped) {
      hiddenPause = false
      void refresh()
    }
  }

  const answerGrill = async (answers: GrillAnswerDto[]) => {
    answering.value = true
    failure.value = null
    try {
      tracking.value = await csrfFetch<QuestionTrackingDto>(`${path}/grill`, {
        method: 'POST',
        body: { answers },
      })
      schedule()
      return true
    } catch {
      failure.value = 'answer'
      return false
    } finally {
      answering.value = false
    }
  }

  const start = () => {
    stopped = false
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', onVisibilityChange)
    }
    return refresh()
  }

  /** "Réessayer": clears the error state and polls again from a clean counter. */
  const retry = () => {
    consecutiveErrors = 0
    retryAfterMs = undefined
    failure.value = null
    return refresh()
  }

  const stop = () => {
    stopped = true
    clearTimer()
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }

  onBeforeUnmount(stop)

  return {
    tracking,
    failure,
    answering,
    start,
    stop,
    retry,
    answerGrill,
    refresh,
  }
}
