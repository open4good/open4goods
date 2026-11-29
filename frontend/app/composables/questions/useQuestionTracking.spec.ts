import { describe, expect, it } from 'vitest'

import { isPollingStatus, pollIntervalFor } from './useQuestionTracking'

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
