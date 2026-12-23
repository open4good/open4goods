import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { useBrandPagesEnabled } from './useBrandPagesEnabled'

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

describe('useBrandPagesEnabled', () => {
  afterEach(() => {
    useRuntimeConfig().public.brandPagesEnabled = false
  })

  it.each([
    ['nudger.fr', true, true],
    ['beta.nudger.fr', true, true],
    ['nudger.fr', false, false],
    ['nudger.example-en', true, false],
  ])('on %s with the flag %s gives %s', (host, flag, expected) => {
    requestHost.value = host
    useRuntimeConfig().public.brandPagesEnabled = flag

    expect(useBrandPagesEnabled()).toBe(expected)
  })
})
