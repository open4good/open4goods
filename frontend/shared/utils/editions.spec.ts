import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  buildI18nLocaleDomains,
  configureEditionHosts,
  getEditionFromHostname,
  getEditionOrigin,
  parseEditionHosts,
  resolveEdition,
} from './editions'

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
  })

  it('builds the domains of the i18n locales', () => {
    expect(buildI18nLocaleDomains(HOSTS)).toEqual({
      'fr-FR': {
        domain: 'nudger.fr',
        domains: ['beta.nudger.fr', 'localhost'],
      },
      'de-AT': { domain: 'nudger.at' },
    })
  })
})
