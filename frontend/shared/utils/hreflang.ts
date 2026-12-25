import {
  DEFAULT_EDITION,
  EDITIONS,
  getEditionOrigin,
  isEdition,
  isEditionLive,
  type Edition,
} from './editions'
import { resolveEcoscorePath } from './localized-routes'

/** Path of one page in the editions where it exists and is indexable. */
export type EditionPaths = Partial<Record<Edition, string>>

/** A type, not an interface: `useHead` accepts only the former. */
export type HreflangLink = {
  rel: 'alternate'
  hreflang: Edition | 'x-default'
  href: string
}

/**
 * hreflang links of a page (ADR 0025, section 7), the only place that builds them. An edition that is closed or has no
 * host is left out. Each edition computes the same list from the same paths, so the links are reciprocal; a page alone
 * in its cluster, or not in it, has none. `x-default` is the page of the default edition.
 */
export const buildHreflangLinks = (
  paths: EditionPaths,
  currentEdition: Edition
): HreflangLink[] => {
  const links = (Object.keys(EDITIONS) as Edition[]).flatMap(edition => {
    const path = paths[edition]
    const origin = isEditionLive(edition) ? getEditionOrigin(edition) : null

    return path && origin
      ? [
          {
            rel: 'alternate' as const,
            hreflang: edition,
            href: new URL(path, origin).toString(),
          },
        ]
      : []
  })

  if (
    links.length < 2 ||
    !links.some(({ hreflang }) => hreflang === currentEdition)
  ) {
    return []
  }

  const fallback = links.find(({ hreflang }) => hreflang === DEFAULT_EDITION)

  return fallback
    ? [...links, { ...fallback, hreflang: 'x-default' as const }]
    : links
}

/**
 * Paths of the `alternates` of a front-api DTO (edition tag to absolute URL). Only the path is kept: the domain comes
 * from the host map, as the one of the static pages.
 */
export const toEditionPaths = (
  alternates: Record<string, string> | null | undefined
): EditionPaths =>
  Object.fromEntries(
    Object.entries(alternates ?? {})
      .filter(([tag, url]) => isEdition(tag) && URL.canParse(url))
      .map(([tag, url]) => [tag, new URL(url).pathname])
  )

/** {@link toEditionPaths} of the methodology page of a category, from the `alternates` of the category. */
export const resolveEcoscorePaths = (
  alternates: Record<string, string> | null | undefined
): EditionPaths =>
  Object.fromEntries(
    Object.entries(toEditionPaths(alternates)).map(([tag, path]) => [
      tag,
      resolveEcoscorePath(path, tag) ?? undefined,
    ])
  )
