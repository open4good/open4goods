import { describe, expect, it } from 'vitest'
import { isOrganizationAuthor } from './blog-author'

describe('isOrganizationAuthor', () => {
  it('recognises the team byline, whatever the apostrophe or case', () => {
    expect(isOrganizationAuthor("l'équipe Nudger")).toBe(true)
    expect(isOrganizationAuthor(' L’équipe Nudger ')).toBe(true)
  })

  it('treats a named byline or a missing one as not the team', () => {
    expect(isOrganizationAuthor('Thomas')).toBe(false)
    expect(isOrganizationAuthor('')).toBe(false)
    expect(isOrganizationAuthor(undefined)).toBe(false)
  })
})
