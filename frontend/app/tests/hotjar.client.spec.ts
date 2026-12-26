import { useNuxtApp } from '#app'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  HOTJAR_RECORDING_COOKIE_NAME,
  HOTJAR_RECORDING_COOKIE_VALUE,
} from '~~/shared/utils/hotjar-recording'

type NavigationGuard = (to: {
  path: string
  fullPath: string
}) => boolean | undefined

const guards = vi.hoisted((): NavigationGuard[] => [])
mockNuxtImport('useRouter', original => () => ({
  ...original(),
  beforeEach: (guard: NavigationGuard) => guards.push(guard),
}))

// Mock useCookie
const useCookieMock = vi.hoisted(() => vi.fn())
// The real one while the app starts; each test resets it.
mockNuxtImport('useCookie', original =>
  useCookieMock.mockImplementation(original)
)

// Mock useRuntimeConfig
const runtimeConfigMock = vi.hoisted(() => ({
  value: {
    public: {
      hotjar: {
        enabled: false,
        mode: 'query',
        siteId: 0,
        snippetVersion: 6,
      },
    },
  },
}))
mockNuxtImport('useRuntimeConfig', original => () => {
  const config = original()
  return {
    ...config,
    public: { ...config.public, ...runtimeConfigMock.value.public },
  }
})

const isDoNotTrackEnabledMock = vi.hoisted(() => vi.fn())
const hotjarPlugin = vi.hoisted(() => ({ install: vi.fn() }))

vi.mock('vue-hotjar', () => ({
  default: hotjarPlugin,
}))

vi.mock('~/utils/do-not-track', () => ({
  isDoNotTrackEnabled: isDoNotTrackEnabledMock,
}))

describe('hotjar client plugin', () => {
  // The test app, with `vueApp.use` spied so Hotjar is never really loaded.
  const createNuxtApp = () => {
    const nuxtApp = useNuxtApp()
    vi.spyOn(nuxtApp.vueApp, 'use').mockReturnValue(nuxtApp.vueApp)
    return nuxtApp
  }

  const setRuntimeConfig = (config: typeof runtimeConfigMock.value) => {
    runtimeConfigMock.value = config
  }

  beforeEach(() => {
    vi.resetModules()
    vi.restoreAllMocks()
    guards.length = 0
    // Reset config to default disabled state
    runtimeConfigMock.value = {
      public: {
        hotjar: {
          enabled: false,
          mode: 'query',
          siteId: 0,
          snippetVersion: 6,
        },
      },
    }
    useCookieMock.mockReset()
    isDoNotTrackEnabledMock.mockReset()
    isDoNotTrackEnabledMock.mockReturnValue(false)
    window.history.replaceState(null, '', '/')
  })

  const alwaysConfig = {
    public: {
      hotjar: {
        enabled: true,
        mode: 'always',
        siteId: 123456,
        snippetVersion: 6,
      },
    },
  }

  it('never loads Hotjar on the tracking page of a question', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig(alwaysConfig)
    useCookieMock.mockReturnValue({ value: undefined })
    window.history.replaceState(null, '', '/questions/suivi/secret-token')

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    expect(nuxtApp.vueApp.use).not.toHaveBeenCalled()
    expect(guards).toHaveLength(0)
  })

  it('turns a client navigation to the tracking page into a full page load', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig(alwaysConfig)
    useCookieMock.mockReturnValue({ value: undefined })
    const assign = vi.fn()
    vi.spyOn(window, 'location', 'get').mockReturnValue({
      ...window.location,
      pathname: '/',
      assign,
    })

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    await vi.waitFor(() => expect(nuxtApp.vueApp.use).toHaveBeenCalled())
    const [guard] = guards
    // Hotjar keeps following the other pages.
    expect(guard?.({ path: '/produits', fullPath: '/produits?x=1' })).toBe(
      undefined
    )
    expect(assign).not.toHaveBeenCalled()
    // The tracking URL never enters the history Hotjar watches.
    expect(
      guard?.({
        path: '/questions/suivi/secret-token',
        fullPath: '/questions/suivi/secret-token',
      })
    ).toBe(false)
    expect(assign).toHaveBeenCalledWith('/questions/suivi/secret-token')
    vi.restoreAllMocks()
  })

  it('initializes Hotjar when mode is query and the cookie is present', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig({
      public: {
        hotjar: {
          enabled: true,
          mode: 'query',
          siteId: 123456,
          snippetVersion: 6,
        },
      },
    })
    useCookieMock.mockImplementation(name => {
      if (name === HOTJAR_RECORDING_COOKIE_NAME) {
        return { value: HOTJAR_RECORDING_COOKIE_VALUE }
      }
      return { value: undefined }
    })

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    await vi.waitFor(() =>
      expect(nuxtApp.vueApp.use).toHaveBeenCalledWith(hotjarPlugin, {
        id: '123456',
        isProduction: true,
        snippetVersion: 6,
      })
    )
  })

  it('initializes Hotjar when mode is always without a cookie', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig({
      public: {
        hotjar: {
          enabled: true,
          mode: 'always',
          siteId: 123456,
          snippetVersion: 6,
        },
      },
    })
    useCookieMock.mockReturnValue({ value: undefined })

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    await vi.waitFor(() =>
      expect(nuxtApp.vueApp.use).toHaveBeenCalledWith(hotjarPlugin, {
        id: '123456',
        isProduction: true,
        snippetVersion: 6,
      })
    )
  })

  it('skips Hotjar when mode is query and the cookie is missing', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig({
      public: {
        hotjar: {
          enabled: true,
          mode: 'query',
          siteId: 123456,
          snippetVersion: 6,
        },
      },
    })
    useCookieMock.mockReturnValue({ value: undefined })

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    // Registered just before the download of Hotjar: none, no download.
    expect(guards).toHaveLength(0)
    expect(nuxtApp.vueApp.use).not.toHaveBeenCalled()
  })

  it('skips Hotjar when mode is never', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig({
      public: {
        hotjar: {
          enabled: true,
          mode: 'never',
          siteId: 123456,
          snippetVersion: 6,
        },
      },
    })
    useCookieMock.mockReturnValue({ value: HOTJAR_RECORDING_COOKIE_VALUE })

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    // Registered just before the download of Hotjar: none, no download.
    expect(guards).toHaveLength(0)
    expect(nuxtApp.vueApp.use).not.toHaveBeenCalled()
  })

  it('skips Hotjar when Do Not Track is enabled', async () => {
    const nuxtApp = createNuxtApp()
    setRuntimeConfig({
      public: {
        hotjar: {
          enabled: true,
          mode: 'always',
          siteId: 123456,
          snippetVersion: 6,
        },
      },
    })
    useCookieMock.mockReturnValue({ value: HOTJAR_RECORDING_COOKIE_VALUE })
    isDoNotTrackEnabledMock.mockReturnValue(true)

    const plugin = (await import('../plugins/hotjar.client')).default

    plugin.setup?.(nuxtApp)

    // Registered just before the download of Hotjar: none, no download.
    expect(guards).toHaveLength(0)
    expect(nuxtApp.vueApp.use).not.toHaveBeenCalled()
  })
})
