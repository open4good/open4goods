import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { nextTick } from 'vue'
import type { ShareResolutionResponseDto } from '~~/shared/api-client'
import { useShareResolution } from './useShareResolution'

describe('useShareResolution', () => {
  const originUrl = 'https://shop.example.com/p/1'

  const pendingSnapshot: ShareResolutionResponseDto = {
    token: 'token-123',
    status: 'PENDING',
    originUrl,
    startedAt: new Date(),
    resolvedAt: null,
    candidates: [],
    message: null,
  }

  const resolvedSnapshot: ShareResolutionResponseDto = {
    ...pendingSnapshot,
    status: 'RESOLVED',
    resolvedAt: new Date(),
    candidates: [
      {
        productId: '123',
        name: 'Test product',
        ecoScore: 3.5,
        confidence: 0.9,
      },
    ],
  }

  beforeEach(() => {
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.clearAllMocks()
    vi.useRealTimers()
  })

  it('polls until the resolution is resolved', async () => {
    const fetcher = vi
      .fn()
      .mockResolvedValueOnce(pendingSnapshot)
      .mockResolvedValueOnce(resolvedSnapshot)

    const { status, resolution, startResolution } = useShareResolution({
      fetcher,
      pollIntervalMs: 10,
      maxDurationMs: 200,
    })

    await startResolution({ url: originUrl })
    await nextTick()

    expect(status.value).toBe('PENDING')

    await vi.advanceTimersByTimeAsync(15)
    await nextTick()

    expect(status.value).toBe('RESOLVED')
    expect(resolution.value?.candidates).toHaveLength(1)
  })

  it('forces a timeout when the SLA budget is exceeded', async () => {
    const fetcher = vi.fn().mockResolvedValue(pendingSnapshot)

    const { status, startResolution } = useShareResolution({
      fetcher,
      pollIntervalMs: 5,
      maxDurationMs: 20,
    })

    await startResolution({ url: originUrl })
    await vi.advanceTimersByTimeAsync(25)
    await nextTick()

    expect(status.value).toBe('TIMEOUT')
  })
})
