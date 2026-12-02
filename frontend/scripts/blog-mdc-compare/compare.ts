/**
 * Pure comparison of a blog article rendered with the HTML chain (flag off) and the MDC chain
 * (flag on, GOU-3068): no browser dependency, unit-tested. The browser runner that collects the
 * snapshots and screenshots (pnpm blog:mdc-compare) follows in the next PR.
 */

export interface ArticleSnapshot {
  /** HTTP status of the page, null when the navigation failed. */
  status: number | null
  /** Visible text of the article body, whitespace collapsed. */
  text: string
  headings: { level: number; id: string; text: string }[]
  links: string[]
  /** Headings that link to their own anchor (not part of `links`). */
  headingAnchors: number
  /**
   * `loaded`: the browser decoded it (complete, naturalWidth > 0). `currentSrc`: the URL it
   * requested (a <source> of a <picture>), empty while a lazy image is not requested yet.
   */
  images: { src: string; currentSrc?: string; alt: string; loaded: boolean }[]
  widgets: { name: string; empty: boolean }[]
}

export type Severity = 'bloquant' | 'attendu' | 'cosmétique'

export interface Difference {
  kind: string
  severity: Severity
  detail: string
  /** Why the difference got this severity. */
  reason: string
}

const RAW_MDC_BLOCK = /(^|\s)::[a-z][a-z-]*/
/** Whole MDC blocks printed as text, from `::name` to the closing `::`. */
const RAW_MDC_BLOCKS = /(^|\s)::[a-z][a-z-]*[^]*?\s::(?=\s|$)/g
const collapse = (s: string) => s.replace(/\s+/g, ' ').trim()

/** The article that carries about 41 % of the blog impressions: always first in the report. */
export const PRIORITY_SLUG = 'quelle-taille-de-tv-choisir-pour-son-salon'

export const orderSlugs = (slugs: string[]): string[] =>
  [...slugs].sort((a, b) =>
    a === PRIORITY_SLUG
      ? -1
      : b === PRIORITY_SLUG
        ? 1
        : a.localeCompare(b, 'fr')
  )

const SEVERITY_ORDER: Severity[] = ['bloquant', 'attendu', 'cosmétique']

/** Worst severity of a list, null when there is no difference. */
export const worstSeverity = (diffs: Difference[]): Severity | null =>
  SEVERITY_ORDER.find(s => diffs.some(d => d.severity === s)) ?? null

/** First position where both strings differ, with some context on each side. */
export const firstTextDifference = (a: string, b: string, context = 60) => {
  let i = 0
  while (i < a.length && i < b.length && a[i] === b[i]) i++
  const from = Math.max(0, i - context)
  return {
    index: i,
    off: a.slice(from, i + context),
    on: b.slice(from, i + context),
  }
}

/** Multiset difference: items of `a` missing from `b` (duplicates counted). */
const missingFrom = (a: string[], b: string[]): string[] => {
  const left = new Map<string, number>()
  for (const x of b) left.set(x, (left.get(x) ?? 0) + 1)
  const out: string[] = []
  for (const x of a) {
    const n = left.get(x) ?? 0
    if (n > 0) left.set(x, n - 1)
    else out.push(x)
  }
  return out
}

const listDifference = (
  kind: string,
  off: string[],
  on: string[],
  reason: string
): Difference[] => {
  const removed = missingFrom(off, on)
  const added = missingFrom(on, off)
  if (!removed.length && !added.length) {
    if (off.join('\n') === on.join('\n')) return []
    return [
      {
        kind,
        severity: 'bloquant',
        detail: 'same items, different order',
        reason,
      },
    ]
  }
  return [
    {
      kind,
      severity: 'bloquant',
      detail: [
        removed.length ? `only off: ${removed.join(', ')}` : '',
        added.length ? `only on: ${added.join(', ')}` : '',
      ]
        .filter(Boolean)
        .join(' ; '),
      reason,
    },
  ]
}

