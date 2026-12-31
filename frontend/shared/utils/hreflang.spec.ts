import { beforeEach, describe, expect, it } from 'vitest'

import { configureEditionHosts, configureEditionStatuses } from './editions'
import {
  isRouteInEdition,
  resolveRouteRobots,
  resolveStaticPagePaths,
} from './edition-indexing'
import {
  buildHreflangLinks,
  resolveEcoscorePaths,
  toEditionPaths,
} from './hreflang'

const PATHS = { 'fr-FR': '/categories', 'de-AT': '/kategorien' }
const route = (name: string, path: string, options = {}) => ({
  name,
  path,
  params: {},
  query: {},
  ...options,
})

describe('hreflang', () => {
  beforeEach(() => {
    configureEditionHosts(
      'nudger.fr=fr-FR,beta.nudger.fr=fr-FR,nudger.at=de-AT'
    )
    configureEditionStatuses('de-AT=live')
  })

  it('links the editions of a page, and x-default to the French one', () => {
    const links = [
      ['fr-FR', 'https://nudger.fr/categories'],
      ['de-AT', 'https://nudger.at/kategorien'],
      ['x-default', 'https://nudger.fr/categories'],
    ].map(([hreflang, href]) => ({ rel: 'alternate', hreflang, href }))

    expect(buildHreflangLinks(PATHS, 'fr-FR')).toEqual(links)
    expect(buildHreflangLinks(PATHS, 'de-AT')).toEqual(links)
  })

  it('has no link for a page of one edition', () => {
    expect(buildHreflangLinks({ 'fr-FR': '/blog' }, 'fr-FR')).toEqual([])
    expect(buildHreflangLinks({ 'fr-FR': '/blog' }, 'de-AT')).toEqual([])
  })

  it('has no link to an edition that is closed, which is the default', () => {
    configureEditionStatuses('')

    expect(buildHreflangLinks(PATHS, 'fr-FR')).toEqual([])
    expect(buildHreflangLinks(PATHS, 'de-AT')).toEqual([])
  })

  it('has no link to an edition without host', () => {
    configureEditionHosts('nudger.fr=fr-FR')

    expect(buildHreflangLinks(PATHS, 'fr-FR')).toEqual([])
  })

  it('reads the paths of the alternates of front-api', () => {
    const alternates = {
      'fr-FR': 'https://nudger.fr/televiseurs',
      'de-AT': 'https://nudger.at/fernseher',
      'xx-XX': 'https://nudger.example/tv',
    }

    expect(toEditionPaths(alternates)).toEqual({
      'fr-FR': '/televiseurs',
      'de-AT': '/fernseher',
    })
    expect(resolveEcoscorePaths(alternates)).toEqual({
      'fr-FR': '/televiseurs/ecoscore',
      'de-AT': '/fernseher/umweltbewertung',
    })
    expect(toEditionPaths(undefined)).toEqual({})
  })
})

describe('indexing of a route in an edition', () => {
  beforeEach(() => configureEditionStatuses('de-AT=live'))

  it('gives the paths of a static page', () => {
    expect(
      resolveStaticPagePaths(route('categories___fr-FR', '/categories'))
    ).toEqual({ ...PATHS, 'fr-BE': '/categories' })
    expect(
      resolveStaticPagePaths(route('impact-score___de-AT', '/impact-score'))
    ).toEqual({
      'fr-FR': '/impact-score',
      'de-AT': '/impact-score',
      'fr-BE': '/impact-score',
    })
  })

  it('gives no path for a page with a parameter nor for a noindex page', () => {
    expect(
      resolveStaticPagePaths(
        route('gtin___fr-FR', '/123', { params: { gtin: '123' } })
      )
    ).toEqual({})
    expect(
      resolveStaticPagePaths(
        route('search___fr-FR', '/rechercher', { query: { q: 'tv' } })
      )
    ).toEqual({})
  })

  it('keeps the content of France in the fr-FR edition', () => {
    expect(resolveStaticPagePaths(route('blog___fr-FR', '/blog'))).toEqual({
      'fr-FR': '/blog',
    })
    expect(isRouteInEdition('blog', 'fr-FR')).toBe(true)
    expect(isRouteInEdition('blog', 'de-AT')).toBe(false)
    expect(isRouteInEdition('blog', 'fr-BE')).toBe(false)
    expect(isRouteInEdition('press', 'fr-FR')).toBe(true)
    expect(isRouteInEdition('press', 'de-AT')).toBe(false)
    expect(isRouteInEdition('press', 'fr-BE')).toBe(false)
    expect(isRouteInEdition('categories', 'fr-BE')).toBe(true)
  })

  it('makes a French page, then a whole closed edition, noindex', () => {
    const home = route('index___de-AT', '/')

    expect(resolveRouteRobots(route('blog___de-AT', '/blog'), 'de-AT')).toBe(
      'noindex, follow'
    )
    expect(resolveRouteRobots(home, 'de-AT')).toBeNull()

    configureEditionStatuses('de-AT=noindex')

    expect(resolveRouteRobots(home, 'de-AT')).toBe('noindex, follow')
    expect(resolveRouteRobots(home, 'fr-FR')).toBeNull()
  })
})
