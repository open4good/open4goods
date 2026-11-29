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
  invalidJson: false,
}))

vi.stubGlobal('defineEventHandler', (fn: unknown) => fn)
vi.stubGlobal('readBody', async () => {
  if (state.invalidJson) {
    throw Object.assign(new Error('Invalid JSON body'), { statusCode: 400 })
  }
  return state.body
})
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
    state.invalidJson = false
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

  it.each([
    ['an empty object', {}],
    ['a null body', null],
    ['a null answer', { answers: [null] }],
    ['an answer without choices', { answers: [{ questionId: 'q1' }] }],
    ['a blank choice', { answers: [{ questionId: 'q1', choices: [' '] }] }],
    ['a numeric choice', { answers: [{ questionId: 'q1', choices: [3] }] }],
    ['a missing question id', { answers: [{ choices: ['Oui'] }] }],
    [
      'too many answers',
      {
        answers: Array.from({ length: 6 }, (_, i) => ({
          questionId: `q${i}`,
          choices: ['Oui'],
        })),
      },
    ],
  ])('answers 400 to a grill with %s', async (_label, body) => {
    const { default: handler } =
      (await import('./suivi/[token]/grill.post')) as { default: Handler }
    state.body = body
    await expect(handler({})).rejects.toMatchObject({
      statusCode: 400,
      statusMessage: expect.any(String),
    })
    expect(service.answerGrill).not.toHaveBeenCalled()
  })

  it('answers 400 to a grill whose body is not JSON', async () => {
    const { default: handler } =
      (await import('./suivi/[token]/grill.post')) as { default: Handler }
    state.invalidJson = true
    await expect(handler({})).rejects.toMatchObject({
      statusCode: 400,
      statusMessage: 'The request body is not valid JSON.',
    })
    expect(service.answerGrill).not.toHaveBeenCalled()
  })

  it('forwards well-formed grill answers', async () => {
    const { default: handler } =
      (await import('./suivi/[token]/grill.post')) as { default: Handler }
    service.answerGrill.mockResolvedValue({ status: 'QUEUED' })
    state.body = {
      answers: [{ questionId: 'q1', choices: ['Autre'], extra: true }],
    }
    await expect(handler({})).resolves.toEqual({ status: 'QUEUED' })
    expect(service.answerGrill).toHaveBeenCalledWith('tok', [
      { questionId: 'q1', choices: ['Autre'] },
    ])
  })

  it('returns no suggestion for an empty text', async () => {
    const { default: handler } = (await import('./similar.post')) as {
      default: Handler
    }
    state.body = { q: '  ' }
    await expect(handler({})).resolves.toEqual([])
    expect(service.similar).not.toHaveBeenCalled()
  })

  it('reads the suggestion text from the body, never from the query', async () => {
    const { default: handler } = (await import('./similar.post')) as {
      default: Handler
    }
    service.similar.mockResolvedValue([])
    state.query = { q: 'Quel lave-linge ?' }
    state.body = { q: ' Quel téléviseur ? ' }
    await expect(handler({})).resolves.toEqual([])
    expect(service.similar).toHaveBeenCalledWith('Quel téléviseur ?')
  })

  it('returns no suggestion for a body that is not JSON', async () => {
    const { default: handler } = (await import('./similar.post')) as {
      default: Handler
    }
    state.invalidJson = true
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
