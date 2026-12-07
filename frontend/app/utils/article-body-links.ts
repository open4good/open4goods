import { withAffiliationContent } from '~/utils/_product-pricing'

const CONTRIB_PREFIX = '/contrib/'
/** Last path segment with an extension (`/fiche.pdf`): a file, not a page. */
const FILE_PATH = /\.[a-z0-9]+$/i

type LinkClick = Pick<
  MouseEvent,
  | 'button'
  | 'ctrlKey'
  | 'metaKey'
  | 'shiftKey'
  | 'altKey'
  | 'defaultPrevented'
  | 'target'
>

/**
 * Route to open with the router when a click on a link of an article body
 * (rendered by `v-html`, so a plain `<a>`) would reload the whole page
 * (GOU-3785). A full reload loses the in-memory article kept for offer
 * attribution (`useAffiliationContentPath`, GOU-1829). Returns null when the
 * browser must handle the click: modifier key or other button, `target`,
 * `download`, other origin, `/contrib/` offer link, file, or anchor on the
 * same page.
 */
export const articleBodyLinkRoute = (
  event: LinkClick,
  location: Pick<Location, 'href' | 'origin' | 'pathname' | 'search'>
): string | null => {
  if (
    event.defaultPrevented ||
    event.button !== 0 ||
    event.ctrlKey ||
    event.metaKey ||
    event.shiftKey ||
    event.altKey
  ) {
    return null
  }

  const target = event.target as Element | null
  const anchor = target?.closest?.('a[href]')
  if (
    !anchor ||
    anchor.hasAttribute('download') ||
    (anchor.getAttribute('target') ?? '_self') !== '_self'
  ) {
    return null
  }

  let url: URL
  try {
    url = new URL(anchor.getAttribute('href') ?? '', location.href)
  } catch {
    return null
  }

  if (
    url.origin !== location.origin ||
    url.pathname.startsWith(CONTRIB_PREFIX) ||
    FILE_PATH.test(url.pathname) ||
    (url.pathname === location.pathname &&
      url.search === location.search &&
      url.hash)
  ) {
    return null
  }

  return `${url.pathname}${url.search}${url.hash}`
}

/**
 * Adds `?from=<article path>` to the `/contrib/` offer links of an article
 * body (GOU-3785). Client only, after hydration: the server HTML keeps the
 * bare link, so the hydrated `href` never differs from it.
 */
export const decorateContribLinks = (
  root: ParentNode,
  contentPath: string | null
) => {
  root
    .querySelectorAll<HTMLAnchorElement>(`a[href^="${CONTRIB_PREFIX}"]`)
    .forEach(anchor => {
      const href = anchor.getAttribute('href')
      const decorated = withAffiliationContent(href, contentPath)
      if (decorated && decorated !== href) {
        anchor.setAttribute('href', decorated)
      }
    })
}
