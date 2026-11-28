import { beforeEach, describe, expect, it, vi } from 'vitest'

const service = vi.hoisted(() => ({
  submit: vi.fn(),
  track: vi.fn(),
  answerGrill: vi.fn(),
  similar: vi.fn(),
}))
const state = vi.hoisted(() => ({
  body: {} as unknown,
  query: {} as unknown,
  enabled: true,
}))

vi.stubGlobal('defineEventHandler', (fn: unknown) => fn)
vi.stubGlobal('readBody', async () => state.body)
vi.stubGlobal('getQuery', () => state.query)
vi.stubGlobal('getRouterParam', () => 'tok')
vi.stubGlobal('createError', (input: object) =>
  Object.assign(new Error('http'), input)
)

vi.mock('../../utils/questions-route', () => ({
  useQuestionsRoute: () => {
    if (!state.enabled) {
      throw Object.assign(new Error('http'), { statusCode: 404 })
    }
    return { domainLanguage: 'fr', service }
  },
  toQuestionsError: async (error: unknown) => error,
}))

type Handler = (event: object) => Promise<unknown>

describe('questions proxy routes', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    state.enabled = true
  })

  it('refuses a submission without captcha before calling the backend', async () => {
    const { default: handler } = (await import('./index.post')) as {
      default: Handler
    }
    state.body = { verticalId: 'tv', question: 'Quel téléviseur ?' }
    await expect(handler({})).rejects.toMatchObject({ statusCode: 400 })
    expect(service.submit).not.toHaveBeenCalled()
  })

  it('forwards a valid submission, empty email dropped', async () => {
    const { default: handler } = (await import('./index.post')) as {
      default: Handler
    }
    service.submit.mockResolvedValue({ trackingToken: 't' })
    state.body = {
      verticalId: 'tv',
      question: ' Quel téléviseur ? ',
      email: ' ',
      hCaptchaResponse: 'ok',
    }
    await expect(handler({})).resolves.toEqual({ trackingToken: 't' })
    expect(service.submit).toHaveBeenCalledWith({
      verticalId: 'tv',
      question: 'Quel téléviseur ?',
      email: undefined,
      hCaptchaResponse: 'ok',
    })
  })

  it('refuses a grill without answers', async () => {
    const { default: handler } =
      (await import('./suivi/[token]/grill.post')) as { default: Handler }
    state.body = { answers: [] }
    await expect(handler({})).rejects.toMatchObject({ statusCode: 400 })
  })

  it('returns no suggestion for an empty text', async () => {
    const { default: handler } = (await import('./similar.get')) as {
      default: Handler
    }
    state.query = { q: '  ' }
    await expect(handler({})).resolves.toEqual([])
    expect(service.similar).not.toHaveBeenCalled()
  })

  it('answers 404 when the feature is off', async () => {
    const { default: handler } = (await import('./suivi/[token].get')) as {
      default: Handler
    }
    state.enabled = false
    await expect(handler({})).rejects.toMatchObject({ statusCode: 404 })
  })
})
