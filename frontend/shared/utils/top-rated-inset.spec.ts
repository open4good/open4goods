import { describe, expect, it } from 'vitest'

import type { BlogMinimarkNode } from './blog-document'
import {
  TOP_RATED_INSET_TAG,
  insertAfterStandfirst,
  resolveTopRatedInsetVertical,
  topRatedInsetNode,
} from './top-rated-inset'

// Minimark bodies as Nuxt Content parses an article or a guide.
const articleWithWidget: BlogMinimarkNode[] = [
  ['h2', { id: 'intro' }, 'Introduction'],
  ['p', {}, 'Chapô de l’article.'],
  ['p', {}, 'Deuxième paragraphe.'],
  [
    'div',
    { class: 'callout' },
    ['guide-product-grid', { vertical: ' tv ', top: '3' }],
  ],
  ['guide-product-grid', { vertical: 'oven' }],
]

const articleWithoutWidget: BlogMinimarkNode[] = [
  ['p', {}, 'Chapô.'],
  ['tv-size-calculator', {}],
  ['p', {}, 'Suite.'],
]

describe('top-rated-inset', () => {
  describe('resolveTopRatedInsetVertical', () => {
    it('reads the vertical of the first product widget of an article', () => {
      expect(
        resolveTopRatedInsetVertical({
          pageType: 'article',
          body: articleWithWidget,
        })
      ).toBe('tv')
    })

    it('skips a widget without vertical', () => {
      expect(
        resolveTopRatedInsetVertical({
          pageType: 'article',
          body: [
            ['guide-product-grid', { vertical: ' ' }],
            ['guide-product-grid', { vertical: 'oven' }],
          ],
        })
      ).toBe('oven')
    })

    it('gives no category to an article without product widget', () => {
      expect(
        resolveTopRatedInsetVertical({
          pageType: 'article',
          body: articleWithoutWidget,
        })
      ).toBeNull()
    })

    it('reads the vertical of the guide category', () => {
      expect(
        resolveTopRatedInsetVertical({ pageType: 'guide', verticalId: ' tv ' })
      ).toBe('tv')
      expect(
        resolveTopRatedInsetVertical({ pageType: 'guide', verticalId: '' })
      ).toBeNull()
      expect(resolveTopRatedInsetVertical({ pageType: 'guide' })).toBeNull()
    })
  })

  describe('insertAfterStandfirst', () => {
    const inset = topRatedInsetNode({ vertical: 'tv', pageType: 'article' })

    it('inserts the inset after the first top-level paragraph', () => {
      const nodes = insertAfterStandfirst(articleWithWidget, inset)

      expect(nodes).toHaveLength(articleWithWidget.length + 1)
      expect(nodes[1]).toEqual(['p', {}, 'Chapô de l’article.'])
      expect(nodes[2]).toEqual([
        TOP_RATED_INSET_TAG,
        { vertical: 'tv', pageType: 'article' },
      ])
      expect(nodes[3]).toEqual(['p', {}, 'Deuxième paragraphe.'])
    })

    it('leaves a body without top-level paragraph unchanged', () => {
      const body: BlogMinimarkNode[] = [
        ['h2', {}, 'Titre'],
        ['div', {}, ['p', {}, 'Paragraphe imbriqué.']],
      ]

      expect(insertAfterStandfirst(body, inset)).toEqual(body)
    })

    it('does not change the body it reads', () => {
      const body: BlogMinimarkNode[] = [['p', {}, 'Chapô.']]
      insertAfterStandfirst(body, inset)

      expect(body).toEqual([['p', {}, 'Chapô.']])
    })
  })

  it('drops the empty attributes of the inset node', () => {
    expect(
      topRatedInsetNode({
        vertical: 'tv',
        pageType: 'guide',
        categoryTitle: null,
        other: '',
      })
    ).toEqual([TOP_RATED_INSET_TAG, { vertical: 'tv', pageType: 'guide' }])
  })
})
