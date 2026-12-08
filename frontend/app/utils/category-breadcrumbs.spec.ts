import { describe, expect, it } from 'vitest'
import { buildCategoryBreadcrumbs } from './category-breadcrumbs'

describe('buildCategoryBreadcrumbs', () => {
  const category = {
    verticalHomeUrl: 'televiseurs',
    verticalHomeTitle: 'Téléviseurs',
  }

  it('starts with home and ends with the leaf label', () => {
    expect(
      buildCategoryBreadcrumbs({
        homeTitle: 'Accueil',
        category,
        leaf: { title: 'Impact Score' },
      })
    ).toEqual([
      { title: 'Accueil', link: '/' },
      { title: 'Téléviseurs', link: '/televiseurs' },
      { title: 'Impact Score' },
    ])
  })

  it('keeps home and vertical when there is no leaf', () => {
    expect(
      buildCategoryBreadcrumbs({ homeTitle: 'Accueil', category })
    ).toEqual([
      { title: 'Accueil', link: '/' },
      { title: 'Téléviseurs', link: '/televiseurs' },
    ])
  })

  it('skips the vertical without a home URL and a blank leaf', () => {
    expect(
      buildCategoryBreadcrumbs({
        homeTitle: 'Accueil',
        category: { verticalHomeTitle: 'Téléviseurs' },
        leaf: { title: '  ' },
      })
    ).toEqual([{ title: 'Accueil', link: '/' }])
  })
})
