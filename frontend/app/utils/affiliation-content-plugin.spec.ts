import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import plugin from '~/plugins/affiliation-content.client'

const state = ref<string | null>(null)
const { route } = vi.hoisted(() => ({
  route: { value: { path: '/' } },
}))
const hooks: Array<() => void> = []

vi.mock('#imports', () => ({
  defineNuxtPlugin: (p: unknown) => p,
}))
mockNuxtImport('useRouter', () => () => ({ currentRoute: route }))
vi.mock('~/composables/useAffiliationContentPath', () => ({
  useAffiliationContentPath: () => state,
}))

const navigate = (path: string) => {
  route.value = { path }
  hooks.forEach(h => h())
}

const setup = (plugin as unknown as { setup: (a: unknown) => void }).setup

describe('affiliation-content plugin (GOU-1829)', () => {
  beforeEach(() => {
    state.value = null
    hooks.length = 0
    route.value = { path: '/' }
  })

  it('keeps the last article through product pages, not the home page', () => {
    setup({
      isHydrating: false,
      hook: (_n: string, cb: () => void) => hooks.push(cb),
    })
    expect(state.value).toBeNull()

    navigate('/')
    expect(state.value).toBeNull()

    navigate('/fours/a')
    expect(state.value).toBeNull()

    navigate('/blog/mon-article')
    navigate('/fours/a')
    navigate('/fours/b')
    expect(state.value).toBe('/blog/mon-article')

    navigate('/guides')
    expect(state.value).toBe('/blog/mon-article')
    navigate('/guides/four')
    expect(state.value).toBe('/guides/four')
  })

  it('waits for the end of hydration on an article loaded by the server (GOU-3785)', () => {
    const resolved: Array<() => void> = []
    const nuxtApp = {
      isHydrating: true,
      hook: (_n: string, cb: () => void) => hooks.push(cb),
      hooks: {
        hookOnce: (name: string, cb: () => void) => {
          expect(name).toBe('app:suspense:resolve')
          resolved.push(cb)
        },
      },
    }
    route.value = { path: '/blog/mon-article' }
    setup(nuxtApp)

    // page:finish of the first page runs while hydrating: SSR links are kept.
    hooks.forEach(h => h())
    expect(state.value).toBeNull()

    nuxtApp.isHydrating = false
    resolved.forEach(cb => cb())
    expect(state.value).toBe('/blog/mon-article')
  })
})
