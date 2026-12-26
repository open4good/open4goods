import type { H3Event } from 'h3'
import { queryCollection } from '@nuxt/content/server'

import { getEditionLanguage, resolveEdition } from '~~/shared/utils/editions'
import type {
  BlogArticleDto,
  BlogPost,
  BlogTag,
} from '~~/shared/utils/blog-post'
import type {
  BlogDocumentBody,
  BlogMinimarkNode,
} from '~~/shared/utils/blog-document'

export interface BlogContentDoc {
  path: string
  title: string
  description: string
  author: string
  language: string
  tags: string[]
  date: string | null
  updatedAt: string | null
  draft: boolean
  published: boolean
  image?: string
  rawbody: string
  /** Parsed body (minimark), rendered by <ContentRenderer>. */
  body?: BlogDocumentBody
}

export const slugFromPath = (path: string): string =>
  path.split('/').filter(Boolean).pop() ?? path

const toEpochMs = (value: string | null): number | null => {
  if (!value) {
    return null
  }
  const parsed = Date.parse(value)
  return Number.isNaN(parsed) ? null : parsed
}

/**
 * Markdown source files reference their inline images by filename only (e.g. `![](tv-planet.jpeg)`),
 * relative to the image folder exported alongside the post rather than to the rendered `/blog/<slug>`
 * route. Left as-is, the browser resolves them against the page URL and requests `/blog/<file>`,
 * which hits the `[slug].vue` catch-all instead of the image. Absolute URLs, already-rooted paths
 * (starting with a single `/`), other URI schemes (`data:`, `mailto:`, …) and fragment-only
 * references (`#…`) are left untouched.
 */
const resolveRelativeSrc = (src: string, slug: string): string =>
  src.startsWith('/') || src.startsWith('#') || /^[a-z][a-z0-9+.-]*:/i.test(src)
    ? src
    : `/images/blog/${slug}/${src}`

/** Posts in the language of the edition of the host: a post is never shown in another language. */
async function queryBlogDocs(
  event: H3Event,
  includeDrafts: boolean
): Promise<BlogContentDoc[]> {
  const { headers } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host
  )
  const language = getEditionLanguage(edition)
  const all = (await queryCollection(event, 'blog').all()) as unknown as Array<
    BlogContentDoc & { path: string }
  >
  return all
    .filter(
      doc =>
        doc.language === language &&
        doc.published &&
        (includeDrafts || !doc.draft)
    )
    .sort((a, b) => (toEpochMs(b.date) ?? 0) - (toEpochMs(a.date) ?? 0))
}

/**
 * All published, non-draft posts from the `blog` Nuxt Content collection, newest first -- the same
 * ordering BlogService.updateBlogPosts() used (sorted by creation date descending). Every listing
 * (articles, tags, RSS, sitemap) goes through it, so a draft never appears in one.
 */
export async function listBlogDocs(event: H3Event): Promise<BlogContentDoc[]> {
  return queryBlogDocs(event, false)
}

export interface FindBlogDocOptions {
  /**
   * Also return a `draft: true` post, so that it can be reviewed at its URL. Only the article route
   * sets it, from the `blogShowDrafts` runtime config (NUXT_BLOG_SHOW_DRAFTS=true on beta).
   * A post with `published: false` is never returned.
   */
  includeDrafts?: boolean
}

export async function findBlogDocBySlug(
  event: H3Event,
  slug: string,
  { includeDrafts = false }: FindBlogDocOptions = {}
): Promise<BlogContentDoc | null> {
  const docs = await queryBlogDocs(event, includeDrafts)
  return docs.find(doc => slugFromPath(doc.path) === slug) ?? null
}

/** Listing item: the metadata of a post, without its body (the list never needed it). */
export const toBlogPostDto = (doc: BlogContentDoc): BlogPost => ({
  url: slugFromPath(doc.path),
  title: doc.title,
  author: doc.author,
  summary: doc.description,
  category: doc.tags,
  image: doc.image,
  createdMs: toEpochMs(doc.date) ?? undefined,
  modifiedMs: toEpochMs(doc.updatedAt) ?? undefined,
})

/**
 * Resolves the relative image paths of the parsed body (images and `::figure` blocks) under
 * /images/blog/{slug}/.
 */
function prepareDocumentNode(
  node: BlogMinimarkNode,
  slug: string
): BlogMinimarkNode {
  if (typeof node === 'string' || !Array.isArray(node)) {
    return node
  }
  const [tag, props, ...children] = node
  const nextProps =
    (tag === 'img' || tag === 'figure') && typeof props?.src === 'string'
      ? { ...props, src: resolveRelativeSrc(props.src, slug) }
      : props
  return [
    tag,
    nextProps,
    ...children.map(child => prepareDocumentNode(child, slug)),
  ]
}

/**
 * The post with its parsed body (minimark), rendered by <ContentRenderer>: the metadata of
 * toBlogPostDto and `document.body`, no HTML string.
 */
export function toBlogArticleDto(doc: BlogContentDoc): BlogArticleDto {
  const meta = toBlogPostDto(doc)
  const body: BlogDocumentBody = {
    type: 'minimark',
    value: (doc.body?.value ?? []).map(node =>
      prepareDocumentNode(node, meta.url!)
    ),
    ...(doc.body?.toc ? { toc: doc.body.toc } : {}),
  }
  return { ...meta, document: { body } }
}

export interface BlogSitemapUrl {
  loc: string
  lastmod?: string
}

/**
 * Maps a blog doc to the shape @nuxtjs/sitemap expects for a source entry -- see
 * server/plugins/sitemap-blog-posts.ts. `updatedAt` wins over `date` for `lastmod`: it is the last
 * significant change of the article, never a bulk or tooling edit (docs/markdown-mapping.md,
 * "Blog dates"). The RSS feed only uses `date`.
 */
export function blogDocToSitemapUrl(doc: BlogContentDoc): BlogSitemapUrl {
  return {
    loc: `/blog/${slugFromPath(doc.path)}`,
    lastmod: doc.updatedAt ?? doc.date ?? undefined,
  }
}

export function toBlogTagDtos(docs: BlogContentDoc[]): BlogTag[] {
  const counts = new Map<string, number>()
  for (const doc of docs) {
    for (const tag of doc.tags) {
      counts.set(tag, (counts.get(tag) ?? 0) + 1)
    }
  }
  return Array.from(counts, ([name, count]) => ({ name, count }))
}
