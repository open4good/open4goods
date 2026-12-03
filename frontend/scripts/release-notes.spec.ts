// @vitest-environment node
import { describe, expect, it } from 'vitest'

import {
  cleanTitle,
  parseSubject,
  previousVersionTag,
  renderBody,
  renderFrontMatter,
  summarize,
} from './release-notes.mjs'

const PR = 'https://github.com/open4good/open4goods/pull/'

describe('release-notes', () => {
  it.each([
    [
      'feat(opendata): miroir data.gouv.fr (GOU-2241) (#3827)',
      'features',
      'opendata',
      false,
    ],
    ['feat(mcp)!: outils renommés (#3900)', 'features', 'mcp', true],
    ['fix: unités affichées (#3835)', 'fixes', null, false],
    ['fix(deps): bump vue to 3.6 (#3901)', 'maintenance', 'deps', false],
    [
      'chore(deps): update actions/checkout (#3902)',
      'maintenance',
      'deps',
      false,
    ],
    [
      'perf(frontend): CSS allégées (GOU-2915) (#3833)',
      'performance',
      'frontend',
      false,
    ],
    [
      'content(blog): publication (GOU-3431) (GOU-3070) (#4010)',
      'maintenance',
      'blog',
      false,
    ],
    ['Update README.md (#12)', 'maintenance', null, false],
  ])('classifies %s', (subject, section, scope, breaking) => {
    expect(parseSubject(subject)).toMatchObject({ section, scope, breaking })
  })

  it('keeps the PR number and cleans the title', () => {
    expect(
      parseSubject(
        'refactor(reference): sélection extraite (GOU-3303, PR A) (#3956)'
      )
    ).toMatchObject({
      type: 'refactor',
      title: 'sélection extraite',
      pullRequest: 3956,
    })
    expect(parseSubject('Update README.md').pullRequest).toBeNull()
    expect(cleanTitle('fiche publiée (GOU-1) (GOU-2).')).toBe('fiche publiée')
  })

  it('renders one linked line per PR in non-empty French sections', () => {
    const body = renderBody([
      'feat(opendata): miroir data.gouv.fr (GOU-2241) (#3827)',
      'feat(mcp)!: outils renommés (#3900)',
      'fix(front): unités affichées (#3835)',
      'chore(deps): update vue (#3902)',
      'ci(release): notes par PR release-notes/<version> (#3970)',
      'feat(reference): matchGtin avec CATEGORY_CONFLICT (#3971)',
    ])

    expect(body).toContain(
      `## Nouveautés\n\n- Miroir data.gouv.fr ([#3827](${PR}3827))\n` +
        `- Outils renommés (changement incompatible) ([#3900](${PR}3900))\n` +
        `- matchGtin avec CATEGORY\\_CONFLICT ([#3971](${PR}3971))`
    )
    expect(body).toContain(
      `## Correctifs\n\n- Unités affichées ([#3835](${PR}3835))`
    )
    expect(body).toContain(
      `## Maintenance\n\n- Update vue ([#3902](${PR}3902))\n` +
        `- Notes par PR release-notes/\\<version\\> ([#3970](${PR}3970))`
    )
    expect(body).not.toContain('## Performance')
    expect(body).not.toMatch(/Welcome|Nothing|day\(s\)|GOU-|\(#\d+\)/)
  })

  it('summarizes features first, then fixes, else maintenance', () => {
    const entries = (...subjects: string[]) => subjects.map(parseSubject)

    expect(
      summarize(
        entries(
          'feat: a (#1)',
          'feat: b, c (#2)',
          'feat: d (#3)',
          'feat: e (#4)',
          'fix: f (#5)',
          'chore: g (#6)'
        )
      )
    ).toBe(
      'Cette version apporte 4 nouveautés et 1 correctif. À noter : a ; b, c ; d. ' +
        'Elle comprend aussi 1 changement de maintenance.'
    )
    expect(
      summarize(entries('fix: f (#5)', 'fix: g (#6)', 'perf: h (#7)'))
    ).toBe(
      'Cette version apporte 2 correctifs et 1 amélioration de performance. À noter : f ; g.'
    )
    expect(summarize(entries('chore: g (#6)', 'fix(deps): x (#8)'))).toBe(
      'Version de maintenance.'
    )
    expect(summarize([])).toBe('Version de maintenance.')
  })

  it('writes the front matter read by the release pages', () => {
    expect(
      renderFrontMatter({
        version: 'v1.0.96',
        date: '2026-12-02T00:13:16.000Z',
        previous: 'v1.0.95',
      })
    ).toBe(
      '---\nversion: v1.0.96\ndate: 2026-12-02T00:13:16.000Z\nprevious: v1.0.95\n---\n\n'
    )
    expect(
      renderFrontMatter({ version: 'v1.0.0', date: 'd', previous: null })
    ).not.toContain('previous')
  })

  it('picks the previous vX.Y.Z tag by version, not by name or date', () => {
    const tags = [
      'v1.0.9',
      'v1.0.100',
      'v1.0.95',
      'V1.0.52',
      'latest',
      'v2.0.0',
    ]
    expect(previousVersionTag(tags, 'v1.0.96')).toBe('v1.0.95')
    expect(previousVersionTag(tags, 'v1.0.101')).toBe('v1.0.100')
    expect(previousVersionTag(tags, 'v1.0.9')).toBeNull()
    expect(() => previousVersionTag(tags, 'main')).toThrow()
  })
})
