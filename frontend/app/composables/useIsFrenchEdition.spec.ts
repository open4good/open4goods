import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import { configureEditionHosts } from '~~/shared/utils/editions'

import { useIsFrenchEdition } from './useIsFrenchEdition'

const requestHost = vi.hoisted(() => ({ value: 'nudger.fr' }))

mockNuxtImport(
  'useRequestURL',
  () => () => new URL(`https://${requestHost.value}/televiseurs/ecoscore`)
)
describe('useIsFrenchEdition', () => {
  beforeAll(() => configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT'))

  it.each([
    ['nudger.fr', true],
    ['beta.nudger.fr', true],
    ['nudger.at', false],
  ])('on %s gives %s', (host, expected) => {
    requestHost.value = host

    expect(useIsFrenchEdition()).toBe(expected)
  })
})
