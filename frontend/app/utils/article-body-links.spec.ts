import { describe, expect, it } from 'vitest'
import {
  articleBodyLinkRoute,
  decorateContribLinks,
} from '~/utils/article-body-links'

const location = {
  href: 'https://nudger.fr/blog/taille-tv',
  origin: 'https://nudger.fr',
  pathname: '/blog/taille-tv',
  search: '',
}

const clickOn = (html: string, init: Partial<MouseEvent> = {}) => {
  const root = document.createElement('div')
  root.innerHTML = html
  const target = root.querySelector('span') ?? root.querySelector('a')
  return {
    button: 0,
    ctrlKey: false,
    metaKey: false,
    shiftKey: false,
    altKey: false,
    defaultPrevented: false,
    target,
    ...init,
  } as MouseEvent
}

describe('articleBodyLinkRoute (GOU-3785)', () => {
  it('opens an internal link of the body with the router', () => {
    expect(
      articleBodyLinkRoute(
        clickOn(
          '<a href="/televiseurs/haier-123?x=1#prix"><span>TV</span></a>'
        ),
        location
      )
    ).toBe('/televiseurs/haier-123?x=1#prix')
    expect(
      articleBodyLinkRoute(
        clickOn('<a href="https://nudger.fr/televiseurs">TV</a>'),
        location
      )
    ).toBe('/televiseurs')
  })

  it.each([
    ['external link', '<a href="https://example.com/tv">x</a>', {}],
    ['new tab', '<a href="/televiseurs" target="_blank">x</a>', {}],
    ['download', '<a href="/televiseurs" download>x</a>', {}],
    ['offer link', '<a href="/contrib/abc">x</a>', {}],
    ['file', '<a href="/docs/notice.pdf">x</a>', {}],
    ['anchor on the page', '<a href="#section">x</a>', {}],
    ['ctrl+click', '<a href="/televiseurs">x</a>', { ctrlKey: true }],
    ['cmd+click', '<a href="/televiseurs">x</a>', { metaKey: true }],
    ['shift+click', '<a href="/televiseurs">x</a>', { shiftKey: true }],
    ['middle button', '<a href="/televiseurs">x</a>', { button: 1 }],
    ['handled', '<a href="/televiseurs">x</a>', { defaultPrevented: true }],
    ['no link', '<span>x</span>', {}],
  ])('leaves the %s to the browser', (_label, html, init) => {
    expect(articleBodyLinkRoute(clickOn(html, init), location)).toBeNull()
  })
})

describe('decorateContribLinks (GOU-3785)', () => {
  it('adds the article to offer links only', () => {
    const root = document.createElement('div')
    root.innerHTML =
      '<a href="/contrib/abc">o</a><a href="/televiseurs">p</a><a href="https://shop.example/x">m</a>'

    decorateContribLinks(root, '/blog/taille-tv')
    decorateContribLinks(root, '/blog/taille-tv')

    const hrefs = [...root.querySelectorAll('a')].map(a =>
      a.getAttribute('href')
    )
    expect(hrefs).toEqual([
      '/contrib/abc?from=%2Fblog%2Ftaille-tv',
      '/televiseurs',
      'https://shop.example/x',
    ])
  })

  it('keeps links bare without a valid article path', () => {
    const root = document.createElement('div')
    root.innerHTML = '<a href="/contrib/abc">o</a>'
    decorateContribLinks(root, null)
    expect(root.querySelector('a')?.getAttribute('href')).toBe('/contrib/abc')
  })
})
