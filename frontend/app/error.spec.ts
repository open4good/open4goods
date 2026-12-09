import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'

import ErrorPage from './error.vue'

vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () => [
    { id: 'tv', title: 'Téléviseurs', href: '/televiseurs' },
  ],
}))

const mountErrorPage = (statusCode: number) =>
  mountSuspended(ErrorPage, {
    props: { error: { statusCode, message: 'Boom' } as never },
    global: {
      stubs: {
        PageLoadingOverlay: true,
        TheMainMenuContainer: true,
        TheMobileMenu: true,
        TheMainFooter: true,
        TheMainFooterContent: true,
        PwaOfflineNotice: true,
        PwaInstallPrompt: true,
      },
    },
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

  it('keeps the current page when the flag is off', async () => {
    const wrapper = await mountErrorPage(500)

    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.find('.error-page__status-card').exists()).toBe(true)
  })
})
