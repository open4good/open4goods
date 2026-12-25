import { describe, expect, it } from 'vitest'

import {
  buildQuestionArticleJsonLd,
  buildQuestionContentPath,
  buildQuestionHubPath,
  buildQuestionPagePath,
  parseQuestionArticle,
  sanitizeInternalPath,
  sanitizeSourceUrl,
} from './question-article'
import { sanitizeAffiliationContentPath } from './affiliation-content-path'

describe('parseQuestionArticle', () => {
  const raw = {
    title: 'Quel lave-linge pour une famille ?',
    situation: 'Famille de quatre personnes.',
    leadAnswer: 'Un modèle de 9 kg suffit.',
    sections: [
      { heading: 'Capacité', paragraphs: ['Pensez 9 kg.', '  '] },
      { heading: '', paragraphs: ['ignored'] },
    ],
    figures: [
      {
        label: 'Score',
        value: '7.2',
        unit: '/10',
        date: '2026-11-28',
        tool: 'x',
      },
    ],
    gtins: ['1234567890123', { gtin: '98765432' }, 'abc', '1234567890123'],
    links: [
      { label: 'Lave-linge', path: '/lave-linge' },
      { label: 'Bad', path: 'https://evil.test' },
    ],
    sources: [
      { title: 'ADEME', url: 'https://www.ademe.fr/x' },
      { title: 'Bad', url: 'javascript:alert(1)' },
    ],
  }

  it('reads a well formed article and drops malformed entries', () => {
    const article = parseQuestionArticle(raw)
    expect(article?.leadAnswer).toBe('Un modèle de 9 kg suffit.')
    expect(article?.sections).toEqual([
      { heading: 'Capacité', paragraphs: ['Pensez 9 kg.'] },
    ])
    expect(article?.figures[0]).toEqual({
      label: 'Score',
      value: '7.2 /10',
      date: '2026-11-28',
    })
    expect(article?.gtins).toEqual(['1234567890123', '98765432'])
    expect(article?.links).toEqual([
      { label: 'Lave-linge', path: '/lave-linge' },
    ])
    expect(article?.sources).toHaveLength(1)
  })

  it('refuses an article without lead answer', () => {
    expect(parseQuestionArticle({ title: 'x' })).toBeNull()
    expect(parseQuestionArticle(null)).toBeNull()
    expect(parseQuestionArticle('text')).toBeNull()
  })

  it('keeps HTML as plain text', () => {
    const article = parseQuestionArticle({ leadAnswer: '<script>x</script>' })
    expect(article?.leadAnswer).toBe('<script>x</script>')
  })
})

describe('sanitizers', () => {
  it('accepts http(s) sources only', () => {
    expect(sanitizeSourceUrl('https://a.test/x')).toBe('https://a.test/x')
    expect(sanitizeSourceUrl('data:text/html,x')).toBeNull()
    expect(sanitizeSourceUrl('/relative')).toBeNull()
  })

  it('accepts internal paths only', () => {
    expect(sanitizeInternalPath('/tv')).toBe('/tv')
    expect(sanitizeInternalPath('//evil.test')).toBeNull()
    expect(sanitizeInternalPath('tv')).toBeNull()
  })
})

describe('paths', () => {
  it('builds the page, hub and affiliation content paths', () => {
    expect(buildQuestionPagePath('fr-FR', 'lave-linge', 'quel-modele')).toBe(
      '/lave-linge/questions/quel-modele'
    )
    expect(buildQuestionHubPath('fr-FR', 'lave-linge')).toBe(
      '/lave-linge/questions'
    )
    expect(buildQuestionHubPath('fr-FR')).toBe('/questions')
    expect(buildQuestionPagePath('de-AT', 'fernseher', 'welches')).toBe(
      '/fernseher/fragen/welches'
    )
    expect(buildQuestionHubPath('de-AT')).toBe('/fragen')
  })

  it('records a click with contentPath=/questions/<slug>', () => {
    const path = buildQuestionContentPath('quel-modele')
    expect(path).toBe('/questions/quel-modele')
    expect(sanitizeAffiliationContentPath(path)).toBe(path)
  })
})

describe('buildQuestionArticleJsonLd', () => {
  it('has Nudger as author and publisher', () => {
    const ld = buildQuestionArticleJsonLd({
      url: 'https://nudger.fr/lave-linge/questions/a',
      headline: 'Titre',
      description: 'Réponse',
      publishedAt: Date.UTC(2026, 10, 28),
      origin: 'https://nudger.fr',
      locale: 'de-AT',
    })
    expect(ld.inLanguage).toBe('de-AT')
    expect(ld['@type']).toBe('Article')
    expect(ld.author.name).toBe('Nudger')
    expect(ld.publisher.name).toBe('Nudger')
    expect(ld.datePublished).toBe('2026-11-28T00:00:00.000Z')
  })
})
