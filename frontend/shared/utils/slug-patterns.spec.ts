import { describe, expect, it } from 'vitest'

import { CATEGORY_SLUG_PATTERN, decodePath } from './slug-patterns'

describe('slug patterns', () => {
  it.each(['televiseurs', 'lave-linge', 'kühlschränke', 'spülmaschinen'])(
    'accepts the category slug %s',
    slug => {
      expect(CATEGORY_SLUG_PATTERN.test(slug)).toBe(true)
    }
  )

  it.each(['', 'Kühlschränke', 'tv-', '-tv', 'tv4', 'a b', 'k%C3%BChl'])(
    'refuses %j',
    slug => {
      expect(CATEGORY_SLUG_PATTERN.test(slug)).toBe(false)
    }
  )

  it('decodes a path, and keeps it when it is malformed', () => {
    expect(decodePath('/k%C3%BChlschr%C3%A4nke')).toBe('/kühlschränke')
    expect(decodePath('/%E0%A4%A')).toBe('/%E0%A4%A')
  })
})
