import { FetchError as OfetchError } from 'ofetch'
import { describe, expect, it } from 'vitest'
import { FetchError, ResponseError } from '~~/shared/api-client'

import { extractBackendErrorDetails } from './log-backend-error'

describe('extractBackendErrorDetails', () => {
  it('returns backend response details when the error is a ResponseError', async () => {
    const response = new Response('Backend failure', {
      status: 502,
      statusText: 'Bad Gateway',
    })
    const error = new ResponseError(response)

    const details = await extractBackendErrorDetails(error)

    expect(details.statusCode).toBe(502)
    expect(details.statusText).toBe('Bad Gateway')
    expect(details.bodyText).toBe('Backend failure')
    expect(details.statusMessage).toBe('Backend failure')
    expect(details.logMessage).toBe('HTTP 502 - Bad Gateway - Backend failure')
    expect(details.isResponseError).toBe(true)
    // Logging contract: the sanitized payload only exposes serialisable primitives
    expect(Object.keys(details).sort()).toEqual([
      'bodyText',
      'isResponseError',
      'logMessage',
      'statusCode',
      'statusMessage',
      'statusText',
    ])
    expect(JSON.parse(JSON.stringify(details))).toMatchObject({
      statusCode: 502,
      statusText: 'Bad Gateway',
      statusMessage: 'Backend failure',
      bodyText: 'Backend failure',
      isResponseError: true,
      logMessage: 'HTTP 502 - Bad Gateway - Backend failure',
    })
  })

  it('provides a safe fallback for non ResponseError values', async () => {
    const error = new Error('boom')

    const details = await extractBackendErrorDetails(error)

    expect(details.statusCode).toBe(500)
    expect(details.statusText).toBe('Internal Server Error')
    expect(details.bodyText).toBeUndefined()
    expect(details.statusMessage).toBe('Unexpected error while calling backend')
    expect(details.logMessage).toBe('HTTP 500 - Internal Server Error - boom')
    expect(details.isResponseError).toBe(false)
    // Logging contract: object can still be stringified for structured logging
    expect(Object.keys(details).sort()).toEqual([
      'bodyText',
      'isResponseError',
      'logMessage',
      'statusCode',
      'statusMessage',
      'statusText',
    ])
    expect(JSON.parse(JSON.stringify(details))).toMatchObject({
      statusCode: 500,
      statusText: 'Internal Server Error',
      statusMessage: 'Unexpected error while calling backend',
      isResponseError: false,
      logMessage: 'HTTP 500 - Internal Server Error - boom',
    })
  })

  it('maps an unreachable backend (ECONNREFUSED) to 503 Service Unavailable', async () => {
    // Shape thrown by the generated client while front-api restarts.
    const connectError = Object.assign(
      new Error('connect ECONNREFUSED 127.0.0.1:8086'),
      { code: 'ECONNREFUSED' }
    )
    const error = new FetchError(
      new TypeError('fetch failed', { cause: connectError }),
      'The request failed and the interceptors did not return an alternative response'
    )

    const details = await extractBackendErrorDetails(error)

    expect(details.statusCode).toBe(503)
    expect(details.statusText).toBe('Service Unavailable')
    expect(details.statusMessage).toBe('Backend unavailable (ECONNREFUSED)')
    expect(details.statusMessage).not.toContain('127.0.0.1')
    expect(details.isResponseError).toBe(false)
    expect(details.logMessage).toBe(
      'HTTP 503 - Service Unavailable - Backend unavailable (ECONNREFUSED): connect ECONNREFUSED 127.0.0.1:8086'
    )
  })

  it.each(['ECONNRESET', 'ENOTFOUND', 'ETIMEDOUT', 'UND_ERR_CONNECT_TIMEOUT'])(
    'maps the %s network error to 503',
    async code => {
      const error = new TypeError('fetch failed', {
        cause: Object.assign(new Error(code), { code }),
      })

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(503)
    }
  )

  it('keeps 500 for an unexpected error that is not a network failure', async () => {
    const error = new FetchError(new TypeError('Cannot read properties'))

    const details = await extractBackendErrorDetails(error)

    expect(details.statusCode).toBe(500)
  })

  it('hides the raw message of an unexpected error that embeds the backend URL', async () => {
    const error = new Error(
      '[POST] "http://localhost:8086/share/resolutions?domainLanguage=fr": <no response>'
    )

    const details = await extractBackendErrorDetails(error)

    expect(details.statusCode).toBe(500)
    expect(details.statusMessage).toBe('Unexpected error while calling backend')
    expect(details.logMessage).toContain('localhost:8086')
  })

  describe('ofetch FetchError', () => {
    const backendUrl =
      'http://localhost:8086/share/resolutions?domainLanguage=fr'

    const createOfetchError = (
      status: number,
      statusText: string,
      data?: unknown
    ) => {
      // Same shape as the error ofetch raises for a non-2xx answer.
      const error = new OfetchError(`[POST] "${backendUrl}": ${status} `)
      const response = Object.assign(
        new Response(null, { status, statusText }),
        {
          _data: data,
        }
      )
      Object.assign(error, { response, data })
      return error
    }

    const expectNoInternalUrl = (value: string) => {
      expect(value).not.toContain('localhost')
      expect(value).not.toContain(':8086')
      expect(value).not.toContain('http://')
    }

    it('relays a backend 400 without the internal URL', async () => {
      const error = createOfetchError(400, 'Bad Request', {
        status: 400,
        error: 'Bad Request',
        path: '/share/resolutions',
      })

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(400)
      expect(details.statusText).toBe('Bad Request')
      expect(details.statusMessage).toBe('Bad Request')
      expect(details.isResponseError).toBe(true)
      expectNoInternalUrl(details.statusMessage)
      expectNoInternalUrl(JSON.stringify(details))
    })

    it('relays the detail of a JSON problem body', async () => {
      const error = createOfetchError(400, '', {
        title: 'Bad Request',
        detail: 'Unsupported shared URL',
      })

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(400)
      expect(details.statusMessage).toBe('Unsupported shared URL')
    })

    it('relays a 404 with a short plain text body', async () => {
      const error = createOfetchError(404, 'Not Found', 'Unknown resolution')

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(404)
      expect(details.statusMessage).toBe('Unknown resolution')
      expect(details.bodyText).toBe('Unknown resolution')
    })

    it('relays a 502 and drops an HTML body', async () => {
      const error = createOfetchError(
        502,
        'Bad Gateway',
        '<html><body>nginx at http://10.0.0.1</body></html>'
      )

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(502)
      expect(details.statusMessage).toBe('Bad Gateway')
    })

    it('falls back to the status code when the body holds a URL and there is no status text', async () => {
      const error = createOfetchError(400, '', {
        message: `Invalid call to ${backendUrl}`,
      })

      const details = await extractBackendErrorDetails(error)

      expect(details.statusCode).toBe(400)
      expect(details.statusMessage).toBe('HTTP 400')
    })
  })
})
