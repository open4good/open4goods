import { describe, expect, it } from 'vitest'

import { readQuestionArticle } from './question-article'

describe('readQuestionArticle', () => {
  it('reads the known fields and ignores the unknown ones', () => {
    const view = readQuestionArticle({
      title: 'T',
      leadAnswer: 'Réponse',
      sections: [{ heading: 'H', body: 'B' }, {}],
      gtins: ['123'],
      unknown: 'x',
    })
    expect(view.title).toBe('T')
    expect(view.lead).toBe('Réponse')
    expect(view.sections).toEqual([{ heading: 'H', body: 'B' }])
    expect(view.gtins).toEqual(['123'])
  })

  it('drops source links that are not http(s)', () => {
    const view = readQuestionArticle({
      sources: [{ title: 'S', url: 'javascript:alert(1)' }],
    })
    expect(view.sources).toEqual([{ title: 'S', url: '' }])
  })

  it('tolerates a missing article', () => {
    expect(readQuestionArticle(null).sections).toEqual([])
  })
})
