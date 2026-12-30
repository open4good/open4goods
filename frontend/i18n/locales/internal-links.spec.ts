import { globSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import { getStaticFullPage } from '../../server/utils/static-full-pages'
import { isRouteInEdition } from '../../shared/utils/edition-indexing'
import {
  isParameterizedRoute,
  resolveLocalizedRoutePath,
} from '../../shared/utils/localized-routes'
import deAT from './de-AT.json'

// A path written in a text does not go through `localePath`: a French slug in the
// German catalogue is a 404 on nudger.at (GOU-5360).
const HREF = /href=(["'])(\/[^"']*)\1/g

const ROUTES = globSync('**/*.vue', {
  cwd: resolve(__dirname, '../../app/pages'),
})
  .map(file => file.replace(/\.vue$/, '').replace(/(^|\/)index$/, ''))
  .filter(path => !path.includes('['))
  .map(path => ({ path, name: path.replaceAll('/', '-') || 'index' }))

/** Paths of the static pages that the edition has. */
const PATHS = new Set(
  ROUTES.filter(
    ({ name }) => isRouteInEdition(name, 'de-AT') && !isParameterizedRoute(name)
  ).map(({ path, name }) => {
    const localized = resolveLocalizedRoutePath(name, 'de-AT')
    return localized === `/${name}` ? `/${path}` : localized
  })
)

/** Internal links of a catalogue: `href` in a text, or a text that is a path. */
const internalLinks = (node: unknown, key = ''): string[] => {
  if (typeof node === 'string') {
    return /^\/(?!\/)\S*$/.test(node) && /^(?:link|href|to|url)$/i.test(key)
      ? [node]
      : [...node.matchAll(HREF)].map(match => match[2]!)
  }

  return node && typeof node === 'object'
    ? Object.entries(node).flatMap(([child, value]) =>
        internalLinks(value, child)
      )
    : []
}

const unknownLinks = (messages: unknown) =>
  internalLinks(messages).filter(
    link => !PATHS.has(link.replace(/[?#].*$/, '').replace(/(.)\/$/, '$1'))
  )

/** A legal text writes its links with the domain of the edition, `https://nudger.at/kontakt`. */
const legalText = (page: string) =>
  (
    getStaticFullPage(`webpages:default:${page}:WebHome`, 'de-AT')
      ?.htmlContent ?? ''
  )
    .replaceAll('href="https://nudger.at"', 'href="/"')
    .replaceAll('href="https://nudger.at/', 'href="/')

describe('internal links of the de-AT catalogue', () => {
  it('finds a link to a page that the edition does not have', () => {
    expect(
      unknownLinks({
        link: '/partenaires',
        text: 'a <a href="/contact">b</a> <a href="/kontakt#form">c</a>',
        blog: { href: '/blog' },
        cta: [{ link: '/partner' }, { link: '/impact-score/versions' }],
      })
    ).toEqual(['/partenaires', '/contact', '/blog'])
  })

  it('all lead to a page of the edition', () => {
    expect(internalLinks(deAT).length).toBeGreaterThan(0)
    expect(unknownLinks(deAT)).toEqual([])
  })

  it.each(['legal-notice', 'data-privacy'])(
    'all lead to a page of the edition in its %s text (GOU-5304)',
    page => {
      expect(internalLinks(legalText(page))).toContain('/kontakt')
      expect(unknownLinks(legalText(page))).toEqual([])
    }
  )
})
