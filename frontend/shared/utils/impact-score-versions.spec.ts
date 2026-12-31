import { describe, expect, it } from 'vitest'
import {
  IMPACT_SCORE_VERSIONS,
  IMPACT_SCORE_VERSIONS_LAST_MODIFIED,
} from './impact-score-versions'

describe('IMPACT_SCORE_VERSIONS', () => {
  it('has unique ids and at least one change per entry', () => {
    const ids = IMPACT_SCORE_VERSIONS.map(entry => entry.id)
    expect(new Set(ids).size).toBe(ids.length)
    expect(IMPACT_SCORE_VERSIONS.every(entry => entry.changeCount > 0)).toBe(
      true
    )
  })

  it('has only the latest version in force (GOU-5807)', () => {
    expect(IMPACT_SCORE_VERSIONS.map(({ id, status }) => [id, status])).toEqual(
      [
        ['v2', 'current'],
        ['v1Fixes', 'past'],
        ['v1', 'past'],
      ]
    )
  })

  it('exposes the latest recorded date', () => {
    expect(IMPACT_SCORE_VERSIONS_LAST_MODIFIED).toBe('2026-11-16')
  })
})
