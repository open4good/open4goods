import { useNuxtApp } from '#app'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi, afterEach } from 'vitest'

// Mock defineNuxtPlugin to just return the setup function
mockNuxtImport('defineNuxtPlugin', () => (plugin: unknown) => plugin)

const unregister = (hook: { mock: { results: { value: unknown }[] } }) => {
  for (const { value } of hook.mock.results) {
    if (typeof value === 'function') {
      value()
    }
  }
}

describe('error-handler plugin', () => {
  const consoleGroupMock = vi
    .spyOn(console, 'group')
    .mockImplementation(() => {})
  const consoleErrorMock = vi
    .spyOn(console, 'error')
    .mockImplementation(() => {})
  const consoleGroupEndMock = vi
    .spyOn(console, 'groupEnd')
    .mockImplementation(() => {})

  // The plugin registers its hooks on the test app; they are removed after
  // each test so that the next one only sees its own.
  const registerPlugin = async () => {
    const nuxtApp = useNuxtApp()
    const hook = vi.spyOn(nuxtApp, 'hook')
    const plugin = (await import('../plugins/error-handler')).default
    plugin(nuxtApp)
    return { nuxtApp, hook }
  }

  afterEach(() => {
    vi.clearAllMocks()
  })

  it('registers vue:error and app:error hooks', async () => {
    const { hook } = await registerPlugin()

    expect(hook).toHaveBeenCalledWith('vue:error', expect.any(Function))
    expect(hook).toHaveBeenCalledWith('app:error', expect.any(Function))
    unregister(hook)
  })

  it('logs error to console when vue:error hook is triggered', async () => {
    const { nuxtApp, hook } = await registerPlugin()

    const error = new Error('Test Vue Error')
    const instance = null
    const info = 'render function'

    await nuxtApp.callHook('vue:error', error, instance, info)
    unregister(hook)

    expect(consoleGroupMock).toHaveBeenCalledWith('Global Vue Error Handler')
    expect(consoleErrorMock).toHaveBeenCalledWith('Error:', error)
    expect(consoleErrorMock).toHaveBeenCalledWith(
      'Component Instance:',
      instance
    )
    expect(consoleErrorMock).toHaveBeenCalledWith('Info:', info)
    expect(consoleGroupEndMock).toHaveBeenCalled()
  })

  it('logs error to console when app:error hook is triggered', async () => {
    const { nuxtApp, hook } = await registerPlugin()

    const error = new Error('Test App Error')

    await nuxtApp.callHook('app:error', error)
    unregister(hook)

    expect(consoleGroupMock).toHaveBeenCalledWith(
      'Global Nuxt App Error Handler'
    )
    expect(consoleErrorMock).toHaveBeenCalledWith('Error:', error)
    expect(consoleGroupEndMock).toHaveBeenCalled()
  })
})
