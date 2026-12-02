/**
 * Response types of the Nuxt blog routes (`/api/blog/articles`, `/api/blog/articles/{slug}`,
 * `/api/blog/tags`), built from the `blog` Nuxt Content collection by server/utils/blog-content.ts.
 * front-api no longer serves the blog, so these types belong to the frontend and are not part of
 * the generated client (GOU-3171).
 */

/** A blog post. `url` holds the slug, `body` the rendered HTML. */
export interface BlogPost {
  url?: string
  title?: string
  author?: string
  summary?: string
  body?: string
  category?: string[]
  image?: string
  createdMs?: number
  modifiedMs?: number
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
