import { describe, expect, it, vi } from 'vitest'

import {
  getGuideEdition,
  getLanguageTags,
  inferDocVisibilityLocale,
  isDocVisibleForLocale,
  normalizeSlugOrPath,
  resolveDocPath,
  resolveGuideDocPath,
  resolveLegacyGuideRedirectPath,
  resolvePublicGuidePath,
  selectDocsFields,
} from '~/composables/useDocsContent'

describe('useDocsContent helpers', () => {
  it('normalizes slug input safely', () => {
    expect(normalizeSlugOrPath('getting-started/intro')).toBe(
      'getting-started/intro'
    )
    expect(normalizeSlugOrPath('/docs/en/getting-started/intro')).toBe(
      'docs/en/getting-started/intro'
    )
    expect(normalizeSlugOrPath('../secret')).toBe('')
    expect(normalizeSlugOrPath('docs/en/guide?ref=nav')).toBe('docs/en/guide')
  })

  it('resolves doc paths with locale and base path', () => {
    expect(
      resolveDocPath({
        locale: 'en',
        basePath: '/docs',
        slugOrPath: 'guides/product-embed',
      })
    ).toBe('/docs/en/guides/product-embed')

    expect(
      resolveDocPath({
        locale: 'fr',
        basePath: '/docs',
        slugOrPath: '/docs/fr/ui/nudger-card',
      })
    ).toBe('/docs/fr/ui/nudger-card')
  })

  it('resolves category guide content and public paths', () => {
    expect(
      resolveGuideDocPath({
        verticalId: 'tv',
        guideSlug: 'meilleur-televiseur-caravane-camping-car',
        language: 'fr',
      })
    ).toBe('/guides/tv/meilleur-televiseur-caravane-camping-car')
    expect(
      resolveGuideDocPath({
        verticalId: 'tv',
        guideSlug: 'oled-oder-qled',
        language: 'de',
      })
    ).toBe('/guides/tv/de/oled-oder-qled')

    expect(
      resolvePublicGuidePath({
        categorySlug: 'televiseurs',
        guideSlug: 'meilleur-televiseur-caravane-camping-car',
      })
    ).toBe('/televiseurs/meilleur-televiseur-caravane-camping-car')
  })

  it('uses the fallback locale for vertical guide paths', () => {
    expect(
      inferDocVisibilityLocale(
        '/guides/tv/meilleur-televiseur-caravane-camping-car',
        'fr'
      )
    ).toBe('fr')

    expect(
      inferDocVisibilityLocale('/docs/en/guides/product-embed', 'fr')
    ).toBe('en')
  })

  it('maps legacy guide docs URLs to moved category guide URLs', () => {
    expect(
      resolveLegacyGuideRedirectPath({
        legacyPath: '/docs/fr/guides/meilleur-televiseur-caravane-camping-car',
        movedDocPaths: [
          '/docs/fr/guides/other-guide',
          '/docs/fr/televiseurs/meilleur-televiseur-caravane-camping-car',
        ],
      })
    ).toBe('/televiseurs/meilleur-televiseur-caravane-camping-car')

    expect(
      resolveLegacyGuideRedirectPath({
        legacyPath: '/docs/fr/guides/missing',
        movedDocPaths: [
          '/docs/fr/televiseurs/meilleur-televiseur-caravane-camping-car',
        ],
      })
    ).toBeNull()
  })

  it('extracts and enforces language tags', () => {
    expect(getLanguageTags(['overview', 'language:en', 'LANGUAGE:FR'])).toEqual(
      ['en', 'fr']
    )

    expect(
      isDocVisibleForLocale(
        {
          path: '/docs/en/sample',
          tags: ['language:en', 'guide'],
        },
        'en'
      )
    ).toBe(true)

    expect(
      isDocVisibleForLocale(
        {
          path: '/docs/en/sample',
          tags: ['language:en', 'guide'],
        },
        'fr'
      )
    ).toBe(false)
  })

  it.each([
    ['/guides/tv/oled-ou-qled', 'fr-FR', ['fr']],
    ['/guides/tv/de/oled-oder-qled', 'de-AT', ['de']],
    ['/guides/tv/fr/oled-ou-qled', null, []],
    ['/guides/tv/es/oled-o-qled', null, []],
    ['/guides/tv/de/oled/oder-qled', null, []],
  ])(
    'gives the guide %s to the edition %s, whatever its tag',
    (path, edition, locales) => {
      expect(getGuideEdition(path)).toBe(edition)
      for (const tags of [[], ['language:fr'], ['language:de']]) {
        expect(
          (['de', 'en', 'fr'] as const).filter(locale =>
            isDocVisibleForLocale({ path, tags }, locale)
          )
        ).toEqual(locales)
      }
    }
  )

  it('hides drafts unless they are included, and unpublished documents always', () => {
    const draft = { path: '/guides/tv/a', draft: true }
    const unpublished = { path: '/guides/tv/a', published: false }

    expect(isDocVisibleForLocale(draft, 'fr')).toBe(false)
    expect(isDocVisibleForLocale(draft, 'fr', { includeDrafts: true })).toBe(
      true
    )
    expect(
      isDocVisibleForLocale(unpublished, 'fr', { includeDrafts: true })
    ).toBe(false)
  })
})

describe('selectDocsFields', () => {
  const createQuery = () => {
    const query = { select: vi.fn() }
    query.select.mockReturnValue(query)
    return query
  }

  it('passes each field as its own select argument', () => {
    const query = createQuery()

    selectDocsFields(
      query as unknown as Parameters<typeof selectDocsFields>[0],
      ['path', 'title']
    )

    expect(query.select).toHaveBeenCalledWith('path', 'title')
  })

  it('keeps the whole document when no field is requested', () => {
    const query = createQuery()

    const result = selectDocsFields(
      query as unknown as Parameters<typeof selectDocsFields>[0],
      []
    )

    expect(query.select).not.toHaveBeenCalled()
    expect(result).toBe(query)
  })
})
