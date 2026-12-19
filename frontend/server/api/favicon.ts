import type { H3Event } from 'h3'
import { createError, getQuery, setResponseHeader } from 'h3'

import {
  apiAssetError,
  assertGetRequest,
  fetchApiAsset,
} from '../utils/asset-proxy'
import { setDomainLanguageCacheHeaders } from '../utils/cache-headers'

const FAVICON_CACHE_CONTROL =
  'public, max-age=604800, s-maxage=604800, stale-while-revalidate=86400'

/** front-api has no icon for this site now, it may find one later. */
const FAVICON_MISSING_CACHE_CONTROL = 'public, max-age=3600, s-maxage=3600'

const FAVICON_SITE_MAX_LENGTH = 2048

const PLACEHOLDER_FAVICON = `<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64" viewBox="0 0 64 64" role="img" aria-label="Merchant">
  <rect width="64" height="64" rx="12" fill="#eef4fa"/>
  <path d="M16 28h32l-3-12H19l-3 12Z" fill="#1976d2"/>
  <path d="M20 28v22h24V28" fill="#ffffff"/>
  <path d="M24 34h16v16H24V34Z" fill="#c6ddf4"/>
  <path d="M16 28h32" stroke="#152e49" stroke-width="3" stroke-linecap="round"/>
</svg>`

const sendImage = (
  event: H3Event,
  body: string | Uint8Array,
  contentType: string,
  cacheControl = FAVICON_CACHE_CONTROL
) => {
  setDomainLanguageCacheHeaders(event, cacheControl)
  setResponseHeader(event, 'Content-Type', contentType)
  setResponseHeader(event, 'X-Content-Type-Options', 'nosniff')
  // An SVG icon stays an image, even opened as a page.
  setResponseHeader(
    event,
    'Content-Security-Policy',
    "default-src 'none'; style-src 'unsafe-inline'; sandbox"
  )
  return body
}

const sendPlaceholder = (event: H3Event, cacheControl?: string) =>
  sendImage(
    event,
    PLACEHOLDER_FAVICON,
    'image/svg+xml; charset=utf-8',
    cacheControl
  )

/** A site given as an http(s) URL or as a bare host, as front-api reads it. */
const isFaviconSite = (site: string) =>
  site.length <= FAVICON_SITE_MAX_LENGTH &&
  (!site.includes('://') || /^https?:\/\//i.test(site))

/**
 * `/api/favicon?url=<site>`: the icon of a merchant site, found by front-api.
 *
 * - GET only (405 otherwise, HEAD included); `url` is the only parameter
 *   relayed, to the fixed URL `<apiUrl>/favicon?url=<encodeURIComponent(url)>`.
 * - No `url`: placeholder. A scheme other than http(s), or more than 2048
 *   characters: 400, no upstream call. front-api checks the host itself.
 * - front-api answers 400 (no icon, or a host it does not contact), 404 or an
 *   empty body: placeholder.
 * - Any other 3xx or 4xx gives 404, a 5xx or a network failure gives 502, as
 *   for `/api/icon` and `/api/logo`; these errors are not cached.
 * - Only an image type is copied back from the upstream headers.
 */
export default defineEventHandler(async event => {
  assertGetRequest(event)
  // Replaced when an image is sent.
  setResponseHeader(event, 'Cache-Control', 'no-store')

  const { url } = getQuery(event)
  const site = typeof url === 'string' ? url.trim() : ''
  if (!site) {
    return sendPlaceholder(event)
  }
  if (!isFaviconSite(site)) {
    throw createError({ statusCode: 400, statusMessage: 'Invalid site URL' })
  }

  const { apiUrl } = useRuntimeConfig(event)
  const upstream = await fetchApiAsset(
    `${apiUrl}/favicon?url=${encodeURIComponent(site)}`
  )
  const isMissing = upstream.status === 400 || upstream.status === 404
  if (!upstream.ok && !isMissing) {
    throw await apiAssetError(upstream)
  }

  const body = new Uint8Array(await upstream.arrayBuffer())
  if (upstream.status === 404) {
    return sendPlaceholder(event)
  }
  if (isMissing || body.length === 0) {
    return sendPlaceholder(event, FAVICON_MISSING_CACHE_CONTROL)
  }

  const contentType = upstream.headers.get('content-type') ?? ''
  return sendImage(
    event,
    body,
    contentType.startsWith('image/') ? contentType : 'image/x-icon'
  )
})
