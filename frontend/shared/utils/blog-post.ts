/**
 * Response types of the Nuxt blog routes (`/api/blog/articles`, `/api/blog/articles/{slug}`,
 * `/api/blog/tags`), built from the `blog` Nuxt Content collection by server/utils/blog-content.ts.
 * front-api no longer serves the blog, so these types belong to the frontend and are not part of
 * the generated client (GOU-3171).
 */

import type { BlogArticleDocument } from './blog-document'

/** A blog post as listed. `url` holds the slug. */
export interface BlogPost {
  url?: string
  title?: string
  author?: string
  summary?: string
  category?: string[]
  image?: string
  createdMs?: number
  modifiedMs?: number
}

/**
 * An article of `/api/blog/articles/{slug}`: the post and its parsed body (minimark), rendered by
 * <ContentRenderer>. `draft` is set only when a draft is served for review (beta).
 */
export type BlogArticleDto = BlogPost & {
  document: BlogArticleDocument
  draft?: boolean
}

/** A tag with the number of published posts that carry it. */
export interface BlogTag {
  name?: string
  count?: number
}

/** A page of posts, `page.number` being zero-based. */
export interface BlogPostPage {
  page: {
    number: number
    size: number
    totalElements: number
    totalPages: number
  }
  data: BlogPost[]
}
