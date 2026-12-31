import { beforeEach, describe, expect, it, vi } from 'vitest'

type CalculationHandler =
  (typeof import('./impact-score-calculation.get'))['default']

const getImpactScoreCalculationMock = vi.hoisted(() => vi.fn())
const useProductServiceMock = vi.hoisted(() =>
  vi.fn(() => ({ getImpactScoreCalculation: getImpactScoreCalculationMock }))
)
const resolveEditionMock = vi.hoisted(() =>
  vi.fn(() => ({ edition: 'fr-BE' as const }))
)
const extractBackendErrorDetailsMock = vi.hoisted(() => vi.fn())
const logBackendErrorMock = vi.hoisted(() => vi.fn())
const setEditionCacheHeadersMock = vi.hoisted(() => vi.fn())
const setResponseHeaderMock = vi.hoisted(() => vi.fn())

vi.mock('h3', () => ({
  defineEventHandler: (fn: CalculationHandler) => fn,
  getRouterParam: (event: { context?: { params?: Record<string, string> } }) =>
    event.context?.params?.gtin,
  setResponseHeader: setResponseHeaderMock,
  createError: (input: { statusCode: number; statusMessage: string }) => input,
}))

vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: useProductServiceMock,
}))

vi.mock('~~/shared/utils/editions', () => ({
  resolveEdition: resolveEditionMock,
}))

vi.mock('../../../utils/log-backend-error', () => ({
  extractBackendErrorDetails: extractBackendErrorDetailsMock,
  logBackendError: logBackendErrorMock,
}))

vi.mock('../../../utils/cache-headers', () => ({
  setEditionCacheHeaders: setEditionCacheHeadersMock,
}))

const eventFor = (gtin?: string) =>
  ({
    node: { req: { headers: { host: 'nudger.be' } } },
    context: { params: gtin === undefined ? {} : { gtin } },
  }) as unknown as Parameters<CalculationHandler>[0]

describe('server/api/products/[gtin]/impact-score-calculation.get', () => {
  let handler: CalculationHandler

  beforeEach(async () => {
    vi.resetModules()
    getImpactScoreCalculationMock.mockReset()
    extractBackendErrorDetailsMock.mockReset()
    logBackendErrorMock.mockReset()
    setEditionCacheHeadersMock.mockReset()
    setResponseHeaderMock.mockReset()
    useProductServiceMock.mockClear()

    handler = (await import('./impact-score-calculation.get')).default
  })

  it('sends the calculation of the edition as a file named after the gtin', async () => {
    const calculation = {
      gtin: 8806095491998,
      vertical: 'tv',
      score: 12.5,
      criteria: [{ criterion: 'WARRANTY', points: 0.8 }],
    }
    getImpactScoreCalculationMock.mockResolvedValue(calculation)
    const event = eventFor('8806095491998')

    const response = await handler(event)

    expect(useProductServiceMock).toHaveBeenCalledWith('fr-BE')
    expect(getImpactScoreCalculationMock).toHaveBeenCalledWith(8806095491998)
    expect(response).toBe(calculation)
    expect(setResponseHeaderMock).toHaveBeenCalledWith(
      event,
      'Content-Disposition',
      'attachment; filename="impact-score-8806095491998.json"'
    )
    expect(setEditionCacheHeadersMock).toHaveBeenCalledWith(
      event,
      'public, max-age=300, s-maxage=300'
    )
  })

  it('passes on the 404 of a score without detail, and names no file', async () => {
    const backendFailure = new Error('Not Found')
    getImpactScoreCalculationMock.mockRejectedValue(backendFailure)
    extractBackendErrorDetailsMock.mockResolvedValue({
      statusCode: 404,
      statusMessage: 'Not Found',
    })

    await expect(handler(eventFor('8806095491998'))).rejects.toMatchObject({
      statusCode: 404,
      statusMessage: 'Not Found',
      cause: backendFailure,
    })
    expect(logBackendErrorMock).toHaveBeenCalledWith({
      namespace: 'server/api/products/[gtin]/impact-score-calculation',
      details: { statusCode: 404, statusMessage: 'Not Found' },
    })
    expect(setResponseHeaderMock).not.toHaveBeenCalled()
    expect(setEditionCacheHeadersMock).not.toHaveBeenCalled()
  })

  it('refuses a gtin that is not a number without calling front-api', async () => {
    await expect(handler(eventFor('abc'))).rejects.toMatchObject({
      statusCode: 400,
    })
    await expect(handler(eventFor())).rejects.toMatchObject({
      statusCode: 400,
    })
    expect(getImpactScoreCalculationMock).not.toHaveBeenCalled()
    expect(setEditionCacheHeadersMock).not.toHaveBeenCalled()
  })
})
