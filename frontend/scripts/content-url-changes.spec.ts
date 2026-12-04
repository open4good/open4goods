// @vitest-environment node
import { readdirSync, readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

import { describe, expect, it } from 'vitest'

import {
  collectChanges,
  contentEntry,
  liveUrl,
  parseFrontMatter,
  parseVertical,
  searchConsolePayload,
  selectForSearchConsole,
  sign,
} from './content-url-changes.mjs'

const REPO = fileURLToPath(new URL('../../', import.meta.url))
const BLOG = 'frontend/content/blog/fr'
const GUIDES = 'verticals/src/main/resources/guides'
const VERTICALS = 'verticals/src/main/resources/verticals'

const TV_YAML = `id: tv
enabled: true
i18n:
  fr:
    url:
      prefix: "x"
    verticalHomeUrl: "televiseurs"
  en:
    verticalHomeUrl: "tvs"
`

const post = (fields: Record<string, string | boolean>) =>
  `---\n${Object.entries(fields)
    .map(([key, value]) => `${key}: ${value}`)
    .join('\n')}\n---\n\nTexte.\n`

/** A ref as a map of path → content; a missing path is a missing file. */
const at =
  (files: Record<string, string>) =>
  (path: string): string | null =>
    files[path] ?? null

describe('content-url-changes', () => {
  it('reads the scalars of the front matter', () => {
    expect(
      parseFrontMatter(
        '---\ntitle: "OLED : quelle dalle ?"\ndraft: false\nupdatedAt: "2026-11-28"\ntags:\n  - "tv"\n---\n# Titre\ndraft: true\n'
      )
    ).toEqual({
      title: 'OLED : quelle dalle ?',
      draft: false,
      updatedAt: '2026-11-28',
    })
    expect(parseFrontMatter('# No front matter')).toEqual({})
  })

  it('reads enabled and the French home URL of a vertical', () => {
    expect(parseVertical(TV_YAML)).toEqual({
      enabled: true,
      homeUrl: 'televiseurs',
    })
    expect(
      parseVertical(TV_YAML.replace('enabled: true', 'enabled: false'))
    ).toEqual({
      enabled: false,
      homeUrl: 'televiseurs',
    })
  })

  it('maps every guide folder of the repository to its live vertical URL', () => {
    const expected: Record<string, string> = {
      'air-conditioner': 'climatiseurs',
      dishwasher: 'lave-vaisselles',
      refrigerator: 'frigos',
      smartphones: 'smartphones',
      tv: 'televiseurs',
    }
    const folders = readdirSync(`${REPO}${GUIDES}`).filter(
      name => name !== 'default'
    )
    for (const folder of folders) {
      const vertical = parseVertical(
        readFileSync(`${REPO}${VERTICALS}/${folder}.yml`, 'utf-8')
      )
      expect(vertical.homeUrl, folder).toMatch(/^[a-z0-9-]+$/)
      if (expected[folder]) {
        expect(vertical.homeUrl, folder).toBe(expected[folder])
      }
    }
    expect(
      parseVertical(
        readFileSync(`${REPO}${VERTICALS}/wine-cooler.yml`, 'utf-8')
      ).enabled
    ).toBe(false)
  })

  it('only knows blog posts and one-level guides', () => {
    expect(contentEntry(`${BLOG}/a-b.md`)).toEqual({
      type: 'blog',
      slug: 'a-b',
      vertical: null,
    })
    expect(contentEntry(`${GUIDES}/tv/x.md`)).toEqual({
      type: 'guide',
      slug: 'x',
      vertical: 'tv',
    })
    expect(contentEntry(`${GUIDES}/default/.gitkeep`)).toBeNull()
    expect(contentEntry(`${GUIDES}/tv/sub/x.md`)).toBeNull()
    expect(contentEntry('frontend/content/blog/en/a.md')).toBeNull()
  })

  it('builds the public URL of live content only', () => {
    const read = at({
      [`${BLOG}/live.md`]: post({ draft: false }),
      [`${BLOG}/draft.md`]: post({ draft: true }),
      [`${BLOG}/unpublished.md`]: post({ published: false }),
      [`${GUIDES}/tv/guide.md`]: post({ updatedAt: '"2026-11-28"' }),
      [`${GUIDES}/tv/hidden.md`]: post({ noindex: true }),
      [`${GUIDES}/default/general.md`]: post({}),
      [`${GUIDES}/wine-cooler/cave.md`]: post({}),
      [`${VERTICALS}/tv.yml`]: TV_YAML,
      [`${VERTICALS}/wine-cooler.yml`]:
        'enabled: false\ni18n:\n  fr:\n    verticalHomeUrl: "caves-a-vin"\n',
    })
    expect(liveUrl(`${BLOG}/live.md`, read)).toBe('https://nudger.fr/blog/live')
    expect(liveUrl(`${BLOG}/draft.md`, read)).toBeNull()
    expect(liveUrl(`${BLOG}/unpublished.md`, read)).toBeNull()
    expect(liveUrl(`${BLOG}/missing.md`, read)).toBeNull()
    expect(liveUrl(`${GUIDES}/tv/guide.md`, read)).toBe(
      'https://nudger.fr/televiseurs/guide'
    )
    expect(liveUrl(`${GUIDES}/tv/hidden.md`, read)).toBeNull()
    expect(liveUrl(`${GUIDES}/default/general.md`, read)).toBe(
      'https://nudger.fr/guides/general'
    )
    expect(liveUrl(`${GUIDES}/wine-cooler/cave.md`, read)).toBeNull()
  })

  it('classifies a release by front matter, as the releases of 28/11 to 03/12 did', () => {
    const fromFiles = {
      [`${BLOG}/unchanged-dates.md`]: post({
        author: 'o4g',
        updatedAt: '2026-11-09T09:00:00Z',
      }),
      [`${BLOG}/republished.md`]: post({
        draft: true,
        updatedAt: '2026-12-01T09:00:00Z',
      }),
      [`${BLOG}/rewritten.md`]: post({
        draft: false,
        updatedAt: '2026-11-09T09:00:00Z',
      }),
      [`${BLOG}/back-to-draft.md`]: post({
        draft: false,
        updatedAt: '2026-01-13T22:25:49Z',
      }),
      [`${BLOG}/deleted.md`]: post({}),
      [`${BLOG}/still-draft.md`]: post({ draft: true }),
    }
    const toFiles = {
      [`${BLOG}/unchanged-dates.md`]: post({
        author: '"l\'équipe Nudger"',
        updatedAt: '2026-11-09T09:00:00Z',
      }),
      [`${BLOG}/republished.md`]: post({
        draft: false,
        updatedAt: '2026-12-02T09:00:00Z',
      }),
      [`${BLOG}/rewritten.md`]: post({
        draft: false,
        updatedAt: '2026-11-28T09:00:00Z',
      }),
      [`${BLOG}/back-to-draft.md`]: post({
        draft: true,
        updatedAt: '2026-12-03T09:00:00Z',
      }),
      [`${BLOG}/still-draft.md`]: post({
        draft: true,
        updatedAt: '2026-12-03',
      }),
      [`${BLOG}/new-draft.md`]: post({ draft: true }),
      [`${GUIDES}/tv/new-guide.md`]: post({ updatedAt: '"2026-12-02"' }),
      [`${VERTICALS}/tv.yml`]: TV_YAML,
    }
    const paths = [
      ...new Set([...Object.keys(fromFiles), ...Object.keys(toFiles)]),
    ].filter(path => !path.startsWith(VERTICALS))
    const changes = collectChanges({
      paths,
      readFrom: at({ ...fromFiles, [`${VERTICALS}/tv.yml`]: TV_YAML }),
      readTo: at(toFiles),
    })
    expect(changes.map(({ change, url, day }) => [change, url, day])).toEqual([
      ['added', 'https://nudger.fr/blog/republished', '2026-12-02'],
      ['updated', 'https://nudger.fr/blog/rewritten', '2026-11-28'],
      ['removed', 'https://nudger.fr/blog/back-to-draft', null],
      ['removed', 'https://nudger.fr/blog/deleted', null],
      ['added', 'https://nudger.fr/televiseurs/new-guide', '2026-12-02'],
    ])
  })

  it('sends added pages and recent updates only, capped', () => {
    const change = (url: string, kind: string, day: string | null) => ({
      url,
      type: 'blog',
      change: kind,
      path: url,
      day,
    })
    const changes = [
      change('u-old', 'updated', '2026-01-13'),
      change('u-recent', 'updated', '2026-12-04'),
      change('u-same-day', 'updated', '2026-12-03'),
      change('a-1', 'added', '2025-08-01'),
      change('r-1', 'removed', null),
    ]
    const { selected, dropped } = selectForSearchConsole(changes, {
      sinceDay: '2026-12-03',
    })
    expect(selected.map(item => item.url)).toEqual([
      'a-1',
      'u-recent',
      'u-same-day',
    ])
    expect(dropped).toEqual([])

    const many = Array.from({ length: 12 }, (_, index) =>
      change(`a-${index}`, 'added', '2026-12-04')
    )
    const capped = selectForSearchConsole(many, {
      sinceDay: '2026-12-03',
      max: 10,
    })
    expect(capped.selected).toHaveLength(10)
    expect(capped.dropped.map(item => item.url)).toEqual(['a-10', 'a-11'])
  })

  it('builds the routine variables as strings', () => {
    expect(
      searchConsolePayload({
        version: 'v1.0.99',
        selected: [
          { url: 'https://nudger.fr/blog/a', type: 'blog', change: 'added' },
          { url: 'https://nudger.fr/tv/b', type: 'guide', change: 'updated' },
        ],
      })
    ).toEqual({
      version: 'v1.0.99',
      count: '2',
      urls: '- https://nudger.fr/blog/a (nouvelle page, blog)\n- https://nudger.fr/tv/b (mise à jour, guide)',
    })
  })

  it('signs "<timestamp>.<body>" like Paperclip hmac_sha256', () => {
    // printf '%s' '1764892800.{"count":"1"}' | openssl dgst -sha256 -hmac 's3cret'
    expect(sign('s3cret', '1764892800', '{"count":"1"}')).toBe(
      'd02680459211a7d29b11e6d879f26df2989ab5afa0f7cdbda61c74295151e816'
    )
  })
})
