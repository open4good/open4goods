import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'

import { useIsFrenchEdition } from './useIsFrenchEdition'

const requestHost = vi.hoisted(() => ({ value: 'nudger.fr' }))

mockNuxtImport(
  'useRequestURL',
  () => () => new URL(`https://${requestHost.value}/televiseurs/ecoscore`)
)
// No host is mapped to English since GOU-2696: the edition is simulated.
vi.mock('~~/shared/utils/domain-language', async importOriginal => {
  const original =
    await importOriginal<typeof import('~~/shared/utils/domain-language')>()
  return {
    ...original,
    getDomainLanguageFromHostname: (hostname: string | null) =>
      hostname === 'nudger.example-en'
        ? {
            ...original.getDomainLanguageFromHostname('nudger.fr'),
            domainLanguage: 'en',
          }
        : original.getDomainLanguageFromHostname(hostname),
  }
})

describe('useIsFrenchEdition', () => {
  it.each([
    ['nudger.fr', true],
    ['beta.nudger.fr', true],
    ['nudger.example-en', false],
  ])('on %s gives %s', (host, expected) => {
    requestHost.value = host

    expect(useIsFrenchEdition()).toBe(expected)
  })
})
