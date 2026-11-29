import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

import {
  isPollingStatus,
  pollIntervalFor,
  useQuestionTracking,
} from './useQuestionTracking'

describe('question tracking polling', () => {
  it('polls while the system works, stops when the visitor acts or the status is final', () => {
    for (const status of [
      'submitted',
      'grill_answered',
      'generating',
      'awaiting_review',
    ] as const) {
      expect(isPollingStatus(status)).toBe(true)
    }
    for (const status of [
      'grill_ready',
      'published',
      'rejected',
      'expired',
      'failed',
    ] as const) {
      expect(isPollingStatus(status)).toBe(false)
    }
  })

  it('polls the grill fast and the human review slowly', () => {
    expect(pollIntervalFor('submitted')).toBeLessThan(
      pollIntervalFor('awaiting_review')
    )
  })
})

describe('useQuestionTracking (timers)', () => {
  const fetchMock = vi.fn()

  const setup = async () => {
    let api!: ReturnType<typeof useQuestionTracking>
    await mountSuspended(
      defineComponent({
        setup() {
          api = useQuestionTracking('tok')
          return () => h('div')
        },
      })
    )
    return api
  }

  const setHidden = (hidden: boolean) => {
    Object.defineProperty(document, 'hidden', {
      configurable: true,
      get: () => hidden,
    })
    document.dispatchEvent(new Event('visibilitychange'))
  }

  beforeEach(() => {
    vi.useFakeTimers()
    fetchMock.mockReset()
    vi.stubGlobal('$fetch', fetchMock)
  })
  afterEach(() => {
    setHidden(false)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('stops polling on a failed status and exposes it', async () => {
    fetchMock.mockResolvedValue({ status: 'failed' })
    const api = await setup()
    await api.start()
    expect(api.failure.value).toBe('failed')
    await vi.advanceTimersByTimeAsync(600000)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    api.stop()
  })

  it('gives up after 5 initial errors, then retry restarts', async () => {
    fetchMock.mockRejectedValue({ statusCode: 502 })
    const api = await setup()
    await api.start()
    await vi.advanceTimersByTimeAsync(600000)
    expect(fetchMock).toHaveBeenCalledTimes(5)
    expect(api.failure.value).toBe('unavailable')
    expect(api.tracking.value).toBeNull()

    fetchMock.mockResolvedValue({ status: 'generating' })
    await api.retry()
    expect(fetchMock).toHaveBeenCalledTimes(6)
    expect(api.failure.value).toBeNull()
    api.stop()
  })

  it('reports an unknown token on 404 without polling again', async () => {
    fetchMock.mockRejectedValue({ statusCode: 404 })
    const api = await setup()
    await api.start()
    await vi.advanceTimersByTimeAsync(600000)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(api.failure.value).toBe('unknown')
  })

  it('waits at least 10 s between polls when queued', async () => {
    fetchMock.mockResolvedValue({ status: 'submitted', queued: true })
    const api = await setup()
    await api.start()
    await vi.advanceTimersByTimeAsync(9000)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1500)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    api.stop()
  })

  it('honours Retry-After of a 429', async () => {
    fetchMock.mockRejectedValueOnce({
      statusCode: 429,
      response: { headers: new Headers({ 'retry-after': '30' }) },
    })
    fetchMock.mockResolvedValue({ status: 'submitted' })
    const api = await setup()
    await api.start()
    await vi.advanceTimersByTimeAsync(29000)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1500)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    api.stop()
  })

  it('does not poll awaiting_review while the tab is hidden, resumes on return', async () => {
    fetchMock.mockResolvedValue({ status: 'awaiting_review' })
    const api = await setup()
    await api.start()
    setHidden(true)
    await vi.advanceTimersByTimeAsync(1800000)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    setHidden(false)
    await vi.advanceTimersByTimeAsync(0)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    api.stop()
  })
})
