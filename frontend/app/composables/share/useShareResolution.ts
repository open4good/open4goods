import { computed, onBeforeUnmount, ref } from 'vue'
import { useIntervalFn } from '@vueuse/core'
import type {
  ShareResolutionRequestDto,
  ShareResolutionResponseDto,
  ShareResolutionResponseDtoStatusEnum,
} from '~~/shared/api-client'
import type { DomainLanguage } from '~~/shared/utils/domain-language'

const DEFAULT_POLL_INTERVAL_MS = 700
const DEFAULT_MAX_DURATION_MS = 4000

type ShareResolutionPayload = ShareResolutionRequestDto & {
  domainLanguage?: DomainLanguage
}

type ShareResolutionFetcher = <T>(
  url: string,
  options?: Parameters<typeof $fetch<T>>[1]
) => Promise<T>

const errorToMessage = (error: unknown) =>
  error instanceof Error ? error.message : String(error)

type UseShareResolutionOptions = {
  pollIntervalMs?: number
  maxDurationMs?: number
  fetcher?: ShareResolutionFetcher
}

export const useShareResolution = (options: UseShareResolutionOptions = {}) => {
  const resolution = ref<ShareResolutionResponseDto | null>(null)
  const errorMessage = ref<string | null>(null)
  const isLoading = ref(false)
  const elapsedMs = ref(0)
  const token = ref<string | null>(null)
  let lastPayload: ShareResolutionPayload | null = null
  let startedAt: number | null = null

  // Global Nuxt $fetch: the csrf-fetch plugin replaces it so the POST carries
  // the x-csrf-token header (GOU-3398). Never import $fetch from 'ofetch'.
  const fetcher: ShareResolutionFetcher = options.fetcher ?? $fetch
  const pollIntervalMs = options.pollIntervalMs ?? DEFAULT_POLL_INTERVAL_MS
  const maxDurationMs = options.maxDurationMs ?? DEFAULT_MAX_DURATION_MS

  const {
    pause: pausePolling,
    resume: resumePolling,
    isActive,
  } = useIntervalFn(
    async () => {
      if (!token.value || !lastPayload) {
        pausePolling()
        return
      }

      if (startedAt) {
        elapsedMs.value = Date.now() - startedAt
      }

      if (elapsedMs.value >= maxDurationMs) {
        resolution.value = resolution.value
          ? {
              ...resolution.value,
              status: 'TIMEOUT',
              resolvedAt: new Date().toISOString(),
            }
          : null
        pausePolling()
        return
      }

      let response: ShareResolutionResponseDto
      try {
        response = await fetcher<ShareResolutionResponseDto>(
          `/api/share/resolutions/${encodeURIComponent(token.value)}`,
          {
            method: 'GET',
            query: { domainLanguage: lastPayload.domainLanguage },
          }
        )
      } catch (error) {
        errorMessage.value = errorToMessage(error)
        pausePolling()
        return
      }

      resolution.value = response

      if (response.status !== 'PENDING') {
        pausePolling()
      }
    },
    pollIntervalMs,
    { immediate: false }
  )

  const reset = () => {
    pausePolling()
    resolution.value = null
    errorMessage.value = null
    isLoading.value = false
    elapsedMs.value = 0
    token.value = null
    lastPayload = null
    startedAt = null
  }

  const startResolution = async (payload: ShareResolutionPayload) => {
    reset()
    lastPayload = payload
    isLoading.value = true

    try {
      const response = await fetcher<ShareResolutionResponseDto>(
        '/api/share/resolutions',
        {
          method: 'POST',
          body: payload,
        }
      )

      resolution.value = response
      token.value = response.token
      startedAt = Date.now()
      elapsedMs.value = 0

      if (response.status === 'PENDING') {
        resumePolling()
      }
    } catch (error) {
      errorMessage.value = errorToMessage(error)
      pausePolling()
    } finally {
      isLoading.value = false
    }
  }

  const status = computed<ShareResolutionResponseDtoStatusEnum | null>(
    () => resolution.value?.status ?? null
  )
  // A failed HTTP call (POST or polling GET) is an error state, whatever the
  // last snapshot said.
  const hasRequestError = computed(() => errorMessage.value !== null)
  const isPending = computed(
    () => status.value === 'PENDING' && !hasRequestError.value
  )
  const isResolved = computed(() => status.value === 'RESOLVED')
  const isTimeout = computed(() => status.value === 'TIMEOUT')
  const isErrored = computed(
    () => status.value === 'ERROR' || hasRequestError.value
  )

  onBeforeUnmount(() => pausePolling())

  return {
    resolution,
    status,
    isPending,
    isResolved,
    isTimeout,
    isErrored,
    isLoading,
    elapsedMs,
    errorMessage,
    startResolution,
    reset,
    isPolling: isActive,
  }
}
