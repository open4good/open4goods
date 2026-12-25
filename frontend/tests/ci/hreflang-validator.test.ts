import { describe, expect, it } from 'vitest'

import { crawlPage, validateHreflang } from './hreflang-validator'

const FR = 'https://nudger.fr/categories'
const AT = 'https://nudger.at/kategorien'
const BE = 'https://nudger.be/categories'
const LINKS: [string, string][] = [
  ['fr-FR', FR],
  ['de-AT', AT],
  ['x-default', FR],
]

const page = (
  url: string,
  links: [string, string][] = LINKS,
  { canonical = url, robots = '' } = {}
) =>
  crawlPage(
    url,
    `<head><link rel="canonical" href="${canonical}">${robots}${links
      .map(
        ([code, href]) =>
          `<link rel="alternate" hreflang="${code}" href="${href}">`
      )
      .join('')}</head>`
  )

describe('hreflang validator', () => {
  it('accepts a reciprocal cluster and a page without links', () => {
    expect(
      validateHreflang([page(FR), page(AT), page('https://nudger.fr/blog', [])])
    ).toEqual([])
  })

  it('accepts two editions of one language, each canonical on its own domain', () => {
    const links: [string, string][] = [...LINKS, ['fr-BE', BE]]

    expect(validateHreflang([FR, AT, BE].map(url => page(url, links)))).toEqual(
      []
    )
    expect(
      validateHreflang([
        page(FR, links),
        page(AT, links),
        page(BE, links, { canonical: FR }),
      ])
    ).toEqual([`${BE}: the canonical is ${FR}`])
  })

  it.each([
    ['no link in return', [page(FR), page(AT, [])], 'links in return'],
    ['a target that was not read', [page(FR)], 'was not crawled'],
    [
      'a language without country',
      [page(FR, [['fr', FR], ...LINKS.slice(1)]), page(AT)],
      '"fr" is not the code of an edition',
    ],
    [
      'a relative URL',
      [page(FR, [LINKS[0]!, ['de-AT', '/kategorien'], LINKS[2]!]), page(AT)],
      'is not an absolute https URL',
    ],
    [
      'x-default on another edition',
      [page(FR, [LINKS[0]!, LINKS[1]!, ['x-default', AT]]), page(AT)],
      'x-default is not the fr-FR page',
    ],
    [
      'no x-default',
      [page(FR, LINKS.slice(0, 2)), page(AT, LINKS.slice(0, 2))],
      'x-default is not the fr-FR page',
    ],
    [
      'a page alone',
      [page(FR, [LINKS[0]!, LINKS[2]!])],
      'the cluster has only one page',
    ],
    [
      'a canonical on another page',
      [page(FR, LINKS, { canonical: 'https://nudger.fr/' }), page(AT)],
      'the canonical is https://nudger.fr/',
    ],
    [
      'a noindex page',
      [
        page(FR),
        page(AT, LINKS, {
          robots: '<meta name="robots" content="noindex, follow">',
        }),
      ],
      'a noindex page has alternates',
    ],
    [
      'a page out of its own cluster',
      [page('https://nudger.fr/team')],
      'not in its own cluster',
    ],
    [
      'a code present twice',
      [page(FR, [...LINKS, ['de-AT', FR]]), page(AT)],
      'a code is present twice',
    ],
  ])('refuses %s', (_, pages, error) => {
    expect(validateHreflang(pages).join('\n')).toContain(error)
  })
})
