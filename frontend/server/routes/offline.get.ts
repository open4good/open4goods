import { defineEventHandler, setHeader } from 'h3'

import { resolveEdition } from '~~/shared/utils/editions'
import { buildOfflinePage } from '~~/shared/utils/offline-page'

import { setEditionCacheHeaders } from '../utils/cache-headers'

/** Precached by the service worker, which gets the page of the edition of its host. */
export default defineEventHandler(event => {
  const { headers } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host
  )

  setHeader(event, 'Content-Type', 'text/html; charset=UTF-8')
  setEditionCacheHeaders(event, 'no-cache')

  return buildOfflinePage(edition)
})
