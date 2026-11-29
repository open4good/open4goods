import { describe, expect, it } from 'vitest'

import {
  resolveAlternativeGtins,
  resolveMasterCanonicalPath,
} from './product-canonical'

describe('resolveMasterCanonicalPath', () => {
  it('points a non master page to its master page', () => {
    expect(
      resolveMasterCanonicalPath({
        master: false,
        masterFullSlug: 'lave-vaisselles/8000000000001-valberg?x=1',
      })
    ).toBe('/lave-vaisselles/8000000000001-valberg')
  })

  it('keeps the own canonical of the master page and of a page without group', () => {
    expect(
      resolveMasterCanonicalPath({ master: true, masterFullSlug: '/a/b' })
    ).toBeUndefined()
    expect(resolveMasterCanonicalPath(null)).toBeUndefined()
    expect(resolveMasterCanonicalPath(undefined)).toBeUndefined()
    expect(
      resolveMasterCanonicalPath({ master: false, masterFullSlug: ' ' })
    ).toBeUndefined()
  })
})

describe('resolveAlternativeGtins', () => {
  it('lists the other GTINs on the master page only', () => {
    expect(
      resolveAlternativeGtins({
        master: true,
        alternativeGtins: ['3666749000000', ' ', '8806094000000'],
      })
    ).toEqual(['3666749000000', '8806094000000'])
    expect(
      resolveAlternativeGtins({
        master: false,
        alternativeGtins: ['3666749000000'],
      })
    ).toEqual([])
    expect(resolveAlternativeGtins(null)).toEqual([])
  })
})
