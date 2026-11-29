import { describe, expect, it } from 'vitest'

import { isContentDraftsFlagEnabled } from './content-drafts'

describe('isContentDraftsFlagEnabled', () => {
  it('is on for true and the string "true" only', () => {
    expect(isContentDraftsFlagEnabled(true)).toBe(true)
    expect(isContentDraftsFlagEnabled('true')).toBe(true)
    expect(isContentDraftsFlagEnabled(false)).toBe(false)
    expect(isContentDraftsFlagEnabled('false')).toBe(false)
    expect(isContentDraftsFlagEnabled('')).toBe(false)
    expect(isContentDraftsFlagEnabled(undefined)).toBe(false)
  })
})
