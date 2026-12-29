import { describe, expect, it } from 'vitest'

import { unlinkPagesOutsideEdition } from './editorial-links'

describe('unlinkPagesOutsideEdition', () => {
  const blogLink =
    'Voir [quelle taille choisir](/blog/quelle-taille-de-tv-choisir-pour-son-salon).'

  it('keeps the text only of a link to a page that the edition does not have', () => {
    expect(unlinkPagesOutsideEdition(blogLink, 'fr-BE')).toBe(
      'Voir quelle taille choisir.'
    )
    expect(unlinkPagesOutsideEdition(blogLink, 'fr-FR')).toBe(blogLink)
  })

  it.each([
    '/blog',
    '/blog/',
    '/blog/article#prix',
    '/blog/article?page=2',
    '/blog/article "Titre"',
    '/guides/tv/choisir',
    '/marques/samsung',
    '/marken/samsung',
    '/questions',
    '/televiseurs/questions',
    '/televiseurs/questions/quelle-taille',
    '/versions',
  ])('removes the link to %s in fr-BE', target => {
    expect(unlinkPagesOutsideEdition(`[texte](${target})`, 'fr-BE')).toBe(
      'texte'
    )
  })

  it.each([
    '[texte](https://example.org/blog/article)',
    '[texte](//example.org/blog/article)',
    '[texte](/televiseurs)',
    '[texte](/mentions-legales)',
    '[texte](/televiseurs/televiseur-55-pouces)',
    '[texte](/televiseurs/tv-60-hz-ou-120-hz-quelle-difference)',
    '[texte](/blogueurs)',
    '![texte](/blog/image.webp)',
  ])('keeps %s in fr-BE', link => {
    expect(unlinkPagesOutsideEdition(link, 'fr-BE')).toBe(link)
  })

  it('handles each link of a text on its own', () => {
    expect(
      unlinkPagesOutsideEdition(
        '[**un**](/blog/a), [deux](/televiseurs) et [trois](/blog/b)',
        'fr-BE'
      )
    ).toBe('**un**, [deux](/televiseurs) et trois')
  })
})
