import { getQuery, setResponseHeader } from 'h3'

import type { DocsDoc } from '~/composables/useDocsContent'

import {
  findDocsContentByPath,
  normalizeDocsContentPath,
} from '../../utils/docs-content'

/**
 * One document of the `docs` collection (docs pages and buying guides) by its collection path:
 * `GET /api/docs/content?path=/guides/tv/<slug>`.
 *
 * The browser has no access to the content database, so `useDocsContent().getDocByPath` reads the
 * document here when it runs client-side (in-app navigation to a guide or a docs page). During SSR
 * it queries the collection directly, and the page hands the result to the browser in its payload.
 */
export default defineEventHandler(async (event): Promise<DocsDoc> => {
  const path = normalizeDocsContentPath(getQuery(event).path)
  if (!path) {
    throw createError({
      statusCode: 400,
      statusMessage: 'A docs or guides path is required',
    })
  }

  const doc = await findDocsContentByPath(event, path)
  if (!doc) {
    throw createError({ statusCode: 404, statusMessage: 'Document not found' })
  }

  setResponseHeader(
    event,
    'Cache-Control',
    'public, max-age=3600, s-maxage=3600'
  )
  return doc
})
