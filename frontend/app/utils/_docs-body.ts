/**
 * Body and table of contents of a Nuxt Content page, as rendered by `DocsPageRenderer` (GOU-3993).
 */

export type DocsTocEntry = {
  id: string
  text: string
  depth: number
}

type TocLink = {
  id?: string
  text?: string
  depth?: number
  children?: TocLink[]
}

type MinimarkNode = string | [string, Record<string, unknown>, ...unknown[]]
type AstNode = { type?: string; tag?: string; children?: unknown[] }

const isMinimarkElement = (
  node: unknown
): node is [string, Record<string, unknown>, ...unknown[]] =>
  Array.isArray(node) && typeof node[0] === 'string'

/**
 * Top-level nodes without the first `h1` (the page header already renders the document title as
 * the single `<h1>`), any later top-level `h1` turned into an `h2`.
 */
const dropTitleHeading = <T>(
  nodes: T[],
  isH1: (node: T) => boolean,
  toH2: (node: T) => T
): T[] => {
  let titleDropped = false

  return nodes.flatMap(node => {
    if (!isH1(node)) {
      return [node]
    }
    if (!titleDropped) {
      titleDropped = true
      return []
    }
    return [toH2(node)]
  })
}

/**
 * Body of a document without its Markdown title heading: the `# Title` line that starts most
 * files of `docs/` repeats the title rendered by the page header (two `<h1>`). Works on the
 * `minimark` body stored by Nuxt Content and on the MDC tree (`children`). Returns the body
 * unchanged when it has no top-level `h1`.
 */
export const withoutTitleHeading = <T>(body: T): T => {
  if (!body || typeof body !== 'object') {
    return body
  }

  const record = body as Record<string, unknown>

  if (Array.isArray(record.value)) {
    const value = record.value as MinimarkNode[]
    const filtered = dropTitleHeading(
      value,
      node => isMinimarkElement(node) && node[0] === 'h1',
      node => {
        const [, props, ...children] = node as [
          string,
          Record<string, unknown>,
          ...unknown[],
        ]
        return ['h2', props, ...children] as MinimarkNode
      }
    )
    return { ...record, value: filtered } as T
  }

  if (Array.isArray(record.children)) {
    const children = record.children as AstNode[]
    const filtered = dropTitleHeading(
      children,
      node => node?.type === 'element' && node.tag === 'h1',
      node => ({ ...node, tag: 'h2' })
    )
    return { ...record, children: filtered } as T
  }

  return body
}

/**
 * Flat list of the headings of `body.toc` up to `maxDepth`. Nuxt Content nests `h3` links under
 * their `h2` and names the label `text`: reading `title` or the top level only rendered an empty
 * table of contents.
 */
export const flattenDocsToc = (
  body: unknown,
  maxDepth: number
): DocsTocEntry[] => {
  const links = (body as { toc?: { links?: TocLink[] } } | null | undefined)
    ?.toc?.links

  const entries: DocsTocEntry[] = []
  const visit = (items: TocLink[] | undefined) => {
    items?.forEach(item => {
      const text = item.text?.trim()
      if (item.id && text && (item.depth ?? 0) <= maxDepth) {
        entries.push({ id: item.id, text, depth: item.depth ?? 2 })
      }
      visit(item.children)
    })
  }
  visit(links)

  return entries
}