/** Differences between the flag-off and flag-on snapshots of one article and one viewport. */
export const compareSnapshots = (
  off: ArticleSnapshot,
  on: ArticleSnapshot
): Difference[] => {
  const diffs: Difference[] = []
  if (off.status !== on.status) {
    diffs.push({
      kind: 'status',
      severity: 'bloquant',
      detail: `off ${off.status ?? 'none'}, on ${on.status ?? 'none'}`,
      reason: 'the article is not served the same way by both chains',
    })
  }
  if (off.text !== on.text) {
    // markdown-it prints an MDC block (`::name … ::`) as text; only the MDC chain renders it.
    // The rest of the text is still compared, so a loss further down is not hidden.
    const rawBlocks = off.text.match(RAW_MDC_BLOCKS) ?? []
    const offText = collapse(off.text.replace(RAW_MDC_BLOCKS, ' '))
    if (rawBlocks.length && offText === collapse(on.text)) {
      diffs.push({
        kind: 'text',
        severity: 'attendu',
        detail: `printed raw with the flag off only: ${rawBlocks.map(b => b.trim().slice(0, 80)).join(', ')}`,
        reason:
          'the flag-off chain prints the raw MDC block, the MDC chain renders it (defect of the off chain)',
      })
    } else {
      const d = firstTextDifference(offText, collapse(on.text))
      diffs.push({
        kind: 'text',
        severity: 'bloquant',
        detail: `at ${d.index}${rawBlocks.length ? ' (raw MDC blocks removed)' : ''}: off "${d.off}" / on "${d.on}"`,
        reason: 'the reader and search engines see a different text',
      })
    }
  }
  // Ids generated by Vue useId() (`…-v-0-1-4`) follow the component tree, nobody links to them.
  const anchor = (h: ArticleSnapshot['headings'][number]) =>
    `#${h.id.replace(/-v-\d+(-\d+)*$/, '-v-*') || '(no id)'}`
  const outline = (h: ArticleSnapshot['headings'][number]) =>
    `h${h.level} ${h.text}`
  // @nuxt/image serves the same file under /_ipx/<modifiers>/<path>.
  const image = (i: ArticleSnapshot['images'][number], ipx = false) =>
    `${ipx ? i.src.replace(/^\/_ipx\/[^/]+/, '') : i.src} [alt: ${i.alt}]`
  // A heading printed raw by markdown-it (`## ::bar-chart`) is the block above, not an outline entry.
  const offHeadings = off.headings.filter(h => !RAW_MDC_BLOCK.test(h.text))
  const outlineDiffs = listDifference(
    'headings',
    offHeadings.map(outline),
    on.headings.map(outline),
    'the outline or the table of contents changes'
  )
  diffs.push(...outlineDiffs)
  if (!outlineDiffs.length) {
    diffs.push(
      ...listDifference(
        'anchors',
        offHeadings.map(anchor),
        on.headings.map(anchor),
        'shared deep links and links from other pages to these anchors break'
      )
    )
  }
  diffs.push(
    ...listDifference(
      'links',
      off.links,
      on.links,
      'a link target changes (internal linking, affiliation, SEO)'
    )
  )
  const imageDiffs = listDifference(
    'images',
    off.images.map(i => image(i, true)),
    on.images.map(i => image(i, true)),
    'an image or its alternative text changes'
  )
  diffs.push(...imageDiffs)
  const filePath = (src: string) => src.replace(/^\/_ipx\/[^/]+/, '')
  const notLoaded = (s: ArticleSnapshot) =>
    s.images.filter(i => !i.loaded).map(i => filePath(i.src))
  const lost = missingFrom(notLoaded(on), notLoaded(off))
  if (lost.length) {
    // The URL the browser asked for tells a failing variant from a lazy image never requested.
    const requested = (path: string) =>
      on.images.find(i => !i.loaded && filePath(i.src) === path)?.currentSrc
    diffs.push({
      kind: 'image-not-displayed',
      severity: 'bloquant',
      detail: `not displayed with the flag on only: ${lost
        .map(path => `${path} (${requested(path) || 'never requested'})`)
        .join(', ')}`,
      reason: 'the reader sees no image where the HTML chain shows one',
    })
  }
  const rawImageDiffs = listDifference(
    'images',
    off.images.map(i => image(i)),
    on.images.map(i => image(i)),
    ''
  )
  if (!imageDiffs.length && rawImageDiffs.length) {
    diffs.push({
      ...rawImageDiffs[0]!,
      severity: 'attendu',
      reason: 'same file and alt, served by @nuxt/image (/_ipx/)',
    })
  }
  if (off.headingAnchors !== on.headingAnchors) {
    diffs.push({
      kind: 'heading-anchors',
      severity: 'attendu',
      detail: `headings linking to their own anchor: off ${off.headingAnchors}, on ${on.headingAnchors}`,
      reason:
        'MDC prose headings link to their anchor; the anchor ids are compared above',
    })
  }
  const widgetNames = (s: ArticleSnapshot) => s.widgets.map(w => w.name)
  diffs.push(
    ...listDifference(
      'widgets',
      widgetNames(off),
      widgetNames(on),
      'a widget disappears, appears or moves'
    )
  )
  const emptyOn = on.widgets.filter(w => w.empty).map(w => w.name)
  const emptyOff = off.widgets.filter(w => w.empty).map(w => w.name)
  const newlyEmpty = missingFrom(emptyOn, emptyOff)
  if (newlyEmpty.length) {
    diffs.push({
      kind: 'empty-widget',
      severity: 'bloquant',
      detail: `empty with the flag on only: ${newlyEmpty.join(', ')}`,
      reason: 'the MDC chain loses the widget data',
    })
  }
  const emptyBoth = emptyOn.filter(n => emptyOff.includes(n))
  if (emptyBoth.length) {
    diffs.push({
      kind: 'empty-widget',
      severity: 'attendu',
      detail: `empty with both flags: ${emptyBoth.join(', ')}`,
      reason:
        'same state on both chains; product data depends on front-api (stub locally)',
    })
  }
  return diffs
}

/** Pixel difference of the body screenshots: cosmetic when the DOM checks agree. */
export const pixelDifference = (
  ratio: number,
  heights: { off: number; on: number },
  threshold: number
): Difference | null => {
  if (ratio <= threshold && heights.off === heights.on) return null
  return {
    kind: 'pixels',
    severity: 'cosmétique',
    detail: `${(ratio * 100).toFixed(2)} % of pixels differ, height off ${heights.off} px / on ${heights.on} px`,
    reason:
      'rendering only (spacing, wrapping); text, links, images and widgets are compared separately',
  }
}
