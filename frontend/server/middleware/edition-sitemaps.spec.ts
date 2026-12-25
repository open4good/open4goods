import type { H3Event } from 'h3'
import { beforeEach, describe, expect, it } from 'vitest'

import {
  configureEditionHosts,
  configureEditionStatuses,
} from '~~/shared/utils/editions'
import middleware from './edition-sitemaps'

const run = (host: string, path: string) =>
  middleware({ path, node: { req: { headers: { host } } } } as H3Event)

describe('edition-sitemaps', () => {
  beforeEach(() => {
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT,nudger.be=fr-BE')
    configureEditionStatuses('de-AT=live,fr-BE=live')
  })

  it('serves to each host its own files', () => {
    for (const path of [
      '/sitemap_index.xml',
      '/sitemap/main-pages.xml',
      '/sitemap/fr/product-pages.xml',
      '/sitemap/product-pages.xml',
    ]) {
      expect(run('nudger.fr', path)).toBeUndefined()
    }
    expect(run('nudger.at', '/sitemap/de/product-pages.xml')).toBeUndefined()
    expect(() => run('nudger.at', '/sitemap/fr/product-pages.xml')).toThrow()
    expect(() => run('nudger.fr', '/sitemap/de/product-pages.xml')).toThrow()
  })

  it('does not share a file between two editions of a language', () => {
    expect(run('nudger.be', '/sitemap/fr-BE/product-pages.xml')).toBeUndefined()
    expect(() => run('nudger.be', '/sitemap/fr/product-pages.xml')).toThrow()
    expect(() => run('nudger.fr', '/sitemap/fr-BE/product-pages.xml')).toThrow()
  })

  it('serves none for a closed edition, and leaves the pages alone', () => {
    configureEditionStatuses('')

    for (const path of [
      '/sitemap_index.xml',
      '/sitemap.xml',
      '/sitemap/main-pages.xml',
      '/sitemap/de/product-pages.xml',
    ]) {
      expect(() => run('nudger.at', path)).toThrow()
      expect(run('nudger.at', '/kategorien')).toBeUndefined()
    }
    expect(run('nudger.fr', '/sitemap_index.xml')).toBeUndefined()
  })
})
