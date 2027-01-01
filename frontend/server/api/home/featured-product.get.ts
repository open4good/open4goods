import { createError, type H3Event } from 'h3'
import { cachedEventHandler } from 'nitropack/runtime'
import { useProductService } from '~~/shared/api-client/services/products.services'
import type { HomeFeaturedProductResponse } from '~~/shared/types/home-featured-product'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'
import {
  EDITION_VARY_HEADERS,
  setEditionCacheHeaders,
} from '../../utils/cache-headers'
import {
  HOME_FEATURED_PRODUCTS,
  projectHomeFeaturedProduct,
} from '../../utils/home-featured-products'
import {
  extractBackendErrorDetails,
  logBackendError,
} from '../../utils/log-backend-error'

const CACHE_SECONDS = 300
/** Time limit of the whole walk through the list: the home page does without the product rather than wait. */
const TIMEOUT_MS = 1500
/** After a failure, front-api is not called again for this long: a slow one does not delay each render. */
const FAILURE_PAUSE_MS = 30_000

const pausedUntil = new Map<Edition, number>()

const resolveRequestEdition = (event: H3Event): Edition =>
  resolveEdition(
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  ).edition

const unavailable = () =>
  createError({
    statusCode: 503,
    statusMessage: 'Featured product unavailable',
  })

/**
 * Product shown in detail by the home page: the first one of `HOME_FEATURED_PRODUCTS` that can be shown in the edition,
 * or null. Takes no parameter. A failure of front-api answers 503, which is never cached, unless a later product of the
 * list can be shown.
 */
const handler = async (
  event: H3Event
): Promise<HomeFeaturedProductResponse> => {
  const edition = resolveRequestEdition(event)
  if (Date.now() < (pausedUntil.get(edition) ?? 0)) {
    throw unavailable()
  }

  const { getProductByGtin } = useProductService(edition)
  const signal = AbortSignal.timeout(TIMEOUT_MS)
  let failed = false

  for (const { gtin, image } of HOME_FEATURED_PRODUCTS) {
    try {
      const product = projectHomeFeaturedProduct(
        await getProductByGtin(gtin, true, signal),
        image,
        edition
      )
      if (product) {
        setEditionCacheHeaders(event, `public, max-age=${CACHE_SECONDS}`)
        return { product }
      }
    } catch (error) {
      const details = await extractBackendErrorDetails(error)
      // A product that left the catalogue is not a failure.
      if (details.statusCode !== 404 && details.statusCode !== 410) {
        failed = true
        logBackendError({
          namespace: 'server/api/home/featured-product',
          details,
        })
      }
      if (signal.aborted) {
        break
      }
    }
  }

  if (failed) {
    pausedUntil.set(edition, Date.now() + FAILURE_PAUSE_MS)
    throw unavailable()
  }

  setEditionCacheHeaders(event, `public, max-age=${CACHE_SECONDS}`)
  return { product: null }
}

export default cachedEventHandler(handler, {
  name: 'home-featured-product',
  maxAge: CACHE_SECONDS,
  // An expired price is never served while the next one is read.
  swr: false,
  varies: EDITION_VARY_HEADERS,
  getKey: resolveRequestEdition,
})
