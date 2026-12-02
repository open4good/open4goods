import type { H3Event } from 'h3'
import MarkdownIt from 'markdown-it'
import { queryCollection } from '@nuxt/content/server'

import type { BlogPostDto, BlogTagDto } from '~~/shared/api-client'
import type {
  BlogArticleDocument,
  BlogDocumentBody,
  BlogMinimarkNode,
} from '~~/shared/utils/blog-document'
import {
  ANCHORED_HEADING_TAGS,
  createHeadingIdAllocator,
} from '~~/shared/utils/blog-heading-anchors'
import {
  PRODUCT_WIDGET_DIRECTIVE,
  parseProductWidgetAttributes,
  renderProductWidgetMarker,
  TV_CALCULATOR_DIRECTIVE,
  parseTvSizeCalculatorAttributes,
  renderTvSizeCalculatorMarker,
  type BlogProductWidget,
  type BlogTvSizeCalculator,
} from '~~/shared/utils/blog-product-widget'
import frFR from '~~/i18n/locales/fr-FR.json'

/**
 * Block rule for the `::guide-product-grid{…}` directive (same syntax as the guides, see
 * docs/markdown-mapping.md). It takes the directive line and its optional closing `::` line, and
 * emits a `product_widget` token holding the validated values (null when invalid: nothing is
 * rendered). Any other line, including a malformed directive, stays ordinary Markdown.
 */
function productWidgetPlugin(md: MarkdownIt): void {
  const directives = [
    {
      rule: 'product_widget',
      pattern: PRODUCT_WIDGET_DIRECTIVE,
      parse: (attributes: string) => parseProductWidgetAttributes(attributes),
      render: (meta: unknown) =>
        renderProductWidgetMarker(meta as BlogProductWidget),
    },
    {
      // `::tv-size-calculator{…}` (GOU-2713), never invalid: bad values fall back to the defaults.
      rule: 'tv_size_calculator',
      pattern: TV_CALCULATOR_DIRECTIVE,
      parse: (attributes: string) =>
        parseTvSizeCalculatorAttributes(attributes),
      render: (meta: unknown) =>
        renderTvSizeCalculatorMarker(meta as BlogTvSizeCalculator),
    },
    {
      // `::nudger-assistant` (GOU-3262) renders the `[assistant]` marker TheArticle.vue splits on.
      rule: 'nudger_assistant',
      pattern: /^::nudger-assistant(?:\{\})?\s*$/,
      parse: () => ({}),
      render: () => '[assistant]',
    },
  ]
  for (const { rule, pattern, parse, render } of directives) {
    md.block.ruler.before(
      'paragraph',
      rule,
      (state, startLine, endLine, silent) => {
        if (state.sCount[startLine]! - state.blkIndent >= 4) {
          return false
        }
        const lineText = (line: number) =>
          state.src.slice(
            state.bMarks[line]! + state.tShift[line]!,
            state.eMarks[line]
          )
        const match = pattern.exec(lineText(startLine))
        if (!match) {
          return false
        }
        if (silent) {
          return true
        }
        let nextLine = startLine + 1
        if (nextLine < endLine && /^::\s*$/.test(lineText(nextLine))) {
          nextLine += 1
        }
        const token = state.push(rule, '', 0)
        token.block = true
        token.map = [startLine, nextLine]
        token.meta = parse(match[1] ?? '')
        state.line = nextLine
        return true
      },
      { alt: ['paragraph', 'reference', 'blockquote', 'list'] }
    )
    md.renderer.rules[rule] = (tokens, idx) => {
      const meta = tokens[idx]?.meta
      return meta ? `${render(meta)}\n` : ''
    }
  }
}

const labels = frFR.docs.blocks
const CONTENT_BLOCK_OPEN = /^::(key-takeaways|our-pick)\s*$/
const KEY_FIGURE_DIRECTIVE = /^::key-figure\{([^}]*)\}\s*$/

/**
 * HTML chain of the text blocks rendered by KeyTakeaways, OurPick and KeyFigure with the MDC chain
 * (GOU-3263), in plain Markdown: `::key-takeaways` becomes a bold "À retenir" paragraph followed by
 * its list, `::our-pick` a bold "Notre choix" paragraph followed by its text and the affiliation
 * disclosure, `::key-figure{…}` a paragraph. No heading: the MDC chain renders a framed box, without
 * anchor nor table of contents entry, and both chains must give the same anchors (GOU-3388).
 * The closing `::` of an open block is dropped. Removed with markdown-it (plan GOU-3068, PR 7).
 */
