import { execFileSync } from 'node:child_process'
import { resolve } from 'node:path'
import * as mdi from '@mdi/js'
import { describe, expect, it } from 'vitest'
import { mdiIconPaths } from './mdi-icons'

const toExportName = (iconName: string) =>
  `mdi${iconName
    .slice('mdi-'.length)
    .split('-')
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join('')}`

const mdiExports = mdi as Record<string, string>

describe('mdi icon table', () => {
  it('maps every entry to its @mdi/js path', () => {
    for (const [name, path] of Object.entries(mdiIconPaths)) {
      expect(path, name).toBe(mdiExports[toExportName(name)])
    }
  })

  it('covers every mdi-* icon name used in the repository', () => {
    const repoRoot = resolve(__dirname, '../../..')
    const output = execFileSync(
      'git',
      [
        'grep',
        '-hoE',
        'mdi-[a-z0-9]+(-[a-z0-9]+)*',
        '--',
        'frontend/app',
        'frontend/content',
        'frontend/shared/utils',
        'front-api/src/main',
        'verticals/src/main/resources',
        ':!*.spec.ts',
        // READMEs and release notes: prose, an icon named there is not rendered (GOU-4813).
        ':!frontend/app/*.md',
        ':!*/README.md',
        ':!frontend/app/utils/mdi-icons.ts',
      ],
      { cwd: repoRoot, encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 }
    )
    // The docs pages render the `icon:` of their front matter; their prose stays out of the check.
    const docsIcons = execFileSync(
      'git',
      ['grep', '-hE', '^icon: ', '--', 'docs/fr', 'docs/en'],
      { cwd: repoRoot, encoding: 'utf8' }
    ).matchAll(/mdi-[a-z0-9-]+/g)
    const used = new Set([
      ...output.split('\n').filter(Boolean),
      ...[...docsIcons].map(([name]) => name),
    ])
    // Names that look like icons but are not (e.g. the registry file name).
    const notIcons = new Set(['mdi-icons'])
    // An unregistered name renders an empty SVG, even when it does not exist in @mdi/js.
    const missing = [...used].filter(
      name => !notIcons.has(name) && !(name in mdiIconPaths)
    )

    expect(missing).toEqual([])
  })
})
