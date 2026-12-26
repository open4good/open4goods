import { readFileSync } from 'node:fs'

import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  EDITIONS,
  applyEditionToI18nConfig,
  applyEditionToPlausibleConfig,
  buildI18nLocaleDomain,
  configureEditionHosts,
  configureEditionStatuses,
  getEditionFromHostname,
  getEditionManifestPath,
  getEditionOrigin,
  isEditionLive,
  parseEditionHosts,
  resolveEdition,
  type Edition,
} from './editions'
import { resolveLocalizedRoutePath } from './localized-routes'

const HOSTS =
  'nudger.fr=fr-FR, beta.nudger.fr=fr-FR, NUDGER.at=de-AT, localhost=fr-FR'

describe('editions', () => {
  beforeEach(() => configureEditionHosts(HOSTS))

  it.each([
    ['nudger.fr', 'fr-FR'],
    ['beta.nudger.fr:443', 'fr-FR'],
    ['Nudger.AT', 'de-AT'],
    [['nudger.at, proxy.local'], 'de-AT'],
  ])('serves the host %j as %s', (host, edition) => {
    expect(resolveEdition(host)).toMatchObject({ edition, matched: true })
  })

  it.each([null, undefined, '', 'nudger.com', 'constructor'])(
    'serves the unknown host %j as fr-FR',
    host => {
      expect(getEditionFromHostname(host ?? null)).toMatchObject({
        edition: 'fr-FR',
        matched: false,
      })
    }
  )

  it('closes every edition but fr-FR without a setting', () => {
    configureEditionStatuses('')
    expect(isEditionLive('fr-FR')).toBe(true)
    expect(isEditionLive('de-AT')).toBe(false)

    configureEditionStatuses('de-AT=live, fr-FR=noindex')
    expect(isEditionLive('fr-FR')).toBe(false)
    expect(isEditionLive('de-AT')).toBe(true)
  })

  it.each(['de-AT', 'de-AT=open', 'de=live', 'de-AT=live=1'])(
    'refuses the edition status "%s"',
    pair => {
      expect(() => configureEditionStatuses(pair)).toThrow(
        'Invalid edition status'
      )
    }
  )

  it('logs an unknown host once', () => {
    const logger = { warn: vi.fn() }

    resolveEdition('other.example', { logger, logPrefix: '[i18n]' })
    resolveEdition('other.example', { logger })

    expect(logger.warn).toHaveBeenCalledOnce()
    expect(logger.warn).toHaveBeenCalledWith(
      '[i18n] Unknown hostname "other.example" received. Served as fr-FR.'
    )
  })

  it.each([
    'nudger.at',
    'nudger.at=de',
    '=de-AT',
    'nudger.at=toString',
    'a=fr-FR=b',
  ])('refuses the pair %j', pair => {
    expect(() => parseEditionHosts(pair)).toThrow('Invalid edition host')
  })

  it('gives the origin of the main domain of an edition', () => {
    expect(getEditionOrigin('fr-FR')).toBe('https://nudger.fr')
    expect(getEditionOrigin('de-AT')).toBe('https://nudger.at')

    configureEditionHosts('nudger.fr=fr-FR')
    expect(getEditionOrigin('de-AT')).toBeNull()
    // Two editions of a language have their own domains: fr-BE never falls back to nudger.fr.
    expect(getEditionOrigin('fr-BE')).toBeNull()
  })

  it('gives each locale of the build a domain that serves no visitor', () => {
    expect(buildI18nLocaleDomain('de-AT')).toEqual({
      domain: 'de-at.edition.invalid',
      domains: ['de-at.edition.invalid'],
      defaultForDomains: ['de-at.edition.invalid'],
    })
  })

  it('makes the i18n module serve the edition of the request', () => {
    const config = { defaultLocale: 'fr-FR', domainLocales: {} }

    applyEditionToI18nConfig(config, 'de-AT')

    expect(config).toEqual({
      defaultLocale: 'de-AT',
      domainLocales: {
        'fr-FR': { domain: 'nudger.fr' },
        'de-AT': { domain: 'nudger.at' },
      },
    })
  })

  it('counts another edition under its main domain, and leaves the default one as configured', () => {
    const domainOf = (edition: 'fr-FR' | 'de-AT') => {
      const config = { domain: 'beta.nudger.fr' }
      applyEditionToPlausibleConfig(config, edition)
      return config.domain
    }

    expect(domainOf('fr-FR')).toBe('beta.nudger.fr')
    expect(domainOf('de-AT')).toBe('nudger.at')
  })

  it.each(
    (Object.keys(EDITIONS) as Edition[]).filter(edition => edition !== 'fr-FR')
  )(
    'has a PWA manifest for %s, in its language only and on its own pages',
    edition => {
      const path = `../../app/public${getEditionManifestPath(edition)}`
      const manifest = JSON.parse(
        readFileSync(new URL(path, import.meta.url), 'utf8')
      )

      expect(manifest.lang).toBe(edition)
      expect(manifest.translations).toBeUndefined()
      expect(manifest.shortcuts[0].url.split('?')[0]).toBe(
        resolveLocalizedRoutePath('search', edition)
      )
    }
  )
})
