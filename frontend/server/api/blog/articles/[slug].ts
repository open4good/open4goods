import { toBlogPostDto, type BlogArticleDto } from '../../../utils/blog-content'
import { findRequestedBlogDoc } from '../../../utils/blog-article-request'

/**
 * Blog article by slug, served from the `blog` Nuxt Content collection. See articles.ts for why
 * the response shape (BlogPostDto) is preserved unchanged.
 *
 * No extractBackendErrorDetails here (unlike the old front-api-proxying version): that helper is
 * shaped around the generated client's ResponseError and would turn this route's own 404 into a
 * 500. There is no backend call left to translate errors from.
 *
 * Lookup, drafts and cache headers: findRequestedBlogDoc.
 */
export default defineEventHandler(async (event): Promise<BlogArticleDto> => {
  const doc = await findRequestedBlogDoc(event)
  const dto = await toBlogPostDto(doc)
  return doc.draft ? { ...dto, draft: true } : dto
})
