// @vitest-environment node
import { describe, expect, it } from 'vitest'

import { checkSource } from './check-blog-html.mjs'

const article = (...body: string[]) =>
  ['---', 'title: "Test"', '---', '', ...body].join('\n')

describe('check-blog-html', () => {
  it('accepts Markdown, MDC widgets, autolinks, local images and code', () => {
    expect(
      checkSource(
        article(
          'Un **texte** avec un [lien](https://nudger.fr) et <https://nudger.fr>.',
          '',
          '![Salon](salon.jpg "Légende") ![](/images/blog/a/b.png)',
          '',
          '::guide-product-grid{vertical="tv" top="3"}',
          '::',
          '',
          '::nudger-assistant',
          '',
          'Écrire `<script>` dans une phrase, 3 < 5 et 5 > 3.',
          '',
          '```html',
          '<iframe src="https://example.com"></iframe>',
          '```'
        ),
        'a.md'
      )
    ).toEqual([])
  })

  it('refuses raw HTML, forbidden components, event attributes and external images', () => {
    expect(
      checkSource(
        article(
          '<div class="x">bloc</div>',
          'Texte <br> coupé',
          '<script>alert(1)</script>',
          '<!-- commentaire -->',
          ':iframe{src="https://example.com"}',
          '::script',
          '::guide-product-grid{vertical="tv" onclick="alert(1)"}',
          '[texte]{onmouseover="x"}',
          '![](https://example.com/a.png)'
        ),
        'a.md'
      ).map(error => error.replace(/: .*$/, ''))
    ).toEqual([
      'a.md:5 raw HTML tag',
      'a.md:6 raw HTML tag',
      'a.md:7 raw HTML tag',
      'a.md:8 HTML comment',
      'a.md:9 forbidden MDC component',
      'a.md:10 forbidden MDC component',
      'a.md:11 event attribute (on*=)',
      'a.md:12 event attribute (on*=)',
      'a.md:13 external image',
    ])
  })
})
