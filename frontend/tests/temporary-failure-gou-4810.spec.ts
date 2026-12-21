import { describe, expect, it } from 'vitest'

// TEMPORARY (GOU-4810): deliberate failure of the `checks` job of frontend-pr.yml, removed by a later commit.
describe('deliberate failure of the checks job (GOU-4810)', () => {
  it('fails on purpose', () => {
    expect(1).toBe(2)
  })
})