function contentBlocksPlugin(md: MarkdownIt): void {
  md.block.ruler.before(
    'paragraph',
    'content_blocks',
    (state, startLine, _endLine, silent) => {
      if (state.sCount[startLine]! - state.blkIndent >= 4) {
        return false
      }
      const lineText = (line: number) =>
        state.src.slice(
          state.bMarks[line]! + state.tShift[line]!,
          state.eMarks[line]
        )
      const env = state.env as { openContentBlocks?: string[] }
      const open = (env.openContentBlocks ??= [])
      const line = lineText(startLine)
      const block = CONTENT_BLOCK_OPEN.exec(line)?.[1]
      const figure = KEY_FIGURE_DIRECTIVE.exec(line)?.[1]
      const closing = /^::\s*$/.test(line) && open.length > 0
      if (!block && figure === undefined && !closing) {
        return false
      }
      if (silent) {
        return true
      }
      const push = (content: string) => {
        state.push('paragraph_open', 'p', 1).map = [startLine, startLine + 1]
        const inline = state.push('inline', '', 0)
        inline.content = content
        inline.map = [startLine, startLine + 1]
        inline.children = []
        state.push('paragraph_close', 'p', -1)
      }
      const escape = (text: string) => text.replace(/[\\`*_[\]<>]/g, '\\$&')
      let nextLine = startLine + 1
      if (block === 'key-takeaways') {
        open.push(block)
        push(`**${escape(labels.keyTakeaways.title)}**`)
      } else if (block === 'our-pick') {
        open.push(block)
        push(`**${escape(labels.ourPick.title)}**`)
      } else if (figure !== undefined) {
        const attrs: Record<string, string> = {}
        for (const [, key, value] of figure.matchAll(/([a-z]+)="([^"]*)"/g)) {
          attrs[key!] = value!
        }
        const source = [attrs.source, attrs.date].filter(Boolean).join(', ')
        const parts = [
          `**${escape(attrs.value ?? '')}**`,
          escape(attrs.label ?? ''),
          source
            ? `(${escape(labels.keyFigure.source.replace('{source}', source))})`
            : '',
        ]
        if (attrs.value) {
          push(parts.filter(Boolean).join(' '))
        }
        if (nextLine < state.lineMax && /^::\s*$/.test(lineText(nextLine))) {
          nextLine += 1
        }
      } else if (open.pop() === 'our-pick') {
        push(escape(labels.ourPick.affiliation))
      }
      state.line = nextLine
      return true
    },
    { alt: ['paragraph', 'reference', 'blockquote', 'list'] }
  )
}

/**
 * Adds a stable `id` to every H2/H3 (slug of its text, unique within the article: `-2`, `-3`… on
 * duplicates; same ids as the MDC chain, shared/utils/blog-heading-anchors.ts) and turns a
 * paragraph holding only a titled image (`![alt](src "Légende")`) into
 * `<figure><img><figcaption>Légende</figcaption></figure>`. An image without title is unchanged.
 */
function headingAnchorAndFigurePlugin(md: MarkdownIt): void {
  md.core.ruler.push('blog_anchors_and_figures', state => {
    const nextId = createHeadingIdAllocator()
    const tokens = state.tokens
    for (let i = 0; i < tokens.length; i++) {
      const token = tokens[i]!
      if (
        token.type === 'heading_open' &&
        ANCHORED_HEADING_TAGS.has(token.tag)
      ) {
        const text = (tokens[i + 1]?.children ?? [])
          .filter(
            child => child.type === 'text' || child.type === 'code_inline'
          )
          .map(child => child.content)
          .join('')
        const id = nextId(text)
        if (id) {
          token.attrSet('id', id)
        }
      } else if (token.type === 'paragraph_open') {
        const inline = tokens[i + 1]
        const close = tokens[i + 2]
        const children = inline?.children ?? []
        const image = children[0]
        if (
          close?.type === 'paragraph_close' &&
          children.length === 1 &&
          image?.type === 'image' &&
          image.attrGet('title')
        ) {
          image.meta = { caption: image.attrGet('title') }
          image.attrs = (image.attrs ?? []).filter(([name]) => name !== 'title')
          token.tag = 'figure'
          close.tag = 'figure'
        }
      }
    }
  })
  const defaultImage =
    md.renderer.rules.image ??
    ((tokens, idx, options, _env, self) =>
      self.renderToken(tokens, idx, options))
  md.renderer.rules.image = (tokens, idx, options, env, self) => {
    const html = defaultImage(tokens, idx, options, env, self)
    const caption = tokens[idx]?.meta?.caption as string | undefined
    return caption
      ? `${html}<figcaption>${md.utils.escapeHtml(caption)}</figcaption>`
      : html
  }
}

const markdown = new MarkdownIt({ html: false, linkify: true })
  .use(productWidgetPlugin)
  .use(contentBlocksPlugin)
  .use(headingAnchorAndFigurePlugin)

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
  /** Parsed body (minimark), rendered by <ContentRenderer> behind `blogMdcRenderer`. */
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
export function resolveRelativeImageSrc(html: string, slug: string): string {
  return html.replace(
    /(<img[^>]*\ssrc=")([^"]+)(")/g,
    (_match, prefix: string, src: string, suffix: string) =>
      `${prefix}${resolveRelativeSrc(src, slug)}${suffix}`
  )
}

const resolveRelativeSrc = (src: string, slug: string): string =>
  src.startsWith('/') || src.startsWith('#') || /^[a-z][a-z0-9+.-]*:/i.test(src)
    ? src
    : `/images/blog/${slug}/${src}`

/**
 * Renders a post's Markdown body to the sanitizer-ready HTML string BlogPostDto.body has always
 * carried. Rendered from the collection's `rawbody` (the source file as stored in the content
 * database) rather than its parsed AST -- the AST is shaped for <ContentRenderer>, not for producing
 * a plain HTML string. The only component a post can hold is the product widget directive, handled
 * by productWidgetPlugin above, so MDC's renderer is not needed. Never read content/ from disk: the deployed .output bundle
 * ships without it. The `::nudger-assistant` directive renders the `[assistant]` marker; the former
 * bare `[assistant]` paragraph, still accepted, is unwrapped from the `<p>` markdown-it puts around it, so TheArticle.vue's
 * `content.split('[assistant]')` still finds a clean split point.
 */
function renderBody(raw: string, slug: string): string {
  const body = raw.replace(/^---\n[\s\S]*?\n---\n/, '')
  const rendered = markdown
    .render(body)
    .replace('<p>[assistant]</p>', '[assistant]')
  return resolveRelativeImageSrc(rendered, slug)
}

/**
 * BlogPostDto plus `draft`, set only when a draft is served for review (see findBlogDocBySlug).
 * The generated BlogPostDto mirrors front-api and has no such field.
 */
export type BlogArticleDto = BlogPostDto & { draft?: boolean }

async function queryBlogDocs(
  event: H3Event,
  includeDrafts: boolean
): Promise<BlogContentDoc[]> {
  const all = (await queryCollection(event, 'blog').all()) as unknown as Array<
    BlogContentDoc & { path: string }
  >
  return all
    .filter(doc => doc.published && (includeDrafts || !doc.draft))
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

const toBlogPostMeta = (doc: BlogContentDoc): Omit<BlogPostDto, 'body'> => ({
  url: slugFromPath(doc.path),
  title: doc.title,
  author: doc.author,
  summary: doc.description,
  category: doc.tags,
  image: doc.image,
  createdMs: toEpochMs(doc.date) ?? undefined,
  modifiedMs: toEpochMs(doc.updatedAt) ?? undefined,
})

export async function toBlogPostDto(doc: BlogContentDoc): Promise<BlogPostDto> {
  const meta = toBlogPostMeta(doc)
  return { ...meta, body: renderBody(doc.rawbody, meta.url!) }
}

/**
 * The former `[assistant]` marker: plain text, or the `<span>` MDC parses `[assistant]` into.
 */
const isAssistantMarker = (node: BlogMinimarkNode): boolean =>
  node === '[assistant]' ||
  (Array.isArray(node) &&
    node[0] === 'span' &&
    node.length === 3 &&
    node[2] === 'assistant')

/**
 * Applies to the parsed body what renderBody applies to the HTML string: relative image paths
 * (images and `::figure` blocks) are resolved under /images/blog/{slug}/ and the former `[assistant]` paragraph becomes a `nudger-assistant`
 * element, as the `::nudger-assistant` directive already is, rendered in its place by the blog
 * component map.
 */
function prepareDocumentNode(
  node: BlogMinimarkNode,
  slug: string
): BlogMinimarkNode {
  if (typeof node === 'string' || !Array.isArray(node)) {
    return node
  }
  const [tag, props, ...children] = node
  if (tag === 'p' && children.length === 1 && isAssistantMarker(children[0]!)) {
    return ['nudger-assistant', {}]
  }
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
 * The post with its parsed body instead of the HTML string (`runtimeConfig.public.blogMdcRenderer`,
 * GOU-3260): same metadata as toBlogPostDto, `document.body` rendered by <ContentRenderer>.
 */
export type BlogArticleDocumentDto = Omit<BlogArticleDto, 'body'> & {
  document: BlogArticleDocument
}

export function toBlogArticleDocumentDto(
  doc: BlogContentDoc
): BlogArticleDocumentDto {
  const meta = toBlogPostMeta(doc)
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
 * server/plugins/sitemap-blog-posts.ts. `updatedAt` wins over `date` for `lastmod` since it
 * reflects the last real edit, matching rss.get.ts's own preference order for freshness signals.
 */
export function blogDocToSitemapUrl(doc: BlogContentDoc): BlogSitemapUrl {
  return {
    loc: `/blog/${slugFromPath(doc.path)}`,
    lastmod: doc.updatedAt ?? doc.date ?? undefined,
  }
}

export function toBlogTagDtos(docs: BlogContentDoc[]): BlogTagDto[] {
  const counts = new Map<string, number>()
  for (const doc of docs) {
    for (const tag of doc.tags) {
      counts.set(tag, (counts.get(tag) ?? 0) + 1)
    }
  }
  return Array.from(counts, ([name, count]) => ({ name, count }))
}
