import { describe, expect, it } from 'vitest'
import type { RouteRecordRaw } from 'vue-router'

import { filterRoutesByEdition } from './edition-routes'

const component = {}
const routes: RouteRecordRaw[] = [
  { name: 'search___fr-FR', path: '/rechercher', component },
  { name: 'search___de-AT', path: '/suche', component },
  { name: 'search___fr-BE', path: '/rechercher', component },
  {
    path: '/admin',
    component,
    children: [{ name: 'admin___de-AT', path: '', component }],
  },
  { name: 'component-test', path: '/__test', component },
]

describe('filterRoutesByEdition', () => {
  it('keeps the routes of the edition and those without locale', () => {
    const paths = (edition: 'fr-FR' | 'de-AT') =>
      filterRoutesByEdition(routes, edition).map(({ path }) => path)

    expect(paths('fr-FR')).toEqual(['/rechercher', '/__test'])
    expect(paths('de-AT')).toEqual(['/suche', '/admin', '/__test'])
  })

  it('tells apart two editions with the same path', () => {
    const names = (edition: 'fr-FR' | 'fr-BE') =>
      filterRoutesByEdition(routes, edition).map(({ name }) => name)

    expect(names('fr-FR')).toEqual(['search___fr-FR', 'component-test'])
    expect(names('fr-BE')).toEqual(['search___fr-BE', 'component-test'])
  })

  // The matcher of the server is kept by the identity of the array.
  it('returns the same table for the same edition', () => {
    expect(filterRoutesByEdition(routes, 'de-AT')).toBe(
      filterRoutesByEdition(routes, 'de-AT')
    )
  })
})
