import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { useRuntimeConfig } from '#app'
import {
  HOTJAR_RECORDING_COOKIE_MAX_AGE,
  HOTJAR_RECORDING_COOKIE_NAME,
  HOTJAR_RECORDING_COOKIE_VALUE,
} from '~~/shared/utils/hotjar-recording'
import middleware from './record.global'

const { useCookieMock, navigateToMock } = vi.hoisted(() => ({
  useCookieMock: vi.fn(),
  navigateToMock: vi.fn(),
}))
// The real ones while the app starts; each test resets them.
mockNuxtImport('useCookie', original =>
  useCookieMock.mockImplementation(original)
)
mockNuxtImport('navigateTo', original =>
  navigateToMock.mockImplementation(original)
)

describe('record.global middleware', () => {
  const hotjarConfig = () => useRuntimeConfig().public.hotjar
  let initialMode: string
  let cookie: { value: string | undefined }

  const visit = async (url: string) => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/:path(.*)*', component: {} }],
    })
    await router.push(url)
    const to = router.currentRoute.value
    await middleware(to, to)
  }

  beforeEach(() => {
    initialMode = hotjarConfig().mode
    cookie = { value: undefined }
    useCookieMock.mockReset().mockReturnValue(cookie)
    navigateToMock.mockReset()
  })

  afterEach(() => {
    hotjarConfig().mode = initialMode
  })

  it('query mode: sets the cookie and redirects without the record parameter', async () => {
    hotjarConfig().mode = 'query'

    await visit('/search?q=test&record')

    expect(useCookieMock).toHaveBeenCalledWith(
      HOTJAR_RECORDING_COOKIE_NAME,
      expect.objectContaining({ maxAge: HOTJAR_RECORDING_COOKIE_MAX_AGE })
    )
    expect(cookie.value).toBe(HOTJAR_RECORDING_COOKIE_VALUE)
    expect(navigateToMock).toHaveBeenCalledWith(
      { path: '/search', query: { q: 'test' } },
      { redirectCode: 302 }
    )
  })

  it.each([
    { mode: 'query', url: '/' },
    { mode: 'never', url: '/?record' },
  ])('mode $mode on $url: no cookie, no redirect', async ({ mode, url }) => {
    hotjarConfig().mode = mode

    await visit(url)

    expect(useCookieMock).not.toHaveBeenCalled()
    expect(cookie.value).toBeUndefined()
    expect(navigateToMock).not.toHaveBeenCalled()
  })

  it('ships with Hotjar off (GOU-5124)', () => {
    expect(hotjarConfig().mode).toBe('never')
  })
})
