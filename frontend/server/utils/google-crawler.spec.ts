import { describe, expect, it, vi } from 'vitest'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'

import {
  DEFAULT_VERIFIED_CRAWLERS,
  matchVerifiedCrawler,
  resolveVerifiedCrawlers,
} from './google-crawler'

const runtimeConfig = vi.hoisted(() => ({
  current: {} as Record<string, unknown>,
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig.current)

describe('matchVerifiedCrawler', () => {
  it.each([
    [
      'Mozilla/5.0 (X11; Linux x86_64; Storebot-Google/1.0) AppleWebKit/537.36',
      'Storebot-Google',
    ],
    [
      'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)',
      'Googlebot',
    ],
    ['Googlebot-Image/1.0', undefined],
    ['Mozilla/5.0 (compatible; NotStorebot-Google/1.0)', undefined],
    ['Mozilla/5.0 (X11; Linux x86_64) Firefox/130.0', undefined],
  ])('%s -> %s', (userAgent, expected) => {
    expect(
      matchVerifiedCrawler(userAgent, ['Storebot-Google', 'Googlebot'])
    ).toBe(expected)
  })
})

describe('resolveVerifiedCrawlers', () => {
  it.each([
    [undefined, DEFAULT_VERIFIED_CRAWLERS],
    ['Storebot-Google', ['Storebot-Google']],
    [' Storebot-Google , Googlebot ', ['Storebot-Google', 'Googlebot']],
    ['', []],
    ['bad token!,Storebot-Google', ['Storebot-Google']],
  ])('%j -> %j', (value, expected) => {
    runtimeConfig.current = { affiliationVerifiedCrawlers: value }
    expect(resolveVerifiedCrawlers()).toEqual(expected)
  })
})
