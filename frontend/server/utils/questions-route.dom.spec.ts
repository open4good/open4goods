import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { H3Event } from 'h3'

const useQuestionsServiceMock = vi.hoisted(() => vi.fn(() => ({})))
const state = vi.hoisted(() => ({ enabled: true }))

vi.mock('~~/shared/api-client/services/questions.services', () => ({
  useQuestionsService: useQuestionsServiceMock,
}))

vi.stubGlobal('setResponseHeader', vi.fn())
mockNuxtImport('useRuntimeConfig', () => () => ({
  public: { questionsEnabled: state.enabled },
}))

const eventWith = (headers: Record<string, string>) =>
  ({
    context: {},
    node: { req: { headers, socket: { remoteAddress: '127.0.0.1' } } },
  }) as unknown as H3Event

describe('useQuestionsRoute', () => {
  beforeEach(() => {
    useQuestionsServiceMock.mockClear()
    state.enabled = true
  })

  it('forwards the Cloudflare client IP, not the first X-Forwarded-For entry', async () => {
    const { useQuestionsRoute } = await import('./questions-route')

    useQuestionsRoute(
      eventWith({
        host: 'nudger.fr',
        'x-forwarded-for': '1.2.3.4, 9.9.9.9',
        'cf-connecting-ip': '5.6.7.8',
      })
    )

    // The backend applies its daily limit and the hCaptcha `remoteip` to this IP.
    expect(useQuestionsServiceMock).toHaveBeenCalledWith('fr-FR', '5.6.7.8')
  })

  it('answers 404 when the feature is off', async () => {
    const { useQuestionsRoute } = await import('./questions-route')
    state.enabled = false

    expect(() => useQuestionsRoute(eventWith({ host: 'nudger.fr' }))).toThrow(
      expect.objectContaining({ statusCode: 404 })
    )
    expect(useQuestionsServiceMock).not.toHaveBeenCalled()
  })
})
