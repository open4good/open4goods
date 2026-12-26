import { describe, expect, it } from 'vitest'

import {
  getStaticContentBloc,
  STATIC_CONTENT_BLOCS,
} from './static-content-blocs'

describe('getStaticContentBloc', () => {
  it('returns HTML-escaped, paragraph-wrapped content for a known bloc id', () => {
    const result = getStaticContentBloc(
      'pages:team:goulven-furet-title:',
      'fr-FR'
    )
    expect(result).toBe('<p>CEO / CTO</p>')
  })

  it('returns the German text on the Austrian edition', () => {
    expect(
      getStaticContentBloc('pages:team:berangere-leven-title:', 'de-AT')
    ).toBe('<p>Kommunikation und Projektsteuerung</p>')
  })

  it('returns null, not the French text, when the language has no translation', () => {
    const blocId = 'pages:test:french-only'
    STATIC_CONTENT_BLOCS[blocId] = { fr: 'Texte français' }
    try {
      expect(getStaticContentBloc(blocId, 'de-AT')).toBeNull()
    } finally {
      Reflect.deleteProperty(STATIC_CONTENT_BLOCS, blocId)
    }
  })

  it('returns null for a bloc id with no static entry, so callers fall through to the live fetch', () => {
    expect(
      getStaticContentBloc('pages:some:unmapped-bloc:', 'fr-FR')
    ).toBeNull()
  })

  it('HTML-escapes a literal ampersand in the source content', () => {
    expect(
      getStaticContentBloc('pages:team:laurent-blondel-title:', 'fr-FR')
    ).toBe('<p>Développeur &amp; intégrateur frontend</p>')
  })
})
