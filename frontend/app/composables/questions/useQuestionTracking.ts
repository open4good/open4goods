import type { GrillAnswerDto, QuestionTrackingDto } from '~~/shared/api-client'

export type TrackingStatus = NonNullable<QuestionTrackingDto['status']>

/** Statuses after which nothing changes any more. */
const FINAL_STATUSES: readonly TrackingStatus[] = [
  'grill_ready',
  'published',
  'rejected',
  'expired',
]

/** Polling interval by status, in ms: the grill takes 20 to 60 s, the article minutes, the review hours. */
const POLL_INTERVAL_MS: Partial<Record<TrackingStatus, number>> = {
  submitted: 2000,
  grill_answered: 3000,
  generating: 4000,
  awaiting_review: 30000,
}
const DEFAULT_POLL_INTERVAL_MS = 3000
const MAX_CONSECUTIVE_ERRORS = 5

export type TrackingFailure = 'unknown' | 'unavailable' | 'answer'

/** Whether the visitor has to act, or the page has to keep polling. */
export const isPollingStatus = (status?: TrackingStatus) =>
  !!status && !FINAL_STATUSES.includes(status)

export const pollIntervalFor = (status?: TrackingStatus) =>
  (status && POLL_INTERVAL_MS[status]) || DEFAULT_POLL_INTERVAL_MS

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
  let stopped = false

  const path = `/api/questions/suivi/${encodeURIComponent(token)}`

  const schedule = () => {
    if (stopped || !isPollingStatus(tracking.value?.status)) {
      return
    }
    timer = setTimeout(refresh, pollIntervalFor(tracking.value?.status))
  }

  const refresh = async () => {
    try {
      tracking.value = await $fetch<QuestionTrackingDto>(path)
      consecutiveErrors = 0
      failure.value = null
    } catch (error) {
      if (statusCodeOf(error) === 404) {
        failure.value = 'unknown'
        return
      }
      consecutiveErrors += 1
      if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
        failure.value = 'unavailable'
        return
      }
    }
    schedule()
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
    return refresh()
  }

  const stop = () => {
    stopped = true
    if (timer) {
      clearTimeout(timer)
    }
  }

  onBeforeUnmount(stop)

  return { tracking, failure, answering, start, stop, answerGrill, refresh }
}
