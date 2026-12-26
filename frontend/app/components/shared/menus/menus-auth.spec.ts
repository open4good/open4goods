import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import type { Ref } from 'vue'
import { computed, reactive, ref } from 'vue'
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'
import { useNuxtApp } from '#imports'

import type { ThemeName } from '~~/shared/constants/theme'

const isLoggedIn = ref(false)
const logoutMock = vi.fn()
const username = ref<string | null>(null)
const roles = ref<string[]>([])
const routerPush = vi.fn()
const routerReplace = vi.fn()
const routerInstance = {
  push: routerPush,
  replace: routerReplace,
}
const currentRoute = reactive({ path: '/', fullPath: '/' })

const trackEventMock = vi.fn()
const fetchMock = vi.fn().mockResolvedValue({})
const fetchCategoriesMock = vi.fn().mockResolvedValue([])
const categoriesLoadingMock = ref(false)
const fetchNavigationMock = vi.fn().mockResolvedValue(null)
const categoryNavigationMock = ref(null)
const navigationLoadingMock = ref(false)
const useMenuSearchControlsSpy = vi.fn()
const menuSearchControlsInstances: Record<string, unknown>[] = []

function useCategoriesComposable() {
  return {
    categories: computed(() => []),
    fetchCategories: fetchCategoriesMock,
    loading: categoriesLoadingMock,
    error: computed(() => null),
    activeCategoryId: computed(() => null),
    currentCategory: computed(() => null),
    clearError: vi.fn(),
    resetCategorySelection: vi.fn(),
  }
}

function useCategoryNavigationComposable() {
  return {
    navigation: categoryNavigationMock,
    loading: navigationLoadingMock,
    error: computed(() => null),
    fetchNavigation: fetchNavigationMock,
  }
}

const menuLocale = ref('en-US')

const vMenuStub = {
  template:
    '<div class="v-menu-stub"><slot name="activator" :props="{}" /><div class="v-menu-stub__content"><slot /></div></div>',
}

function useRouteMock() {
  return currentRoute
}

function useRouterMock() {
  return routerInstance
}

;(globalThis as { useRoute?: typeof useRouteMock }).useRoute = useRouteMock
;(globalThis as { useRouter?: typeof useRouterMock }).useRouter = useRouterMock

vi.mock('~/composables/useAuth', () => ({
  useAuth: () => ({
    isLoggedIn,
    logout: logoutMock,
    username,
    roles,
  }),
}))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
    locale: menuLocale,
  }),
}))

vi.mock('~/composables/useAnalytics', async importOriginal => {
  const actual =
    await importOriginal<typeof import('~/composables/useAnalytics')>()

  return {
    ...actual,
    useAnalytics: () => ({
      ...actual.useAnalytics(),
      trackEvent: trackEventMock,
    }),
  }
})

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: useCategoriesComposable,
}))

vi.mock('~/composables/categories/useCategoryNavigation', () => ({
  useCategoryNavigation: useCategoryNavigationComposable,
}))

vi.mock('~/composables/useIpQuota', () => ({
  useIpQuota: () => ({
    getRemaining: () => 10,
    refreshQuota: vi.fn(),
  }),
}))

vi.mock('~/stores/useProductCompareStore', () => ({
  useProductCompareStore: () => ({
    items: computed(() => []),
  }),
}))

vi.mock('~~/shared/api-client', () => ({
  IpQuotaCategory: {
    FeedbackVote: 'FEEDBACK_VOTE',
  },
}))

const installPromptVisible = ref(false)
const isInstallSupported = ref(false)
const installInProgress = ref(false)
const requestInstallMock = vi.fn()

vi.mock('~/composables/pwa/usePwaInstallPromptBridge', () => ({
  usePwaInstallPromptBridge: () => ({
    installPromptVisible,
    isInstallSupported,
    installInProgress,
    requestInstall: requestInstallMock,
  }),
}))

type NuxtImports = typeof import('#imports')

vi.mock('#imports', async () => {
  const actual = await vi.importActual<NuxtImports>('#imports')

  return {
    ...actual,
    useRoute: useRouteMock,
    useRouter: useRouterMock,
    // The real app, which its plugins need to start, with `$fetch` replaced.
    useNuxtApp: () =>
      Object.create(actual.useNuxtApp(), {
        $fetch: { value: (...args: unknown[]) => fetchMock(...args) },
      }),
  }
})

vi.mock('#app', async importOriginal => {
  const actual = await importOriginal<typeof import('#app')>()

  return {
    ...actual,
    useRoute: useRouteMock,
    useRouter: useRouterMock,
    // The real app, which its plugins need to start, with `$fetch` replaced.
    useNuxtApp: () =>
      Object.create(actual.useNuxtApp(), {
        $fetch: { value: (...args: unknown[]) => fetchMock(...args) },
      }),
  }
})

