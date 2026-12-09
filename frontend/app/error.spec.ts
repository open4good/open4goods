import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, onErrorCaptured } from 'vue'

import ErrorPage from './error.vue'

vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () => [
    { id: 'tv', title: 'Téléviseurs', href: '/televiseurs' },
  ],
}))

const { clearErrorMock } = vi.hoisted(() => ({ clearErrorMock: vi.fn() }))
mockNuxtImport('clearError', () => clearErrorMock)

const mountStubs = {
  PageLoadingOverlay: true,
  TheMainMenuContainer: true,
  TheMobileMenu: true,
  TheMainFooter: true,
  TheMainFooterContent: true,
  PwaOfflineNotice: true,
  PwaInstallPrompt: true,
}

const mountErrorPage = (statusCode: number) =>
  mountSuspended(ErrorPage, {
    props: { error: { statusCode, message: 'Boom' } as never },
    global: { stubs: mountStubs },
    attachTo: document.body,
  })

describe('error page with designV1Enabled (bandeau-en-tete.md, GOU-4007)', () => {
  afterEach(() => {
    useRuntimeConfig().public.designV1Enabled = false
  })

  it('renders a 500 in the white banner with the generic title and message', async () => {
    useRuntimeConfig().public.designV1Enabled = true
    const wrapper = await mountErrorPage(500)

    const banner = wrapper.get('[data-testid="page-banner"]')
    expect(banner.classes()).toContain('page-banner--plain')
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(banner.get('h1').text()).toBe('Nous corrigeons le problème')
    expect(banner.get('.page-banner__meta').text()).toBe(
      "Erreur 500 - quelque chose s'est mal passé de notre côté."
    )
    expect(banner.find('.page-banner__action').exists()).toBe(false)
    expect(wrapper.find('[data-testid="error-page-categories"]').exists()).toBe(
      false
    )
    expect(wrapper.find('.error-page__status-card').exists()).toBe(false)
    expect(wrapper.get('.error-page__debug-value').text()).toBe('Boom')
  })

  it('renders the current page when the v1 chunk fails to load', async () => {
    useRuntimeConfig().public.designV1Enabled = true
    vi.resetModules()
    vi.doMock('~/components/shared/error/ErrorPageV1.vue', () => {
      throw new Error('chunk load failed')
    })
    const { default: FreshErrorPage } = await import('./error.vue')
    // The parent stops the loader error, as the Nuxt app error handler does: mountSuspended rejects on it.
    const captured: unknown[] = []
    const Host = defineComponent({
      setup() {
        onErrorCaptured(error => {
          captured.push(error)
          return false
        })
        return () =>
          h(FreshErrorPage, {
            error: { statusCode: 500, message: 'Boom' } as never,
          })
      },
    })
    const wrapper = await mountSuspended(Host, {
      global: { stubs: mountStubs },
    })
    await flushPromises()

    expect(captured).toHaveLength(1)
    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.find('.error-page__status-card').exists()).toBe(true)
    vi.doUnmock('~/components/shared/error/ErrorPageV1.vue')
  })

  it('writes the green texts of a 404 in text roles, not in action.bg (GOU-4141)', async () => {
    useRuntimeConfig().public.designV1Enabled = true
    const wrapper = await mountErrorPage(404)

    expect(
      wrapper.get('.error-page__category-link[href="/televiseurs"]').text()
    ).toBe('Téléviseurs')
    const support = wrapper
      .findAll('.error-page__action')
      .find(button => button.text().includes('support'))
    expect(support?.classes()).toContain('text-action-secondary')
    expect(support?.classes()).not.toContain('text-primary')
  })

  it('keeps the current page when the flag is off', async () => {
    const wrapper = await mountErrorPage(500)

    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.find('.error-page__status-card').exists()).toBe(true)
  })
})

// The submit button sits in the append-inner slot of the real VField, whose click handler cancels
// a click whose target is not the focused element (GOU-4140): the tests click and press Enter.
describe.each([
  ['on', true],
  ['off', false],
])('404 search field with designV1Enabled %s (GOU-4140)', (_label, flag) => {
  afterEach(() => {
    useRuntimeConfig().public.designV1Enabled = false
    clearErrorMock.mockReset()
    document.body.innerHTML = ''
  })

  const mountWithQuery = async (query: string) => {
    useRuntimeConfig().public.designV1Enabled = flag
    const wrapper = await mountErrorPage(404)
    await flushPromises()
    const input = wrapper.get('[data-testid="error-page-search"] input')
    await input.setValue(query)
    return { wrapper, input }
  }

  it('searches the term on Enter in the field', async () => {
    const { input } = await mountWithQuery('four')
    ;(input.element as HTMLInputElement).focus()

    await input.trigger('keydown', { key: 'Enter' })
    await input.trigger('keyup', { key: 'Enter' })

    expect(clearErrorMock).toHaveBeenCalledTimes(1)
    expect(clearErrorMock).toHaveBeenCalledWith({
      redirect: '/rechercher?q=four',
    })
  })

  it('searches the term on a click on the submit button', async () => {
    const { wrapper, input } = await mountWithQuery('four')
    ;(input.element as HTMLInputElement).focus()

    const button = wrapper.get('button[aria-label="Lancer la recherche"]')
    expect(button.attributes('type')).toBe('submit')
    await button.trigger('click')

    expect(clearErrorMock).toHaveBeenCalledTimes(1)
    expect(clearErrorMock).toHaveBeenCalledWith({
      redirect: '/rechercher?q=four',
    })
  })

  it('opens the search page without a query when the term is blank', async () => {
    const { input } = await mountWithQuery('   ')

    await input.trigger('keydown', { key: 'Enter' })

    expect(clearErrorMock).toHaveBeenCalledWith({ redirect: '/rechercher' })
  })
})
