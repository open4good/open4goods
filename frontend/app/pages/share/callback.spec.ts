import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { createError, getHeader, readBody } from 'h3'
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { ShareResolutionResponseDto } from '~~/shared/api-client'
import { CSRF_COOKIE_NAME, CSRF_HEADER_NAME } from '~~/shared/utils/csrf'

import ShareCallbackPage from './callback.vue'

const SHARED_URL = 'https://www.darty.com/nav/achat/produit-test.html'

const resolvedSnapshot: ShareResolutionResponseDto = {
  token: 'token-123',
  status: 'RESOLVED',
  originUrl: SHARED_URL,
  startedAt: new Date().toISOString(),
  resolvedAt: new Date().toISOString(),
  extracted: null,
  candidates: [
    {
      productId: '123',
      name: 'Test product',
      image: null,
      ecoScore: 3.5,
      impactScore: null,
      bestPrice: null,
      confidence: 0.9,
    },
  ],
  message: null,
}

const mountCallback = async () => {
  const wrapper = await mountSuspended(ShareCallbackPage, {
    route: {
      path: '/share/callback',
      query: { url: SHARED_URL, title: 'Produit test' },
    },
  })
  await flushPromises()
  return wrapper
}

describe('/share/callback page', () => {
  afterEach(() => {
    document.cookie = `${CSRF_COOKIE_NAME}=; Path=/; Max-Age=0`
  })

  it('sends the CSRF header matching the cookie on the resolution POST', async () => {
    document.cookie = `${CSRF_COOKIE_NAME}=csrf-cookie-value; Path=/`
    const received: { header?: string; url?: string }[] = []
    registerEndpoint('/api/share/resolutions', {
      method: 'POST',
      handler: async event => {
        const body = await readBody<{ url?: string }>(event)
        received.push({
          header: getHeader(event, CSRF_HEADER_NAME),
          url: body?.url,
        })
        return resolvedSnapshot
      },
    })

    const wrapper = await mountCallback()

    expect(received).toEqual([{ header: 'csrf-cookie-value', url: SHARED_URL }])
    await vi.waitFor(() => expect(wrapper.text()).toContain('Test product'))
  })

  it('shows the failure state when the resolution POST is rejected', async () => {
    registerEndpoint('/api/share/resolutions', {
      method: 'POST',
      handler: () => {
        throw createError({
          statusCode: 403,
          statusMessage: 'Invalid CSRF token.',
        })
      },
    })

    const wrapper = await mountCallback()
    const { t } = useNuxtApp().$i18n

    expect(wrapper.text()).toContain(t('share.errors.title'))
    expect(wrapper.text()).toContain(t('share.errors.generic'))
    expect(wrapper.text()).not.toContain(t('share.empty'))
  })
})
