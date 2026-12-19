import type { H3Event } from 'h3'
import { createError, getMethod, getRouterParam, setResponseHeader } from 'h3'

/** Asset families that front-api serves under `/<kind>/<name>`. */
export type ApiAssetKind = 'icon' | 'logo'

const API_ASSET_NAME_MAX_LENGTH = 128

/** Characters that could change the upstream path or add a query once the name is decoded. */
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

/**
 * Serves a front-api asset (`/icon/<name>` or `/logo/<name>`) for the routes
 * `/api/icon/[datasourceName]` and `/api/logo/[partnerName]`.
 *
 * - GET only (405 otherwise, HEAD included).
 * - The route parameter is decoded once and validated (400, no upstream call).
 * - The upstream URL is fixed: `<apiUrl>/<kind>/<encodeURIComponent(name)>`,
 *   without the client query string. The name front-api receives is the one
 *   the former pass-through sent for every valid name.
 * - The upstream call goes through the global `fetch` (completed server-side
 *   for front-api by the app plugin) with an `Accept` header only, none of the
 *   client headers, and does not follow a 3xx.
 * - Upstream 3xx or 4xx gives 404; a 5xx or a network failure gives 502.
 * - Only `content-type`, `cache-control`, `etag` and `last-modified` are copied
 *   back, plus `X-Content-Type-Options: nosniff`.
 */
export async function sendApiAsset(
  event: H3Event,
  kind: ApiAssetKind,
  paramName: string,
  apiUrl: string
): Promise<Uint8Array> {
  if (getMethod(event) !== 'GET') {
    setResponseHeader(event, 'Allow', 'GET')
    throw createError({ statusCode: 405, statusMessage: 'Method Not Allowed' })
  }

  const name = getRouterParam(event, paramName, { decode: true })
  if (!isApiAssetName(name)) {
    throw createError({ statusCode: 400, statusMessage: 'Invalid asset name' })
  }

  let upstream: Response
  try {
    upstream = await fetch(`${apiUrl}/${kind}/${encodeURIComponent(name)}`, {
      method: 'GET',
      headers: { Accept: 'image/*,*/*;q=0.8' },
      redirect: 'manual',
    })
  } catch {
    throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
  }

  if (!upstream.ok) {
    // Status 0 is an opaque 3xx where the runtime hides it.
    await upstream.body?.cancel().catch(() => undefined)
    throw upstream.status >= 500
      ? createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
      : createError({ statusCode: 404, statusMessage: 'Not Found' })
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
