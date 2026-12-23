import { ResponseError } from '~~/shared/api-client'

import { isOfetchError } from './ofetch-error'

export interface BackendErrorDetails {
  statusCode: number
  statusText?: string
  statusMessage: string
  bodyText?: string
  isResponseError: boolean
  logMessage: string
}

const GLOBAL_STATE_KEY = Symbol.for('open4goods.backendErrorLogger')

interface BackendErrorLoggerState {
  lastLoggedAt: Map<string, number>
}

const getLoggerState = (): BackendErrorLoggerState => {
  const globalScope = globalThis as typeof globalThis & {
    [GLOBAL_STATE_KEY]?: BackendErrorLoggerState
  }

  if (!globalScope[GLOBAL_STATE_KEY]) {
    globalScope[GLOBAL_STATE_KEY] = {
      lastLoggedAt: new Map<string, number>(),
    }
  }

  return globalScope[GLOBAL_STATE_KEY] as BackendErrorLoggerState
}

interface LogBackendErrorOptions {
  /**
   * Unique identifier for the call site.
   * When combined with the backend error log message it helps throttling duplicates.
   */
  namespace: string
  details: BackendErrorDetails
  /**
   * Minimum delay (in milliseconds) between two identical logs.
   * Defaults to 60 seconds which keeps local dev consoles readable
   * while still surfacing persistent outages.
   */
  throttleMs?: number
}

export const logBackendError = ({
  namespace,
  details,
  throttleMs = 60_000,
}: LogBackendErrorOptions) => {
  const { lastLoggedAt } = getLoggerState()
  const cacheKey = `${namespace}:${details.logMessage}`
  const now = Date.now()
  const lastLogTime = lastLoggedAt.get(cacheKey) ?? 0

  if (now - lastLogTime < throttleMs) {
    return
  }

  lastLoggedAt.set(cacheKey, now)
  console.error(namespace, details.logMessage, details)
}

function buildLogMessage({
  statusCode,
  statusText,
  statusMessage,
}: Pick<BackendErrorDetails, 'statusCode' | 'statusText' | 'statusMessage'>) {
  const parts = [`HTTP ${statusCode}`]

  if (statusText) {
    parts.push(statusText)
  }

  if (statusMessage && statusMessage !== statusText) {
    parts.push(statusMessage)
  }

  return parts.join(' - ')
}

/**
 * Node/undici error codes raised when the backend cannot be reached at all
 * (for instance while front-api restarts during a deployment).
 */
const NETWORK_ERROR_CODES = new Set([
  'ECONNREFUSED',
  'ECONNRESET',
  'EHOSTUNREACH',
  'ENETUNREACH',
  'ENOTFOUND',
  'EAI_AGAIN',
  'ETIMEDOUT',
  'EPIPE',
  'UND_ERR_CONNECT_TIMEOUT',
  'UND_ERR_HEADERS_TIMEOUT',
  'UND_ERR_SOCKET',
])

interface NetworkFailure {
  code: string
  message: string
}

/**
 * Walks the `cause` chain (FetchError -> TypeError('fetch failed') -> system error)
 * and returns the first network-level failure, if any.
 */
function findNetworkFailure(error: unknown): NetworkFailure | null {
  let current: unknown = error

  for (let depth = 0; depth < 5 && current instanceof Error; depth++) {
    const code = (current as Error & { code?: unknown }).code

    if (typeof code === 'string' && NETWORK_ERROR_CODES.has(code)) {
      return { code, message: current.message }
    }

    // `AbortSignal.timeout()`: a DOMException, whose `code` is a number.
    if (current.name === 'TimeoutError') {
      return { code: 'TIMEOUT', message: current.message }
    }

    current = current.cause
  }

  return null
}

/**
 * Error raised by `ofetch` for a non-2xx backend answer. Checked by shape
 * rather than `instanceof`: the generated client exports its own `FetchError`
 * (network failures only) and ofetch may be bundled more than once.
 */
interface OfetchHttpError extends Error {
  response: { status: number; statusText?: string; _data?: unknown }
  data?: unknown
}

