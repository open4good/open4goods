import { getQuery, setResponseHeader } from 'h3'

import { isContentDraftsFlagEnabled } from '~~/shared/utils/content-drafts'
import type { DocsDoc } from '~~/shared/utils/docs-collection'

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
 *
 * Drafts: on the dev server and with the `blogShowDrafts` runtime config (NUXT_BLOG_SHOW_DRAFTS=true,
 * beta only), a `draft: true` document is also served, never cached, so that a guide can be
 * reviewed at its URL. The guide listings (VerticalConfig.guides, sitemap) leave it out.
 */
export default defineEventHandler(async (event): Promise<DocsDoc> => {
  const path = normalizeDocsContentPath(getQuery(event).path)
  if (!path) {
    throw createError({
      statusCode: 400,
      statusMessage: 'A docs or guides path is required',
    })
  }

  const { blogShowDrafts } = useRuntimeConfig(event)
  const doc = await findDocsContentByPath(event, path, {
    includeDrafts:
      import.meta.dev || isContentDraftsFlagEnabled(blogShowDrafts),
  })
  if (!doc) {
    throw createError({ statusCode: 404, statusMessage: 'Document not found' })
  }
  if (doc.draft) {
    setResponseHeader(event, 'Cache-Control', 'private, no-store')
    return doc
  }

  setResponseHeader(
    event,
    'Cache-Control',
    'public, max-age=3600, s-maxage=3600'
  )
  return doc
})
