import type { BlogTocEntry } from './blog-toc'

/**
 * Body of a `blog` collection document as Nuxt Content stores it (minimark): each element is
 * `[tag, props, ...children]`, each text a string. Served by /api/blog/documents/{slug} and
 * rendered by <ContentRenderer> when `runtimeConfig.public.blogMdcRenderer` is on (GOU-3260).
 */
export type BlogMinimarkNode =
  string | [string, Record<string, unknown>, ...BlogMinimarkNode[]]

export interface BlogDocumentTocLink {
  id: string
  depth: number
  text: string
  children?: BlogDocumentTocLink[]
}

export interface BlogDocumentBody {
  type: 'minimark'
  value: BlogMinimarkNode[]
  toc?: { links?: BlogDocumentTocLink[] }
}

export interface BlogArticleDocument {
  body: BlogDocumentBody
}

const collectText = (node: BlogMinimarkNode, out: string[]): void => {
  if (typeof node === 'string') {
    out.push(node)
    return
  }
  if (!Array.isArray(node)) {
    return
  }
  for (const child of node.slice(2) as BlogMinimarkNode[]) {
    collectText(child, out)
  }
}

/**
 * Visible text of the body, words separated by single spaces. Every element boundary counts as a
 * space, as the HTML chain's `replace(/<[^>]*>/g, ' ')` does, so the reading time and the
 * description fallback stay those of the markdown-it chain.
 */
export function blogDocumentText(body?: BlogDocumentBody | null): string {
  const out: string[] = []
  for (const node of body?.value ?? []) {
    collectText(node, out)
  }
  return out.join(' ').replace(/\s+/g, ' ').trim()
}

/** H2 entries of the document's `toc`, the headings the HTML chain lists (`extractBlogToc`). */
export function blogDocumentToc(
  body?: BlogDocumentBody | null
): BlogTocEntry[] {
  const entries: BlogTocEntry[] = []
  const visit = (links: BlogDocumentTocLink[] = []) => {
    for (const link of links) {
      const label = link.text?.replace(/\s+/g, ' ').trim()
      if (link.depth === 2 && link.id && label) {
        entries.push({ id: link.id, label })
      }
      visit(link.children)
    }
  }
  visit(body?.toc?.links)
  return entries
}
