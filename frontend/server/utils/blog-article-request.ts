import type { H3Event } from 'h3'
import { getRequestHeader, setResponseHeader } from 'h3'

import { isContentDraftsFlagEnabled } from '~~/shared/utils/content-drafts'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'

import { setDomainLanguageCacheHeaders } from './cache-headers'
import { findBlogDocBySlug, type BlogContentDoc } from './blog-content'

/**
 * Post requested by `/api/blog/articles/{slug}` (HTML body) or `/api/blog/documents/{slug}` (parsed
 * body, GOU-3260): both apply the same lookup, drafts rule and cache headers.
 *
 * Drafts: with the `blogShowDrafts` runtime config (NUXT_BLOG_SHOW_DRAFTS=true, beta only), a
 * `draft: true` post is also served, flagged `draft: true` by the caller and never cached, so that
 * it can be reviewed at its URL. It stays out of every listing, the sitemap and the RSS feed.
 */
export async function findRequestedBlogDoc(
  event: H3Event
): Promise<BlogContentDoc> {
  setDomainLanguageCacheHeaders(event, 'public, max-age=3600, s-maxage=3600')

  const slug = getRouterParam(event, 'slug')
  if (!slug) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Article slug is required',
    })
  }

  const rawHost =
    getRequestHeader(event, 'x-forwarded-host') ??
    getRequestHeader(event, 'host')
  resolveDomainLanguage(rawHost)

  const { blogShowDrafts } = useRuntimeConfig(event)
  const doc = await findBlogDocBySlug(event, slug, {
    includeDrafts: isContentDraftsFlagEnabled(blogShowDrafts),
  })
  if (!doc) {
    throw createError({ statusCode: 404, statusMessage: 'Article not found' })
  }
  if (doc.draft) {
    setResponseHeader(event, 'Cache-Control', 'private, no-store')
  }
  return doc
}
