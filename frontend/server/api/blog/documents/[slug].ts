import {
  toBlogArticleDocumentDto,
  type BlogArticleDocumentDto,
} from '../../../utils/blog-content'
import { findRequestedBlogDoc } from '../../../utils/blog-article-request'

/**
 * Blog article by slug with its parsed body (minimark) instead of the HTML string, for the
 * <ContentRenderer> chain behind `runtimeConfig.public.blogMdcRenderer` (GOU-3260). Same lookup,
 * drafts rule and cache headers as /api/blog/articles/{slug} (findRequestedBlogDoc).
 */
export default defineEventHandler(
  async (event): Promise<BlogArticleDocumentDto> => {
    const doc = await findRequestedBlogDoc(event)
    const dto = toBlogArticleDocumentDto(doc)
    return doc.draft ? { ...dto, draft: true } : dto
  }
)