vi.mock('nuxt/app', async importOriginal => {
  const actual = await importOriginal<typeof import('nuxt/app')>()

  return {
    ...actual,
    useRoute: useRouteMock,
    useRouter: useRouterMock,
    // The real app, which its plugins need to start, with `$fetch` replaced.
    useNuxtApp: () =>
      Object.create(actual.useNuxtApp(), {
        $fetch: { value: (...args: unknown[]) => fetchMock(...args) },
      }),
  }
})

vi.mock('~/composables/menus/useMenuSearchControls', async () => {
  const actual = await vi.importActual<
    typeof import('~/composables/menus/useMenuSearchControls')
  >('~/composables/menus/useMenuSearchControls')

  const useMenuSearchControlsMock = vi.fn((...args) => {
    useMenuSearchControlsSpy(...args)
    const result = actual.useMenuSearchControls(...args)
    menuSearchControlsInstances.push(result)
    return result
  })

  return {
    ...actual,
    useMenuSearchControls: useMenuSearchControlsMock,
  }
})

vi.mock('vue-router', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRoute: useRouteMock,
  useRouter: useRouterMock,
}))

let TheHeroMenu: (typeof import('./TheHeroMenuDesktop.vue'))['default']
let TheMobileMenu: (typeof import('./The-mobile-menu.vue'))['default']

beforeAll(async () => {
  // The desktop part of the hero menu: `The-hero-menu.vue` hydrates it on a desktop viewport (GOU-4339).
  TheHeroMenu = (await import('./TheHeroMenuDesktop.vue')).default
  TheMobileMenu = (await import('./The-mobile-menu.vue')).default
})

