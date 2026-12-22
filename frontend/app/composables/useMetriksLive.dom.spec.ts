import { ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'

import { useMetriksAccess } from './useMetriksLive'

const auth = vi.hoisted(() => ({ isLoggedIn: true, roles: [] as string[] }))

vi.mock('~/composables/useAuth', () => ({
  useAuth: () => ({ isLoggedIn: ref(auth.isLoggedIn), roles: ref(auth.roles) }),
}))
vi.mock('#app/nuxt', async importOriginal => ({
  ...(await importOriginal<Record<string, unknown>>()),
  useRuntimeConfig: () => ({ public: { editRoles: ['ROLE_SITEEDITOR'] } }),
}))

describe('useMetriksAccess', () => {
  it.each([
    [true, ['ROLE_SITEEDITOR'], true],
    [true, ['ROLE_ADMIN_READ'], true],
    [true, ['ROLE_BETA_ACCESS'], false],
    [false, [], false],
  ])('logged in: %s, roles %j: %s', (isLoggedIn, roles, expected) => {
    Object.assign(auth, { isLoggedIn, roles })
    expect(useMetriksAccess().value).toBe(expected)
  })
})
