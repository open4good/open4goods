export interface BlogTocEntry {
  id: string
  label: string
}

/** Minimum number of H2 for an article to get a table of contents (GOU-3075). */
export const BLOG_TOC_MIN_HEADINGS = 3

const HEADING_PATTERN = /<h2\b([^>]*)>([\s\S]*?)<\/h2>/gi
const ID_PATTERN = /\bid\s*=\s*(?:"([^"]+)"|'([^']+)')/i

const decodeEntities = (text: string): string =>
  text
    .replace(/&#(\d+);/g, (_, code: string) =>
      String.fromCodePoint(Number(code))
    )
    .replace(/&#x([0-9a-f]+);/gi, (_, code: string) =>
      String.fromCodePoint(Number.parseInt(code, 16))
    )
    .replace(/&nbsp;/g, ' ')
    .replace(/&quot;/g, '"')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&')

/** Removes tags until none is left, so nested fragments cannot rebuild one. */
const stripTags = (html: string): string => {
  let text = html
  let previous: string
  do {
    previous = text
    text = text.replace(/<[^>]*>/g, '')
  } while (text !== previous)
  return text
}

/**
 * Table of contents of a blog body: its H2 that carry an `id` (set by
 * `server/utils/blog-content.ts`), in order. Works on the HTML string, so the
 * server renders it with the page.
 */
export function extractBlogToc(html: string): BlogTocEntry[] {
  const entries: BlogTocEntry[] = []
  for (const match of html.matchAll(HEADING_PATTERN)) {
    const idMatch = ID_PATTERN.exec(match[1] ?? '')
    const id = idMatch?.[1] ?? idMatch?.[2]
    const label = decodeEntities(stripTags(match[2] ?? ''))
      .replace(/\s+/g, ' ')
      .trim()
    if (id && label) {
      entries.push({ id, label })
    }
  }
  return entries
}
