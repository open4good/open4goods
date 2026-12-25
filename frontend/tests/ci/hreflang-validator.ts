import { EDITIONS } from '../../shared/utils/editions'

/** What a crawler reads of a page for hreflang. */
export interface CrawledPage {
  /** Public address of the page: `https://nudger.fr/categories`. */
  url: string
  canonical: string | null
  isNoindex: boolean
  alternates: { hreflang: string; href: string }[]
}

const X_DEFAULT = 'x-default'

const attribute = (tag: string, name: string): string | null =>
  tag.match(new RegExp(`\\b${name}="([^"]*)"`))?.[1] ?? null

export const crawlPage = (url: string, html: string): CrawledPage => {
  const links = html.match(/<link\b[^>]*>/g) ?? []
  const robots = html.match(/<meta name="robots"[^>]*>/g) ?? []

  return {
    url,
    canonical:
      links
        .filter(tag => attribute(tag, 'rel') === 'canonical')
        .map(tag => attribute(tag, 'href'))[0] ?? null,
    isNoindex: robots.some(tag =>
      attribute(tag, 'content')?.includes('noindex')
    ),
    alternates: links
      .filter(tag => attribute(tag, 'hreflang') !== null)
      .map(tag => ({
        hreflang: attribute(tag, 'hreflang') as string,
        href: attribute(tag, 'href') ?? '',
      })),
  }
}

/**
 * Errors of the hreflang links of a set of pages (ADR 0025, section 7), empty when they are valid. Every page that a
 * link targets must be in the set: reciprocity is read on both sides.
 */
export const validateHreflang = (pages: CrawledPage[]): string[] => {
  const byUrl = new Map(pages.map(page => [page.url, page]))
  const cluster = ({ alternates }: CrawledPage) =>
    alternates
      .map(({ hreflang, href }) => `${hreflang} ${href}`)
      .sort()
      .join('\n')

  return pages
    .filter(page => page.alternates.length > 0)
    .flatMap(page => {
      const errors: string[] = []
      const codes = page.alternates.map(({ hreflang }) => hreflang)
      const urlOf = (code: string) =>
        page.alternates.find(({ hreflang }) => hreflang === code)?.href

      if (new Set(codes).size !== codes.length) {
        errors.push('a code is present twice')
      }
      if (codes.filter(code => code !== X_DEFAULT).length < 2) {
        errors.push('the cluster has only one page')
      }
      if (page.isNoindex) {
        errors.push('a noindex page has alternates')
      }
      if (page.canonical !== page.url) {
        errors.push(`the canonical is ${page.canonical}`)
      }
      if (!page.alternates.some(({ href }) => href === page.url)) {
        errors.push('the page is not in its own cluster')
      }
      if (urlOf(X_DEFAULT) !== urlOf('fr-FR')) {
        errors.push('x-default is not the fr-FR page')
      }

      for (const { hreflang, href } of page.alternates) {
        if (hreflang !== X_DEFAULT && !Object.hasOwn(EDITIONS, hreflang)) {
          errors.push(`"${hreflang}" is not the code of an edition`)
        }
        if (!/^https:\/\/[^/]+\//.test(href)) {
          errors.push(`"${href}" is not an absolute https URL`)
          continue
        }

        const target = byUrl.get(href)

        if (!target) {
          errors.push(`${href} was not crawled`)
        } else if (cluster(target) !== cluster(page)) {
          errors.push(`${href} does not have the same links in return`)
        }
      }

      return errors.map(error => `${page.url}: ${error}`)
    })
}