function isOfetchHttpError(error: unknown): error is OfetchHttpError {
  if (!isOfetchError(error)) {
    return false
  }

  const response = (error as { response?: unknown }).response

  return (
    typeof response === 'object' &&
    response !== null &&
    typeof (response as { status?: unknown }).status === 'number'
  )
}

const MAX_PUBLIC_BODY_LENGTH = 200

const BODY_MESSAGE_FIELDS = ['detail', 'message', 'title', 'error'] as const

/**
 * Returns a backend body that can be relayed in a public `statusMessage`:
 * short plain text, or the message field of a JSON error. HTML pages, long
 * bodies and anything holding an absolute URL are dropped.
 */
function toPublicBodyMessage(data: unknown): string | undefined {
  let candidate: unknown = data

  if (typeof data === 'object' && data !== null) {
    const record = data as Record<string, unknown>
    candidate = BODY_MESSAGE_FIELDS.map(field => record[field]).find(
      value => typeof value === 'string' && value.trim().length > 0
    )
  }

  if (typeof candidate !== 'string') {
    return undefined
  }

  const trimmed = candidate.trim()

  if (
    trimmed.length === 0 ||
    trimmed.length > MAX_PUBLIC_BODY_LENGTH ||
    trimmed.startsWith('<') ||
    /[a-z][a-z0-9+.-]*:\/\//i.test(trimmed)
  ) {
    return undefined
  }

  return trimmed
}

function toBodyText(data: unknown): string | undefined {
  if (data === undefined || data === null) {
    return undefined
  }

  if (typeof data === 'string') {
    return data.trim() || undefined
  }

  try {
    return JSON.stringify(data)
  } catch {
    return undefined
  }
}

/**
 * Translates an error thrown by a backend client into the status returned by
 * the Nitro route: the backend status for a `ResponseError` (generated client)
 * or an ofetch `FetchError`, 503 when the backend is unreachable, 500
 * otherwise. The public `statusMessage` never carries the raw error message,
 * which may expose the internal backend URL; that one only goes to
 * `logMessage`.
 */
export async function extractBackendErrorDetails(
  error: unknown
): Promise<BackendErrorDetails> {
  if (error instanceof ResponseError) {
    let bodyText: string | undefined
    try {
      bodyText = await error.response.text()
    } catch {
      bodyText = undefined
    }

    const trimmedBody = bodyText?.trim()
    const statusText = error.response.statusText || undefined
    const statusMessage =
      trimmedBody && trimmedBody.length > 0
        ? trimmedBody
        : statusText || `HTTP ${error.response.status}`

    return {
      statusCode: error.response.status,
      statusText,
      statusMessage,
      bodyText: trimmedBody,
      isResponseError: true,
      logMessage: buildLogMessage({
        statusCode: error.response.status,
        statusText,
        statusMessage,
      }),
    }
  }

  if (isOfetchHttpError(error)) {
    const statusCode = error.response.status
    const statusText = error.response.statusText?.trim() || undefined
    const data = error.data ?? error.response._data
    const bodyText = toBodyText(data)
    const statusMessage =
      toPublicBodyMessage(data) ?? statusText ?? `HTTP ${statusCode}`

    return {
      statusCode,
      statusText,
      statusMessage,
      bodyText,
      isResponseError: true,
      logMessage: buildLogMessage({
        statusCode,
        statusText,
        statusMessage: bodyText ?? statusMessage,
      }),
    }
  }

  const networkFailure = findNetworkFailure(error)

  if (networkFailure) {
    const statusCode = 503
    const statusText = 'Service Unavailable'
    const statusMessage = `Backend unavailable (${networkFailure.code})`

    return {
      statusCode,
      statusText,
      statusMessage,
      bodyText: undefined,
      isResponseError: false,
      logMessage: buildLogMessage({
        statusCode,
        statusText,
        statusMessage: `${statusMessage}: ${networkFailure.message}`,
      }),
    }
  }

  const statusCode = 500
  const statusText = 'Internal Server Error'
  const statusMessage = 'Unexpected error while calling backend'

  return {
    statusCode,
    statusText,
    statusMessage,
    bodyText: undefined,
    isResponseError: false,
    logMessage: buildLogMessage({
      statusCode,
      statusText,
      statusMessage:
        error instanceof Error && error.message ? error.message : statusMessage,
    }),
  }
}
