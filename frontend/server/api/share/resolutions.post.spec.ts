import { FetchError } from 'ofetch'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const createResolutionMock = vi.hoisted(() => vi.fn())
const readBodyMock = vi.hoisted(() => vi.fn())

vi.mock('~~/shared/api-client/services/share-resolution.services', () => ({
  useShareResolutionService: () => ({
    createResolution: createResolutionMock,
  }),
}))

vi.mock('../../utils/cache-headers', () => ({
  setDomainLanguageCacheHeaders: vi.fn(),
}))

vi.mock('h3', async () => {
  const actual = await vi.importActual<typeof import('h3')>('h3')
  return {
    ...actual,
    defineEventHandler: (fn: unknown) => fn,
    readBody: readBodyMock,
  }
})

describe('POST /api/share/resolutions', () => {
  beforeEach(() => vi.clearAllMocks())

  it('relays a backend 400 without exposing the internal backend URL', async () => {
    readBodyMock.mockResolvedValue({ url: 'pas-une-url' })
    const backendError = new FetchError(
      '[POST] "http://localhost:8086/share/resolutions?domainLanguage=fr": 400 '
    )
    Object.assign(backendError, {
      response: new Response(null, { status: 400, statusText: 'Bad Request' }),
    })
    createResolutionMock.mockRejectedValue(backendError)
    vi.spyOn(console, 'error').mockImplementation(() => {})

    const handler = (await import('./resolutions.post')).default
    const event = { node: { req: { headers: { host: 'nudger.fr' } } } }

    const error = await handler(event as never).catch((e: unknown) => e)

    expect(error).toMatchObject({ statusCode: 400 })
    const publicBody = JSON.stringify(
      (error as { toJSON: () => unknown }).toJSON()
    )
    expect(publicBody).not.toContain('localhost')
    expect(publicBody).not.toContain(':8086')
    expect(publicBody).not.toContain('http://')
  })
})
