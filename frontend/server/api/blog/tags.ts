import { getRequestHeader } from 'h3'

import type { BlogTag } from '~~/shared/utils/blog-post'
import { resolveEdition } from '~~/shared/utils/editions'

import { setEditionCacheHeaders } from '../../utils/cache-headers'
import { listBlogDocs, toBlogTagDtos } from '../../utils/blog-content'

/**
 * Blog tags API endpoint, served from the `blog` Nuxt Content collection. See articles.ts for why
 * the response shape (BlogTag[]) is preserved unchanged.
 */
export default defineEventHandler(async (event): Promise<BlogTag[]> => {
  setEditionCacheHeaders(event, 'public, max-age=3600, s-maxage=3600')

  const rawHost =
    getRequestHeader(event, 'x-forwarded-host') ??
    getRequestHeader(event, 'host')
  resolveEdition(rawHost)

  const docs = await listBlogDocs(event)
  return toBlogTagDtos(docs)
})