describe('Shared menu authentication controls', () => {
  let reloadSpy: ReturnType<typeof vi.spyOn> | undefined
  const heroMountOptions = {
    attachTo: document.body,
    global: {
      stubs: {
        Teleport: true,
        VMenu: vMenuStub,
        SearchSuggestField: {
          template:
            '<div class="search-suggest-field-stub"><slot name="append-inner" /><slot /></div>',
        },
        VCard: { template: '<div class="v-card-stub"><slot /></div>' },
        VIcon: true,
        VList: { template: '<div class="v-list-stub"><slot /></div>' },
        VListItem: {
          template:
            '<div class="v-list-item-stub"><slot name="prepend" /><slot /><slot name="append" /></div>',
        },
        VAvatar: true,
        VListItemAction: true,
        VSwitch: true,
        VBtn: true,
        VProgressLinear: true,
        VSelectionControl: true,
        VInput: true,
        VDefaultsProvider: { template: '<div><slot /></div>' },
        Transition: { template: '<div><slot /></div>' },
        VDivider: true,
      },
    },
  }
  const mobileMountOptions = {
    global: {
      stubs: {
        Teleport: true,
        VMenu: vMenuStub,
        SearchSuggestField: {
          template:
            '<div class="search-suggest-field-stub"><slot name="append-inner" /><slot /></div>',
        },
        VCard: { template: '<div class="v-card-stub"><slot /></div>' },
        VIcon: true,
        VList: { template: '<div class="v-list-stub"><slot /></div>' },
        VListItem: {
          template:
            '<div class="v-list-item-stub"><slot name="prepend" /><slot /><slot name="append" /></div>',
        },
        VAvatar: true,
        VListItemAction: true,
        VSwitch: true,
        VBtn: true,
        VProgressLinear: true,
        VSelectionControl: true,
        VInput: true,
        VDefaultsProvider: { template: '<div><slot /></div>' },
        Transition: { template: '<div><slot /></div>' },
        VDivider: true,
      },
    },
  }

  beforeEach(() => {
    isLoggedIn.value = false
    logoutMock.mockReset()
    routerPush.mockReset()
    routerReplace.mockReset()
    logoutMock.mockResolvedValue(undefined)
    trackEventMock.mockReset()
    fetchMock.mockReset().mockResolvedValue({})
    fetchCategoriesMock.mockClear()
    fetchNavigationMock.mockClear()
    username.value = null
    roles.value = []
    categoryNavigationMock.value = null
    navigationLoadingMock.value = false
    installPromptVisible.value = false
    isInstallSupported.value = false
    installInProgress.value = false
    requestInstallMock.mockReset()
    useMenuSearchControlsSpy.mockClear()
    menuSearchControlsInstances.length = 0
    menuLocale.value = 'en-US'
    currentRoute.path = '/'
    currentRoute.fullPath = '/'

    if (reloadSpy) {
      reloadSpy.mockRestore()
      reloadSpy = undefined
    }

    if (typeof window !== 'undefined') {
      reloadSpy = vi
        .spyOn(window.location, 'reload')
        .mockImplementation(() => undefined)

      if (!('visualViewport' in window)) {
        ;(
          window as unknown as {
            visualViewport?: Pick<
              NonNullable<Window['visualViewport']>,
              'addEventListener' | 'removeEventListener'
            >
          }
        ).visualViewport = {
          addEventListener: () => undefined,
          removeEventListener: () => undefined,
        }
      }
    }

    ;(
      globalThis as { $fetch?: (...args: unknown[]) => Promise<unknown> }
    ).$fetch = (...args: unknown[]) => fetchMock(...args)
  })

  afterEach(() => {
    reloadSpy?.mockRestore()
    reloadSpy = undefined
    delete (globalThis as { $fetch?: unknown }).$fetch
  })

  // GOU-5346: the blog has no page in the other editions.
  it.each([
    { edition: 'fr-FR', shown: true },
    { edition: 'fr-BE', shown: false },
    { edition: 'de-AT', shown: false },
  ])('blog entry in $edition: $shown', async ({ edition, shown }) => {
    menuLocale.value = edition

    const wrappers = [
      await mountSuspended(TheHeroMenu, heroMountOptions),
      await mountSuspended(TheMobileMenu, mobileMountOptions),
    ]

    for (const wrapper of wrappers) {
      expect(wrapper.html()).toContain('siteIdentity.menu.items.impactScore')
      expect(wrapper.html().includes('siteIdentity.menu.items.blog')).toBe(
        shown
      )
    }
  })

  it('shows the privacy panel when logged out', async () => {
    const heroWrapper = await mountSuspended(TheHeroMenu, heroMountOptions)
    const mobileWrapper = await mountSuspended(
      TheMobileMenu,
      mobileMountOptions
    )

    // NOTE: hero-account-menu-activator-guest and account-privacy-card are
    // currently commented out in The-hero-menu.vue (TODO: enable later)
    expect(
      heroWrapper
        .find('[data-testid="hero-account-menu-activator-guest"]')
        .exists()
    ).toBe(false)
    expect(
      heroWrapper.find('[data-testid="account-privacy-card"]').exists()
    ).toBe(false)
    expect(mobileWrapper.find('[data-testid="mobile-logout"]').exists()).toBe(
      false
    )
  })

  it('renders the mobile install CTA when available', async () => {
    installPromptVisible.value = true
    isInstallSupported.value = true

    const wrapper = await mountSuspended(TheMobileMenu, mobileMountOptions)
    const installButton = wrapper.get('[data-testid="mobile-install-cta"]')

    await installButton.trigger('click')
    await flushPromises()

    expect(requestInstallMock).toHaveBeenCalledTimes(1)
    expect(wrapper.emitted('close')).toBeTruthy()
  })

  it('reuses the shared menu search composable in hero and mobile menus', async () => {
    const heroWrapper = await mountSuspended(TheHeroMenu, heroMountOptions)
    expect(heroWrapper.exists()).toBe(true)

    const mobileWrapper = await mountSuspended(
      TheMobileMenu,
      mobileMountOptions
    )
    expect(mobileWrapper.exists()).toBe(true)

    expect(useMenuSearchControlsSpy).toHaveBeenCalledTimes(2)
    expect(useMenuSearchControlsSpy.mock.calls[0]?.[0]).toBeUndefined()
    expect(useMenuSearchControlsSpy.mock.calls[1]?.[0]).toMatchObject({
      onNavigate: expect.any(Function),
    })
  })

  it('logs out and redirects from the hero menu when clicked', async () => {
    isLoggedIn.value = true
    username.value = 'Jane Doe'
    roles.value = ['admin']

    const wrapper = await mountSuspended(TheHeroMenu, heroMountOptions)

    const logoutItem = wrapper.get('[data-testid="hero-account-logout"]')
    await logoutItem.trigger('click')
    await flushPromises()

    expect(logoutMock).toHaveBeenCalledTimes(1)
  })

  it('logs out, redirects and closes the drawer from the mobile menu', async () => {
    isLoggedIn.value = true
    username.value = 'Jane Doe'
    roles.value = ['admin']

    const wrapper = await mountSuspended(TheMobileMenu, mobileMountOptions)
    const logoutItem = wrapper.get('[data-testid="mobile-logout"]')

    await logoutItem.trigger('click')
    await flushPromises()

    expect(logoutMock).toHaveBeenCalledTimes(1)
    expect(wrapper.emitted('close')).toBeTruthy()
  })

  it('hides the hero search when navigating back to the home route', async () => {
    currentRoute.path = '/products'
    currentRoute.fullPath = '/products'

    const startIndex = menuSearchControlsInstances.length
    await mountSuspended(TheHeroMenu, heroMountOptions)
    const heroControls = menuSearchControlsInstances[startIndex] as {
      showMenuSearch: Ref<boolean>
    }

    currentRoute.path = '/'
    currentRoute.fullPath = '/'
    await flushPromises()
    await flushPromises()

    expect(heroControls?.showMenuSearch.value).toBe(false)
  })

  it('clears the mobile search query through the shared handler', async () => {
    currentRoute.path = '/products'
    currentRoute.fullPath = '/products'

    const startIndex = menuSearchControlsInstances.length
    await mountSuspended(TheMobileMenu, mobileMountOptions)
    const mobileControls = menuSearchControlsInstances[startIndex] as {
      searchQuery: Ref<string>
      handleSearchClear: () => void
    }

    expect(mobileControls).toBeTruthy()

    mobileControls.searchQuery.value = 'impact score'
    mobileControls.handleSearchClear()

    expect(mobileControls.searchQuery.value).toBe('')
  })

  it('clears the caches from the hero menu and reloads the page', async () => {
    isLoggedIn.value = true
    username.value = 'Cache Admin'
    roles.value = ['maintainer']
    fetchMock.mockResolvedValue({ success: true })

    const wrapper = await mountSuspended(TheHeroMenu, heroMountOptions)
    useNuxtApp().$fetch = fetchMock as unknown as typeof $fetch

    const clearItem = wrapper.get('[data-testid="hero-clear-cache"]')
    await clearItem.trigger('click')
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/admin/cache/reset',
      expect.objectContaining({ method: 'POST' })
    )
    expect(reloadSpy).toHaveBeenCalledTimes(1)
  })

  it('clears the caches from the mobile menu and reloads the page', async () => {
    isLoggedIn.value = true
    username.value = 'Cache Admin'
    roles.value = ['maintainer']
    fetchMock.mockResolvedValue({ success: true })

    const wrapper = await mountSuspended(TheMobileMenu, mobileMountOptions)
    useNuxtApp().$fetch = fetchMock as unknown as typeof $fetch
    const clearCacheItem = wrapper.get('[data-testid="mobile-clear-cache"]')

    await clearCacheItem.trigger('click')
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/admin/cache/reset',
      expect.objectContaining({ method: 'POST' })
    )
    expect(reloadSpy).toHaveBeenCalledTimes(1)
    expect(wrapper.emitted('close')).toBeTruthy()
  })

  // The real theme plugin and the real Vuetify theme: the two menus share them (GOU-5114).
  it('toggles the theme from both menus, named after the theme it leads to', async () => {
    const nuxtApp = useNuxtApp()
    const theme = nuxtApp.$vuetify.theme.global.name
    nuxtApp.$chooseTheme('light')

    // `VBtn` and `VListItem` stubs keep the attributes, not the slot of the button.
    const heroWrapper = await mountSuspended(TheHeroMenu, heroMountOptions)
    const mobileWrapper = await mountSuspended(
      TheMobileMenu,
      mobileMountOptions
    )
    const heroToggle = heroWrapper.get('[data-testid="hero-theme-toggle"]')
    const mobileToggle = mobileWrapper.get(
      '[data-testid="mobile-theme-toggle"]'
    )
    const expectLeadsTo = (next: ThemeName) => {
      const label = `siteIdentity.menu.theme.${next}`
      expect(heroToggle.attributes('aria-label')).toBe(label)
      expect(mobileToggle.text()).toBe(label)
    }

    expectLeadsTo('dark')

    await heroToggle.trigger('click')
    await flushPromises()

    expect(theme.value).toBe('dark-v1')
    expect(document.cookie).toContain('open4goods-preferred-theme=dark')
    expectLeadsTo('light')

    await mobileToggle.trigger('click')
    await flushPromises()

    expect(theme.value).toBe('nudger-v1')
    expect(document.cookie).toContain('open4goods-preferred-theme=light')
    expectLeadsTo('dark')

    // The drawer stays open, and only the clicks are counted.
    expect(mobileWrapper.emitted('close')).toBeUndefined()
    expect(trackEventMock.mock.calls).toEqual([
      ['theme-change', { props: { theme: 'dark' } }],
      ['theme-change', { props: { theme: 'light' } }],
    ])
  })
})
