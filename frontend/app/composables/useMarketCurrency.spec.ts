import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import {
  configureEditionHosts,
  EDITIONS,
  getEditionCurrency,
  type Edition,
} from '~~/shared/utils/editions'

import { useMarketCurrency } from './useMarketCurrency'

const requestHost = vi.hoisted(() => ({ value: 'nudger.fr' }))

mockNuxtImport(
  'useRequestURL',
  () => () => new URL(`https://${requestHost.value}/televiseurs`)
)

describe('useMarketCurrency', () => {
  beforeAll(() => configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT'))

  it.each([
    ['nudger.fr', 'fr-FR'],
    ['nudger.at', 'de-AT'],
  ] as const)('on %s gives the currency of %s', (host, edition) => {
    requestHost.value = host

    expect(useMarketCurrency()).toBe(getEditionCurrency(edition))
  })

  it('has an ISO 4217 currency for every edition', () => {
    const known = Intl.supportedValuesOf('currency')

    for (const edition of Object.keys(EDITIONS) as Edition[]) {
      expect(known).toContain(getEditionCurrency(edition))
    }
  })
})
