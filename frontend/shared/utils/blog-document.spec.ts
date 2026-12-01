import { describe, expect, it } from 'vitest'

import {
  blogDocumentText,
  blogDocumentToc,
  type BlogDocumentBody,
} from './blog-document'

const body = (
  value: BlogDocumentBody['value'],
  toc?: BlogDocumentBody['toc']
): BlogDocumentBody => ({ type: 'minimark', value, ...(toc ? { toc } : {}) })

describe('blogDocumentText', () => {
  it('separates text at element boundaries, as the HTML chain strips tags', () => {
    const document = body([
      ['h2', { id: 'titre' }, 'Titre'],
      ['p', {}, 'Hello ', ['strong', {}, 'world'], '!\nSuite'],
      ['guide-product-grid', { vertical: 'tv' }],
      ['ul', {}, ['li', {}, 'un'], ['li', {}, 'deux']],
    ])
    const html =
      '<h2 id="titre">Titre</h2>\n<p>Hello <strong>world</strong>!\nSuite</p>\n<div data-product-widget="tv||3"></div>\n<ul>\n<li>un</li>\n<li>deux</li>\n</ul>\n'

    expect(blogDocumentText(document)).toBe(
      html
        .replace(/<[^>]*>/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()
    )
  })

  it('returns an empty string without body', () => {
    expect(blogDocumentText(null)).toBe('')
    expect(blogDocumentText(body([]))).toBe('')
  })
})

describe('blogDocumentToc', () => {
  it('lists the H2 of the toc, nested H3 left out', () => {
    const document = body([], {
      links: [
        { id: 'un', depth: 2, text: 'Un' },
        {
          id: 'deux',
          depth: 2,
          text: 'Deux  & fin',
          children: [{ id: 'sous', depth: 3, text: 'Sous' }],
        },
      ],
    })

    expect(blogDocumentToc(document)).toEqual([
      { id: 'un', label: 'Un' },
      { id: 'deux', label: 'Deux & fin' },
    ])
  })

  it('returns no entry without toc', () => {
    expect(blogDocumentToc(body([]))).toEqual([])
  })
})
