import { describe, expect, it } from 'vitest'
import type { NuxtApp } from '#app'
import { getLazyHydrationCachedData } from './_lazy-hydration-cached-data'

const nuxtAppWith = (
  payloadData: Record<string, unknown>,
  staticData: Record<string, unknown> = {}
) =>
  ({
    isHydrating: false,
    payload: { data: payloadData },
    static: { data: staticData },
  }) as unknown as NuxtApp

describe('getLazyHydrationCachedData (GOU-3778)', () => {
  it('reuses the server payload on the first fetch, after the app hydration', () => {
    const nuxtApp = nuxtAppWith({ key: { products: [1] } })

    expect(
      getLazyHydrationCachedData('key', nuxtApp, { cause: 'initial' })
    ).toEqual({ products: [1] })
  })

  it('keeps a null server result instead of refetching', () => {
    const nuxtApp = nuxtAppWith({ key: null }, { key: 'static' })

    expect(
      getLazyHydrationCachedData('key', nuxtApp, { cause: 'initial' })
    ).toBeNull()
  })

  it('falls back to the static data, then to a fetch', () => {
    const nuxtApp = nuxtAppWith({}, { key: 'static' })

    expect(
      getLazyHydrationCachedData('key', nuxtApp, { cause: 'initial' })
    ).toBe('static')
    expect(
      getLazyHydrationCachedData('other', nuxtApp, { cause: 'initial' })
    ).toBeUndefined()
  })

  it('fetches again on an explicit refresh or a watched dependency', () => {
    const nuxtApp = nuxtAppWith({ key: 'server' })

    for (const cause of ['refresh:manual', 'refresh:hook', 'watch']) {
      expect(
        getLazyHydrationCachedData('key', nuxtApp, { cause })
      ).toBeUndefined()
    }
  })
})
