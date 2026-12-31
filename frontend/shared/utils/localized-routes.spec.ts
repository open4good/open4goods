import { describe, expect, it } from 'vitest'

import {
  LOCALIZED_ROUTE_PATHS,
  RESERVED_CATEGORY_SEGMENTS,
  buildI18nPagesConfig,
  getLocalizedPathPrefixes,
  isParameterizedRoute,
  normalizeLocale,
  resolveEcoscorePath,
  resolveLocalizedRoutePath,
} from './localized-routes'

describe('localized-routes utilities', () => {
  it('normalizes supported locales', () => {
    expect(normalizeLocale('fr-FR')).toBe('fr-FR')
    expect(normalizeLocale('de-AT')).toBe('de-AT')
    expect(normalizeLocale('en-US')).toBe('fr-FR')
    expect(normalizeLocale(undefined)).toBe('fr-FR')
  })

  // Public URLs of nudger.fr: a change here breaks links and the index (ADR 0025, D3 and D15).
  it('keeps the French paths', () => {
    expect(
      Object.fromEntries(
        Object.entries(LOCALIZED_ROUTE_PATHS).map(([name, paths]) => [
          name,
          paths['fr-FR'],
        ])
      )
    ).toEqual({
      search: '/rechercher',
      compare: '/comparer',
      partners: '/partenaires',
      team: '/equipe',
      contact: '/contact',
      'ranking-and-listing': '/classement-et-referencement',
      'ai-assistant': '/assistant-ia',
      'relay-nudger': '/relayer-nudger',
      press: '/presse',
      releases: '/versions',
      'legal-notice': '/mentions-legales',
      'data-privacy': '/politique-confidentialite',
      categories: '/categories',
      'categories-slug': '/categories/[...slug]',
      'marques-slug': '/marques/[slug]',
      'categorySlug-ecoscore': '/[categorySlug]/ecoscore',
      'questions-hub': '/questions',
      'questions-suivi-token': '/questions/suivi/[token]',
      'questions-vertical-hub': '/[categorySlug]/questions',
      'question-page': '/[categorySlug]/questions/[slug]',
    })
  })

  it('gives the French paths to every edition in French', () => {
    for (const paths of Object.values(LOCALIZED_ROUTE_PATHS)) {
      expect(paths['fr-BE']).toBe(paths['fr-FR'])
    }
  })

  it('gives each path to one page only in an edition', () => {
    for (const edition of ['fr-FR', 'de-AT', 'fr-BE'] as const) {
      const paths = Object.values(LOCALIZED_ROUTE_PATHS).map(
        path => path[edition]
      )

      expect(new Set(paths).size).toBe(paths.length)
    }
  })

  it('resolves a path with its parameters', () => {
    expect(resolveLocalizedRoutePath('team', 'fr-FR')).toBe('/equipe')
    expect(resolveLocalizedRoutePath('team', 'de-AT')).toBe('/team')
    expect(resolveLocalizedRoutePath('blog', 'de-AT')).toBe('/blog')
    expect(
      resolveLocalizedRoutePath('marques-slug', 'de-AT', { slug: 'a b' })
    ).toBe('/marken/a%20b')
    expect(
      resolveLocalizedRoutePath('categories-slug', 'de-AT', {
        slug: 'elektronik/tv',
      })
    ).toBe('/kategorien/elektronik/tv')
    expect(() => resolveLocalizedRoutePath('marques-slug', 'fr-FR')).toThrow(
      'Missing parameter "slug"'
    )
  })

  it.each([
    ['fours', 'fr-FR', '/fours/ecoscore'],
    ['/fours/', 'fr-FR', '/fours/ecoscore'],
    ['fernseher', 'de-AT', '/fernseher/umweltbewertung'],
    ['https://nudger.fr/fours', 'fr-FR', 'https://nudger.fr/fours/ecoscore'],
    ['/', 'fr-FR', null],
    [' ', 'fr-FR', null],
    [null, 'fr-FR', null],
  ])('links the category %j of %s to its methodology', (home, locale, path) => {
    expect(resolveEcoscorePath(home, locale)).toBe(path)
  })

  it('gives the fixed start of a path in every edition, each once', () => {
    expect(getLocalizedPathPrefixes('questions-suivi-token')).toEqual([
      '/questions/suivi',
      '/fragen/verfolgen',
    ])
    expect(isParameterizedRoute('marques-slug')).toBe(true)
    expect(isParameterizedRoute('team')).toBe(false)
    expect(isParameterizedRoute('blog')).toBe(false)
  })

  it('reserves the pages of a category in every edition', () => {
    expect([...RESERVED_CATEGORY_SEGMENTS].sort()).toEqual([
      'ecoscore',
      'fragen',
      'questions',
      'umweltbewertung',
    ])
  })

  it('builds a compatible i18n pages configuration', () => {
    expect(buildI18nPagesConfig()).toEqual(LOCALIZED_ROUTE_PATHS)
  })
})
