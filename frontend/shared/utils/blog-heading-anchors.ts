import type {
  BlogDocumentBody,
  BlogDocumentTocLink,
  BlogMinimarkNode,
} from './blog-document'

/**
 * Anchors of the blog headings, shared by both chains (GOU-3388): the markdown-it plugin of
 * server/utils/blog-content.ts (flag off) and the `content:file:afterParse` hook of
 * nuxt.config.ts, which rewrites the ids MDC gives the parsed body (flag on). These ids are
 * public URLs (`/blog/<slug>#<id>`), indexed and shared: both chains must produce the same ones.
 *
 * Kept free of Nuxt imports: nuxt.config.ts loads it at build time.
 */

/** Lowercase, accent-free, hyphenated slug of a heading text ("Qu'est-ce que l'IA ?" -> "qu-est-ce-que-l-ia"). */
export function slugifyHeading(text: string): string {
  return (
    text
      .normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '') || 'section'
  )
}

/** Only H2 and H3 carry an anchor. */
export const ANCHORED_HEADING_TAGS = new Set(['h2', 'h3'])

/**
 * Id of each anchored heading of one article, in document order: the slug of its text, `-2`,
 * `-3`… when already used. Null for a heading without text, which gets no id.
 */
export function createHeadingIdAllocator(): (text: string) => string | null {
  const used = new Set<string>()
  return text => {
    if (!text.trim()) {
      return null
    }
    const base = slugifyHeading(text)
    let id = base
    for (let n = 2; used.has(id); n++) {
      id = `${base}-${n}`
    }
    used.add(id)
    return id
  }
}

const nodeText = (node: BlogMinimarkNode): string =>
  typeof node === 'string'
    ? node
    : (node.slice(2) as BlogMinimarkNode[]).map(nodeText).join('')

/**
 * Gives the headings of a parsed blog body (minimark) the ids of the markdown-it chain, and the
 * same ids to its `toc`. MDC keeps accents and emoji, drops apostrophes and puts `_` before a
 * leading digit (`compileHast` of @nuxtjs/mdc, even on an id set by a rehype plugin), hence a
 * pass on the parsed body. H2/H3 get the slug of their text; other headings lose their id, as
 * markdown-it gives them none. Mutates the body.
 */
export function applyBlogHeadingAnchors(body: BlogDocumentBody): void {
  const nextId = createHeadingIdAllocator()
  // MDC ids are not unique once normalised (`a - b` and `a b`): toc links are matched in order.
  const renamed: { from: unknown; to: string | null; used: boolean }[] = []
  const visit = (node: BlogMinimarkNode) => {
    if (typeof node === 'string' || !Array.isArray(node)) {
      return
    }
    const [tag, props] = node
    if (/^h[1-6]$/.test(tag) && props) {
      const id = ANCHORED_HEADING_TAGS.has(tag) ? nextId(nodeText(node)) : null
      renamed.push({ from: props.id, to: id, used: false })
      if (id) {
        props.id = id
      } else {
        delete props.id
      }
      return
    }
    for (const child of node.slice(2) as BlogMinimarkNode[]) {
      visit(child)
    }
  }
  for (const node of body.value ?? []) {
    visit(node)
  }
  const relink = (links: BlogDocumentTocLink[]): BlogDocumentTocLink[] =>
    links.flatMap(link => {
      const entry = renamed.find(r => !r.used && r.from === link.id)
      if (entry) {
        entry.used = true
      }
      const children = link.children && relink(link.children)
      if (!entry?.to) {
        // Heading without anchor: its children move up, as in the markdown-it chain's toc.
        return children ?? []
      }
      return [{ ...link, id: entry.to, ...(children ? { children } : {}) }]
    })
  if (body.toc?.links) {
    body.toc.links = relink(body.toc.links)
  }
}
