import { describe, expect, it } from 'vitest'

import { extractBlogToc } from './blog-toc'

describe('extractBlogToc', () => {
  it('lists the H2 that carry an id, in order, with their plain text', () => {
    const html = [
      '<h2 id="pourquoi">Pourquoi l&#39;étiquette ?</h2>',
      '<p>Texte</p>',
      '<h3 id="detail">Détail</h3>',
      '<h2 class="x" id="a-a-g">De <strong>A</strong> à G &amp; plus</h2>',
      '<h2>Sans ancre</h2>',
    ].join('')

    expect(extractBlogToc(html)).toEqual([
      { id: 'pourquoi', label: "Pourquoi l'étiquette ?" },
      { id: 'a-a-g', label: 'De A à G & plus' },
    ])
  })

  it('returns nothing for a body without H2', () => {
    expect(extractBlogToc('<p>Court</p><h3 id="x">X</h3>')).toEqual([])
  })
})
