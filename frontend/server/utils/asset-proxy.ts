import type { H3Event } from 'h3'
import { createError, getMethod, getRouterParam, setResponseHeader } from 'h3'

/** Asset families that front-api serves under `/<kind>/<name>`. */
export type ApiAssetKind = 'icon' | 'logo'

const API_ASSET_NAME_MAX_LENGTH = 128

/** Characters not allowed in an asset name. */
const API_ASSET_NAME_FORBIDDEN = /[/\\%?#\p{Cc}]/u

/** The only upstream response headers copied to the client. */
const API_ASSET_RESPONSE_HEADERS = [
  'content-type',
  'cache-control',
  'etag',
  'last-modified',
] as const

/**
 * Whether a decoded route parameter can name an asset: 1 to 128 characters,
 * not `.` or `..`, without `/`, `\`, `%`, `?`, `#` or a control character.
 * Partner names with spaces, accents, `'`, `&`, `+` or `(` stay valid.
 */
export const isApiAssetName = (name: unknown): name is string =>
  typeof name === 'string' &&
  name.length > 0 &&
  name.length <= API_ASSET_NAME_MAX_LENGTH &&
  name !== '.' &&
  name !== '..' &&
  !API_ASSET_NAME_FORBIDDEN.test(name)

/** Answers 405 unless the request is a GET (HEAD included). */
export const assertGetRequest = (event: H3Event) => {
  if (getMethod(event) !== 'GET') {
    setResponseHeader(event, 'Allow', 'GET')
    throw createError({ statusCode: 405, statusMessage: 'Method Not Allowed' })
  }
}

/**
 * Calls a fixed front-api URL through the global `fetch` (completed server-side
 * for front-api by the app plugin) with an `Accept` header only; a 3xx is not
 * followed. The response is returned whatever its status, a network failure
 * gives 502.
 */
export const fetchApiAsset = async (url: string): Promise<Response> => {
  try {
    return await fetch(url, {
      method: 'GET',
      headers: { Accept: 'image/*,*/*;q=0.8' },
      redirect: 'manual',
    })
  } catch {
    throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
  }
}

/** Error for an upstream answer that is not a 2xx: 3xx or 4xx gives 404, 5xx gives 502. */
export const apiAssetError = async (upstream: Response) => {
  // Status 0 is an opaque 3xx where the runtime hides it.
  await upstream.body?.cancel().catch(() => undefined)
  return upstream.status >= 500
    ? createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
    : createError({ statusCode: 404, statusMessage: 'Not Found' })
}

/**
 * Serves a front-api asset (`/icon/<name>` or `/logo/<name>`) for the routes
 * `/api/icon/[datasourceName]` and `/api/logo/[partnerName]`.
 *
 * - GET only (405 otherwise, HEAD included).
 * - The route parameter is decoded once and validated (400, no upstream call).
 * - The upstream URL is fixed: `<apiUrl>/<kind>/<encodeURIComponent(name)>`,
 *   without the client query string. The name front-api receives is the one
 *   the former pass-through sent for every valid name.
 * - Upstream call and errors: `fetchApiAsset` and `apiAssetError`.
 * - Only `content-type`, `cache-control`, `etag` and `last-modified` are copied
 *   back, plus `X-Content-Type-Options: nosniff`.
 */
export async function sendApiAsset(
  event: H3Event,
  kind: ApiAssetKind,
  paramName: string,
  apiUrl: string
): Promise<Uint8Array> {
  assertGetRequest(event)

  const name = getRouterParam(event, paramName, { decode: true })
  if (!isApiAssetName(name)) {
    throw createError({ statusCode: 400, statusMessage: 'Invalid asset name' })
  }

  const upstream = await fetchApiAsset(
    `${apiUrl}/${kind}/${encodeURIComponent(name)}`
  )
  if (!upstream.ok) {
    throw await apiAssetError(upstream)
  }

  const body = new Uint8Array(await upstream.arrayBuffer())
  for (const header of API_ASSET_RESPONSE_HEADERS) {
    const value = upstream.headers.get(header)
    if (value) {
      setResponseHeader(event, header, value)
    }
  }
  setResponseHeader(event, 'X-Content-Type-Options', 'nosniff')
  return body
}
