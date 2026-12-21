import { createPinia, setActivePinia } from 'pinia'
import { afterAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '~/stores/useAuthStore'

interface MockCookie {
  value: string | null
}

let tokenCookie: MockCookie = { value: null }
let refreshCookie: MockCookie = { value: null }

vi.mock('~/utils/authCookies', () => ({
  useAuthCookies: () => ({ tokenCookie, refreshCookie }),
}))

const fetchMock = vi.fn()
vi.stubGlobal('$fetch', fetchMock)

describe('useAuthStore.logout', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    fetchMock.mockReset()
    fetchMock.mockResolvedValue(undefined)
    tokenCookie = { value: 'token' }
    refreshCookie = { value: 'refresh' }
  })

  it('clears authentication state and cookies after logout', async () => {
    const authStore = useAuthStore()
    authStore.$patch({
      isLoggedIn: true,
      roles: ['ROLE_USER'],
      username: 'john',
    })

    await authStore.logout()

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock).toHaveBeenCalledWith('/auth/logout', { method: 'POST' })
    expect(authStore.isLoggedIn).toBe(false)
    expect(authStore.roles).toEqual([])
    expect(authStore.username).toBeNull()
    expect(tokenCookie.value).toBeNull()
    expect(refreshCookie.value).toBeNull()
  })
})

afterAll(() => {
  vi.unstubAllGlobals()
})
