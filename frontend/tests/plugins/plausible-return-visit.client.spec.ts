import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useRuntimeConfig } from '#imports'
import guardPlugin from '~/plugins/plausible-guard.client'
import plugin from '~/plugins/plausible-return-visit.client'
import { RETURN_VISIT_STORAGE_KEY } from '~/utils/return-visit'
import { configureEditionHosts } from '~~/shared/utils/editions'

type Setup = { setup: () => void }

const EVENT_URL = 'https://plausible.nudger.fr/api/event'

const pageviewBody = () =>
  JSON.stringify({ n: 'pageview', u: window.location.href, d: 'nudger.fr' })

/** Runs the guard then the return-visit plugin, in their Nuxt order, and sends a pageview. */
const setupPlugins = () => {
  ;(guardPlugin as unknown as Setup).setup()
  ;(plugin as unknown as Setup).setup()
}

const sendPageview = async () => {
  await window.fetch(EVENT_URL, { method: 'POST', body: pageviewBody() })
}

describe('plausible-return-visit plugin', () => {
  let nativeFetch: ReturnType<typeof vi.fn>
  const originalFetch = window.fetch

  const sentProps = (call = 0) =>
    JSON.parse((nativeFetch.mock.calls[call]![1] as RequestInit).body as string)
      .p

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 10, 30, 10, 0, 0))
    useRuntimeConfig().public.plausible = { enabled: true }
    vi.stubGlobal('navigator', { userAgent: 'Mozilla/5.0 Firefox/130.0' })
    window.history.pushState({}, '', '/blog')
    window.localStorage.clear()
    nativeFetch = vi.fn().mockResolvedValue(new Response(null))
    window.fetch = nativeFetch as unknown as typeof window.fetch
  })

  afterEach(() => {
    vi.restoreAllMocks()
    window.fetch = originalFetch
    window.localStorage.clear()
    vi.useRealTimers()
    vi.unstubAllGlobals()
    configureEditionHosts(useRuntimeConfig().public.editionHosts)
  })

  it('sends oui for a visit 5 days ago and stores today', async () => {
    window.localStorage.setItem(RETURN_VISIT_STORAGE_KEY, '2026-11-25')
    setupPlugins()
    await sendPageview()
    expect(sentProps()).toEqual({ retour_28j: 'oui' })
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBe(
      '2026-11-30'
    )
  })

  it('sends non without a stored date, then nothing on the second pageview', async () => {
    setupPlugins()
    await sendPageview()
    await sendPageview()
    expect(sentProps(0)).toEqual({ retour_28j: 'non' })
    expect(sentProps(1)).toBeUndefined()
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBe(
      '2026-11-30'
    )
  })

  it('neither reads nor writes the date on de-AT, and still sends the pageview (GOU-5304)', async () => {
    configureEditionHosts(`${window.location.hostname}=de-AT`)
    window.localStorage.setItem(RETURN_VISIT_STORAGE_KEY, '2026-11-25')
    const getItem = vi.spyOn(Storage.prototype, 'getItem')
    const setItem = vi.spyOn(Storage.prototype, 'setItem')
    setupPlugins()
    await sendPageview()
    expect(getItem).not.toHaveBeenCalled()
    expect(setItem).not.toHaveBeenCalled()

    // The guard did not turn Plausible off: the pageview leaves as the tracker wrote it.
    expect(useRuntimeConfig().public.plausible.enabled).toBe(true)
    expect(nativeFetch).toHaveBeenCalledExactlyOnceWith(EVENT_URL, {
      method: 'POST',
      body: pageviewBody(),
    })
    getItem.mockRestore()
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBe(
      '2026-11-25'
    )
  })

  it.each(['fr-FR', 'fr-BE'])('keeps the date on %s', async edition => {
    configureEditionHosts(`${window.location.hostname}=${edition}`)
    window.localStorage.setItem(RETURN_VISIT_STORAGE_KEY, '2026-11-25')
    setupPlugins()
    await sendPageview()
    expect(sentProps()).toEqual({ retour_28j: 'oui' })
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBe(
      '2026-11-30'
    )
  })

  it('passes other requests through untouched', async () => {
    setupPlugins()
    await window.fetch('/api/products', { method: 'POST', body: '{}' })
    expect(nativeFetch).toHaveBeenCalledWith('/api/products', {
      method: 'POST',
      body: '{}',
    })
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBeNull()
  })

  it('neither reads nor writes the date when Do Not Track is on', async () => {
    vi.stubGlobal('navigator', {
      userAgent: 'Mozilla/5.0 Firefox/130.0',
      doNotTrack: '1',
    })
    const getItem = vi.spyOn(Storage.prototype, 'getItem')
    setupPlugins()
    expect(useRuntimeConfig().public.plausible.enabled).toBe(false)
    await sendPageview()
    expect(getItem).not.toHaveBeenCalled()
    expect(sentProps()).toBeUndefined()
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBeNull()
  })

  it('neither reads nor writes the date on /contrib/ pages', async () => {
    window.history.pushState({}, '', '/contrib/abc')
    setupPlugins()
    await sendPageview()
    expect(sentProps()).toBeUndefined()
    expect(window.localStorage.getItem(RETURN_VISIT_STORAGE_KEY)).toBeNull()
  })

  it.each([
    [
      'quota',
      () => ({
        getItem: () => null,
        setItem: () => {
          throw new DOMException('quota', 'QuotaExceededError')
        },
      }),
    ],
    [
      'access denied',
      () => {
        throw new DOMException('denied', 'SecurityError')
      },
    ],
  ])(
    'sends the pageview without property when localStorage fails (%s)',
    async (_, localStorageGetter) => {
      vi.spyOn(window, 'localStorage', 'get').mockImplementation(
        localStorageGetter as () => Storage
      )
      setupPlugins()
      await expect(sendPageview()).resolves.toBeUndefined()
      expect(nativeFetch).toHaveBeenCalledTimes(1)
      expect(sentProps()).toBeUndefined()
    }
  )
})
