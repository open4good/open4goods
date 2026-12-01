import { describe, expect, it } from 'vitest'

import type { BlogDocumentBody } from './blog-document'
import {
  applyBlogHeadingAnchors,
  createHeadingIdAllocator,
  slugifyHeading,
} from './blog-heading-anchors'

describe('slugifyHeading', () => {
  it.each([
    ["Qu'est-ce que l'énergie ?", 'qu-est-ce-que-l-energie'],
    ['1. Ne pas surdimensionner', '1-ne-pas-surdimensionner'],
    ['🛋️ Une TV 55 pouces', 'une-tv-55-pouces'],
    ['❓', 'section'],
  ])('%s -> %s', (text, slug) => {
    expect(slugifyHeading(text)).toBe(slug)
  })
})

describe('createHeadingIdAllocator', () => {
  it('suffixes duplicates and gives no id to an empty heading', () => {
    const nextId = createHeadingIdAllocator()

    expect(['Choix', 'Choix', ' ', 'Choix'].map(nextId)).toEqual([
      'choix',
      'choix-2',
      null,
      'choix-3',
    ])
  })
})

describe('applyBlogHeadingAnchors', () => {
  it('rewrites the ids of the body and of its toc, in document order', () => {
    // MDC normalises `a - b` and `a b` to the same id `a-b`.
    const body: BlogDocumentBody = {
      type: 'minimark',
      value: [
        ['h1', { id: 'titre' }, 'Titre'],
        ['h2', { id: 'a-b' }, 'A - B'],
        ['h3', { id: 'a-b' }, 'À B'],
        ['div', {}, ['h2', { id: 'cest-ça' }, 'C’est ', ['code', {}, 'ça']]],
        ['h2', { id: 'empty' }, ' '],
        ['h3', { id: 'sous' }, 'Sous'],
        ['h4', { id: 'detail' }, 'Détail'],
      ],
      toc: {
        links: [
          {
            id: 'a-b',
            depth: 2,
            text: 'A - B',
            children: [{ id: 'a-b', depth: 3, text: 'À B' }],
          },
          { id: 'cest-ça', depth: 2, text: 'C’est ça' },
          {
            id: 'empty',
            depth: 2,
            text: '',
            children: [{ id: 'sous', depth: 3, text: 'Sous' }],
          },
        ],
      },
    }

    applyBlogHeadingAnchors(body)

    expect(body.value).toEqual([
      ['h1', {}, 'Titre'],
      ['h2', { id: 'a-b' }, 'A - B'],
      ['h3', { id: 'a-b-2' }, 'À B'],
      ['div', {}, ['h2', { id: 'c-est-ca' }, 'C’est ', ['code', {}, 'ça']]],
      ['h2', {}, ' '],
      ['h3', { id: 'sous' }, 'Sous'],
      ['h4', {}, 'Détail'],
    ])
    expect(body.toc?.links).toEqual([
      {
        id: 'a-b',
        depth: 2,
        text: 'A - B',
        children: [{ id: 'a-b-2', depth: 3, text: 'À B' }],
      },
      { id: 'c-est-ca', depth: 2, text: 'C’est ça' },
      { id: 'sous', depth: 3, text: 'Sous' },
    ])
  })
})
