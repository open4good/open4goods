import { afterEach, describe, expect, it, vi } from 'vitest'

import { extractBackendErrorDetails } from '../../../server/utils/log-backend-error'
import { Configuration } from '..'
import { BRAND_RANKING_TIMEOUT_MS, useBrandsService } from './brands.services'

vi.mock('./createBackendApiConfig', () => ({
  createBackendApiConfig: () =>
    new Configuration({ basePath: 'https://front-api.example' }),
}))

describe('useBrandsService().getBrandRanking', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  // A cold score cache makes front-api run an Elasticsearch aggregation (GOU-4664).
  it('gives up on a front-api that does not answer, as a 503', async () => {
    const limit = new AbortController()
    const timeout = vi
      .spyOn(AbortSignal, 'timeout')
      .mockReturnValue(limit.signal)
    const fetchMock = vi.fn(
      (_url: string, init: RequestInit) =>
        new Promise<Response>((_resolve, reject) => {
          init.signal?.addEventListener('abort', () =>
            reject(init.signal!.reason)
          )
        })
    )
    vi.stubGlobal('fetch', fetchMock)

    const ranking = useBrandsService('fr').getBrandRanking('tv')
    const failure = ranking.catch((error: unknown) => error)
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledOnce())

    expect(BRAND_RANKING_TIMEOUT_MS).toBe(2500)
    expect(timeout).toHaveBeenCalledWith(BRAND_RANKING_TIMEOUT_MS)
    expect(fetchMock.mock.calls[0]![0]).toBe(
      'https://front-api.example/brands?verticalId=tv&domainLanguage=fr'
    )

    limit.abort(new DOMException('The operation timed out', 'TimeoutError'))

    expect(await extractBackendErrorDetails(await failure)).toMatchObject({
      statusCode: 503,
      statusMessage: 'Backend unavailable (TIMEOUT)',
    })
  })
})
