// PROTOTYPE GOU-4526, NOT FOR MERGE. Places the "top rated" inset of DA lot 3 right after the
// standfirst of an article or a guide: the first top-level paragraph of the minimark body.
import type { BlogMinimarkNode } from './blog-document'

export const TOP_RATED_INSET_TAG = 'top-rated-inset'

type MinimarkElement = [string, Record<string, unknown>, ...BlogMinimarkNode[]]

const isElement = (node: unknown): node is MinimarkElement =>
  Array.isArray(node) && typeof node[0] === 'string'

/**
 * Body nodes with `inset` inserted after the first top-level `p` (the standfirst). Without a
 * top-level paragraph the body is returned unchanged: no inset.
 */
export const insertAfterStandfirst = (
  nodes: readonly BlogMinimarkNode[],
  inset: MinimarkElement
): BlogMinimarkNode[] => {
  const index = nodes.findIndex(node => isElement(node) && node[0] === 'p')
  if (index < 0) {
    return [...nodes]
  }
  return [...nodes.slice(0, index + 1), inset, ...nodes.slice(index + 1)]
}

/**
 * Vertical of an article: the `vertical` of its first `::guide-product-grid` widget, a validated
 * vertical id. The front matter `tags` are French slugs (`fours`, `tv`), not vertical ids.
 */
export const firstWidgetVertical = (
  nodes: readonly BlogMinimarkNode[]
): string | null => {
  for (const node of nodes) {
    if (!isElement(node)) {
      continue
    }
    if (node[0] === 'guide-product-grid') {
      const vertical = `${node[1]?.vertical ?? ''}`.trim()
      if (vertical) {
        return vertical
      }
    }
    const nested = firstWidgetVertical(node.slice(2) as BlogMinimarkNode[])
    if (nested) {
      return nested
    }
  }
  return null
}

export const topRatedInsetNode = (props: {
  vertical: string
  variant: string
  pagetype: 'article' | 'guide'
  categorytitle?: string | null
}): MinimarkElement => [
  TOP_RATED_INSET_TAG,
  Object.fromEntries(
    Object.entries(props).filter(([, value]) => value !== undefined && value !== null)
  ),
]
