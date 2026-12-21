// @vitest-environment node
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

import { afterAll, beforeAll, describe, expect, it } from 'vitest'

import {
  cleanTitle,
  parseSubject,
  previousVersionTag,
  renderBody,
  renderFrontMatter,
  summarize,
  versionsToGenerate,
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

  it('generates every vX.Y.Z tag from the floor on, by version, lowercase first', () => {
    const tags = [
      'v0.9.9',
      'v0.9.100',
      'v0.3.7.1',
      'V1.0.9',
      'v1.0.16',
      'v1.0.49',
      'V1.0.52',
      'v1.0.53',
      'v1.0.100',
      'v1.0.54',
      'V1.0.60',
      'V1.0.61',
      'v1.0.61',
      'archive/pre-reset-2026-10-04',
      'baseline',
      '0.4.5.3',
      '',
    ]
    expect(versionsToGenerate(tags, 'v1.0.54')).toEqual([
      'v1.0.54',
      'V1.0.60',
      'v1.0.61',
      'v1.0.100',
    ])
    expect(versionsToGenerate(tags, 'v2.0.0')).toEqual([])
    expect(() => versionsToGenerate(tags, 'main')).toThrow()
  })
})

describe('release-notes --all', () => {
  const script = fileURLToPath(new URL('./release-notes.mjs', import.meta.url))
  // No user nor system git config (signing, hooks): the same repository on every machine.
  // Nor the repository of a calling git hook (GIT_DIR, GIT_INDEX_FILE...): git must find the temporary one.
  const inherited = Object.fromEntries(
    Object.entries(process.env).filter(
      ([name]) =>
        ![
          'GIT_DIR',
          'GIT_INDEX_FILE',
          'GIT_WORK_TREE',
          'GIT_OBJECT_DIRECTORY',
          'GIT_ALTERNATE_OBJECT_DIRECTORIES',
          'GIT_COMMON_DIR',
        ].includes(name)
    )
  )
  const env = {
    ...inherited,
    GIT_CONFIG_GLOBAL: '/dev/null',
    GIT_CONFIG_NOSYSTEM: '1',
    GIT_AUTHOR_NAME: 'Test',
    GIT_AUTHOR_EMAIL: 'test@example.org',
    GIT_COMMITTER_NAME: 'Test',
    GIT_COMMITTER_EMAIL: 'test@example.org',
  }
  let root: string
  let repository: string

  const git = (...args: string[]) =>
    execFileSync('git', args, { cwd: repository, env, encoding: 'utf-8' })
  const commit = (subject: string, ...tags: string[]) => {
    git('commit', '--quiet', '--allow-empty', '-m', subject)
    tags.forEach(tag => git('tag', tag))
  }
  const releaseNotes = (...args: string[]) =>
    execFileSync(process.execPath, [script, ...args], {
      cwd: repository,
      env,
      encoding: 'utf-8',
      stdio: ['ignore', 'pipe', 'pipe'],
    })
  const generate = (name: string, since = 'v1.0.54') => {
    const output = join(root, name)
    releaseNotes('--all', '--since', since, '--output-dir', output)
    return output
  }

  beforeAll(() => {
    root = mkdtempSync(join(tmpdir(), 'release-notes-'))
    repository = join(root, 'repository')
    execFileSync('git', ['init', '--quiet', repository], { env })
    commit('chore: start (#1)', 'v0.9.9', 'v1.0.16')
    commit('feat: ancienne fiche (#2)', 'V1.0.53')
    commit('feat: comparateur (GOU-1) (#3)', 'v1.0.54')
    commit('fix: prix arrondis (#4)', 'V1.0.55')
    commit('perf: images allégées (#5)', 'v1.0.56', 'archive/x')
    // A tag that HEAD does not contain: a hotfix branch, or main deployed from an older tag.
    git('checkout', '--quiet', '-b', 'hotfix')
    commit('fix: correctif isolé (#6)', 'v1.0.57')
    git('checkout', '--quiet', '-')
    commit('chore: après la release (#7)')
  })

  afterAll(() => {
    rmSync(root, { recursive: true, force: true })
  })

  it('writes the tags of HEAD from the floor on, previous searched among all the tags', () => {
    const output = generate('all')

    expect(readdirSync(output).sort()).toEqual([
      'V1.0.55.md',
      'v1.0.54.md',
      'v1.0.56.md',
    ])
    const v1054 = readFileSync(join(output, 'v1.0.54.md'), 'utf-8')
    expect(v1054).toMatch(
      /^---\nversion: v1\.0\.54\ndate: .+\nprevious: V1\.0\.53\n---\n/
    )
    expect(v1054).toContain('- Comparateur ([#3]')
    expect(v1054).not.toContain('Ancienne fiche')
    // Same file as the one-version mode run by the release for the GitHub Release body.
    expect(readFileSync(join(output, 'v1.0.56.md'), 'utf-8')).toBe(
      releaseNotes('--to', 'v1.0.56')
    )
  })

  it('writes nothing newer than the deployed tag', () => {
    git('checkout', '--quiet', 'v1.0.54')
    try {
      expect(readdirSync(generate('redeploy'))).toEqual(['v1.0.54.md'])
    } finally {
      git('checkout', '--quiet', '-')
    }
  })

  it('fails when HEAD holds no tag from the floor on', () => {
    expect(() => generate('none', 'v2.0.0')).toThrow(/No vX\.Y\.Z tag/)
  })
})
