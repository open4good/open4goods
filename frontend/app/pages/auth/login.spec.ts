import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'

const runtimeConfigMock = vi.hoisted(() => ({
  public: { googleSsoEnabled: false },
}))

vi.mock('#app', async importOriginal => ({
  ...(await importOriginal<typeof import('#app')>()),
  useRuntimeConfig: () => runtimeConfigMock,
}))

vi.mock('#imports', async importOriginal => ({
  ...(await importOriginal<Record<string, unknown>>()),
  useRuntimeConfig: () => runtimeConfigMock,
}))

vi.mock('nuxt/app', async importOriginal => ({
  ...(await importOriginal<Record<string, unknown>>()),
  useRuntimeConfig: () => runtimeConfigMock,
}))
vi.mock('#app/nuxt', async importOriginal => {
  const actual = await importOriginal<typeof import('#app/nuxt')>()
  return {
    ...actual,
    // The app reads the rest of its config from it to start.
    useRuntimeConfig: () => {
      const config = actual.useRuntimeConfig()
      return {
        ...config,
        public: { ...config.public, ...runtimeConfigMock.public },
      }
    },
  }
})

describe('auth/login page', () => {
  it('hides the Google sign-in button when the flag is disabled', async () => {
    runtimeConfigMock.public.googleSsoEnabled = false
    const LoginPage = (await import('./login.vue')).default

    const wrapper = await mountSuspended(LoginPage)

    expect(wrapper.find('[data-testid="google-sign-in"]').exists()).toBe(false)
  })

  it('shows the Google sign-in button, linked to the server route, when the flag is enabled', async () => {
    runtimeConfigMock.public.googleSsoEnabled = true
    const LoginPage = (await import('./login.vue')).default

    const wrapper = await mountSuspended(LoginPage)

    const button = wrapper.find('[data-testid="google-sign-in"]')
    expect(button.exists()).toBe(true)
    expect(button.attributes('href')).toBe('/auth/google?redirect=%2F')
  })
})

// GOU-3580: the page had neither a heading nor a document title
describe('auth/login page structure', () => {
  it('has a level-one heading', async () => {
    runtimeConfigMock.public.googleSsoEnabled = true
    const LoginPage = (await import('./login.vue')).default

    const wrapper = await mountSuspended(LoginPage)

    expect(wrapper.find('h1').text()).toBe('Connexion')
  })

  it('sets the document title', async () => {
    const LoginPage = (await import('./login.vue')).default

    await mountSuspended(LoginPage)
    await new Promise(resolve => setTimeout(resolve, 0))

    expect(document.title).toBe('Connexion à Nudger')
  })
})
