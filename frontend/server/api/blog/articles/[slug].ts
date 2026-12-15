import type { BlogArticleDto } from '~~/shared/utils/blog-post'

import { toBlogArticleDto } from '../../../utils/blog-content'
import { findRequestedBlogDoc } from '../../../utils/blog-article-request'

/**
 * Blog article by slug, served from the `blog` Nuxt Content collection: its metadata and its parsed
 * body (`document.body`, minimark) for <ContentRenderer>, no HTML string.
 *
 * No extractBackendErrorDetails here (unlike the old front-api-proxying version): that helper is
 * shaped around the generated client's ResponseError and would turn this route's own 404 into a
 * 500. There is no backend call left to translate errors from.
 *
 * Lookup, drafts and cache headers: findRequestedBlogDoc.
 */
export default defineEventHandler(async (event): Promise<BlogArticleDto> => {
  const doc = await findRequestedBlogDoc(event)
  const dto = toBlogArticleDto(doc)
  return doc.draft ? { ...dto, draft: true } : dto
})
