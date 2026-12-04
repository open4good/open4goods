import os from 'node:os'
import path from 'node:path'
import { promises as fs } from 'node:fs'
import type {
  ChildProcess,
  ExecException,
  ExecFileOptions,
} from 'node:child_process'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The callback overload used by `execFile` in releases.ts.
type ExecFileWithCallback = (
  file: string,
  args: readonly string[] | null | undefined,
  options: ExecFileOptions | null | undefined,
  callback:
    | ((error: ExecException | null, stdout: string, stderr: string) => void)
    | null
    | undefined
) => ChildProcess

const execFileMock = vi.fn<ExecFileWithCallback>()

vi.mock('node:child_process', async importOriginal => {
  const actual = await importOriginal<typeof import('node:child_process')>()

  return {
    ...actual,
    execFile: (...args: Parameters<ExecFileWithCallback>) =>
      execFileMock(...args),
    default: {
      ...actual,
      execFile: (...args: Parameters<ExecFileWithCallback>) =>
        execFileMock(...args),
    },
  }
})

describe('release utilities', () => {
  let tempRoot: string
  let outputReleasesDirectory: string
  let appReleasesDirectory: string
  let publicReleasesDirectory: string
  const gitDates = new Map<string, string>()
  let cwdSpy: ReturnType<typeof vi.spyOn>

  const writeReleaseNote = async (
    fileName: string,
    publishedAt: string,
    content: string,
    directory = outputReleasesDirectory
  ) => {
    const filePath = path.join(directory, fileName)
    await fs.writeFile(filePath, content)
    gitDates.set(filePath, publishedAt)
  }

  beforeEach(async () => {
    vi.resetModules()
    execFileMock.mockReset()
    gitDates.clear()

    tempRoot = await fs.mkdtemp(path.join(os.tmpdir(), 'releases-'))
    outputReleasesDirectory = path.join(
      tempRoot,
      '.output',
      'public',
      'reports',
      'releases'
    )
    appReleasesDirectory = path.join(
      tempRoot,
      'app',
      'public',
      'reports',
      'releases'
    )
    publicReleasesDirectory = path.join(
      tempRoot,
      'public',
      'reports',
      'releases'
    )
    await Promise.all([
      fs.mkdir(outputReleasesDirectory, { recursive: true }),
      fs.mkdir(appReleasesDirectory, { recursive: true }),
    ])

    await writeReleaseNote('v1.0.9.md', '2024-11-10T00:00:00.000Z', '# Older')
    await writeReleaseNote('v1.0.10.md', '2024-12-15T00:00:00.000Z', '# Newer')
    await writeReleaseNote(
      'v1.0.11.md',
      '2025-01-01T00:00:00.000Z',
      '# App',
      appReleasesDirectory
    )

    execFileMock.mockImplementation(
      (_command, args, _options, callback): ChildProcess => {
        const filePath =
          Array.isArray(args) && args.length > 0
            ? ((args as string[]).at(-1) ?? '')
            : ''
        const stdout = gitDates.get(filePath) ?? ''
        if (typeof callback === 'function') {
          callback(null, stdout ? `${stdout}\n` : '', '')
        }
        return {} as ChildProcess
      }
    )

    cwdSpy = vi.spyOn(process, 'cwd').mockReturnValue(tempRoot)
  })

  afterEach(async () => {
    cwdSpy?.mockRestore()
    await fs.rm(tempRoot, { recursive: true, force: true })
  })

  it('returns release notes from the public reports directory in descending order', async () => {
    const { getLatestRelease, getReleaseNotes } =
      await import('~~/server/utils/releases')

    const releases = await getReleaseNotes()

    expect(releases.map(release => release.slug)).toEqual(['v1.0.10', 'v1.0.9'])
    expect(releases[0]?.contentHtml).toContain('<h1>Newer</h1>')
    expect(execFileMock).toHaveBeenCalledTimes(2)

    const latestRelease = await getLatestRelease()
    expect(latestRelease?.slug).toBe('v1.0.10')
  })

  it('sorts releases by semantic version descending, not lexically or by date', async () => {
    const { compareReleasesDescending } =
      await import('~~/server/utils/releases')
    const sameDate = '2026-10-22T00:00:00.000Z'
    const note = (name: string) => ({
      name,
      slug: name,
      contentHtml: '',
      publishedAt: sameDate,
      summary: null,
      sections: [],
    })

    const sorted = ['v1.0.9', 'v1.0.41', 'v1.0.62', 'v1.0.100', 'v1.1.0']
      .map(note)
      .sort(compareReleasesDescending)
      .map(release => release.name)

    expect(sorted).toEqual([
      'v1.1.0',
      'v1.0.100',
      'v1.0.62',
      'v1.0.41',
      'v1.0.9',
    ])
  })

  it('falls back to app public releases when the build output is missing', async () => {
    await fs.rm(path.join(tempRoot, '.output'), {
      recursive: true,
      force: true,
    })
    gitDates.clear()
    await fs.rm(path.join(appReleasesDirectory, 'v1.0.11.md'), { force: true })

    await writeReleaseNote(
      'v1.0.1.md',
      '2024-10-10T00:00:00.000Z',
      '# App older',
      appReleasesDirectory
    )
    await writeReleaseNote(
      'v1.0.2.md',
      '2024-12-20T00:00:00.000Z',
      '# App newer',
      appReleasesDirectory
    )

    const { getReleaseNotes } = await import('~~/server/utils/releases')

    const releases = await getReleaseNotes()

    expect(releases.map(release => release.slug)).toEqual(['v1.0.2', 'v1.0.1'])
    expect(execFileMock).toHaveBeenCalledTimes(2)
  })

  it('ignores the legacy public releases directory (GOU-3542)', async () => {
    await fs.rm(path.join(tempRoot, '.output'), {
      recursive: true,
      force: true,
    })
    await fs.rm(path.join(tempRoot, 'app'), { recursive: true, force: true })
    await fs.mkdir(publicReleasesDirectory, { recursive: true })
    gitDates.clear()

    await fs.writeFile(
      path.join(publicReleasesDirectory, 'v0.9.9.md'),
      '# 🥳 Welcome to v0.9.9'
    )

    const { getReleaseNotes } = await import('~~/server/utils/releases')

    expect(await getReleaseNotes()).toEqual([])
  })

  it('returns only dated v1.x releases from the notes of the repository', async () => {
    const frontendRoot = path.resolve(
      path.dirname(new URL(import.meta.url).pathname),
      '..',
      '..'
    )
    await fs.rm(path.join(tempRoot, '.output'), {
      recursive: true,
      force: true,
    })
    await fs.rm(path.join(tempRoot, 'app'), { recursive: true, force: true })
    await fs.symlink(path.join(frontendRoot, 'app'), path.join(tempRoot, 'app'))
    gitDates.clear()

    const { getReleaseNotes } = await import('~~/server/utils/releases')
    const releases = await getReleaseNotes()

    await expect(
      fs.stat(path.join(frontendRoot, 'public', 'reports', 'releases'))
    ).rejects.toMatchObject({ code: 'ENOENT' })
    expect(releases.length).toBeGreaterThan(0)
    for (const release of releases) {
      expect(release.name).toMatch(/^v1\.\d+\.\d+$/)
      expect(release.publishedAt).not.toBeNull()
    }
    expect(releases.at(-1)?.name).toBe('v1.0.0')
  })

  it('refreshes the cached release notes when warming the cache', async () => {
    const { getReleaseNotes, warmReleaseCache } =
      await import('~~/server/utils/releases')

    await getReleaseNotes()

    await writeReleaseNote(
      'v1.0.12.md',
      '2025-01-01T00:00:00.000Z',
      'Fresh release'
    )

    const refreshedReleases = await warmReleaseCache()

    expect(refreshedReleases.map(release => release.slug)).toEqual([
      'v1.0.12',
      'v1.0.10',
      'v1.0.9',
    ])
    expect(execFileMock).toHaveBeenCalledTimes(5)
  })

  it('ignores latest.md and names that are not vX.Y.Z, and normalizes V1.0.52', async () => {
    await writeReleaseNote('latest.md', '2026-01-01T00:00:00.000Z', '# Latest')
    await writeReleaseNote('main.md', '2026-01-01T00:00:00.000Z', '# Main')
    await writeReleaseNote('v1.0.9.2.md', '2026-01-01T00:00:00.000Z', '# 4')
    await writeReleaseNote('V1.0.52.md', '2025-01-01T00:00:00.000Z', '# 52')

    const { getLatestRelease, getReleaseNotes } =
      await import('~~/server/utils/releases')

    expect((await getReleaseNotes()).map(release => release.name)).toEqual([
      'v1.0.52',
      'v1.0.10',
      'v1.0.9',
    ])
    expect((await getLatestRelease())?.name).toBe('v1.0.52')
  })

  it('reads the date, summary and sections of a generated note without git', async () => {
    await fs.writeFile(
      path.join(outputReleasesDirectory, 'v1.0.96.md'),
      [
        '---',
        'version: v1.0.96',
        'date: 2026-12-02T00:13:16.000Z',
        'previous: v1.0.95',
        '---',
        '',
        'Cette version apporte 1 nouveauté. À noter : offers\\_count.',
        '',
        '## Nouveautés',
        '',
        '- offers\\_count et \\<version\\> ([#3980](https://github.com/open4good/open4goods/pull/3980))',
        '',
        '## Maintenance',
        '',
        '- Mise à jour sans PR',
        '',
      ].join('\n')
    )

    const { getLatestRelease } = await import('~~/server/utils/releases')
    const release = await getLatestRelease()

    expect(release).toMatchObject({
      name: 'v1.0.96',
      publishedAt: '2026-12-02T00:13:16.000Z',
      summary: 'Cette version apporte 1 nouveauté. À noter : offers_count.',
      sections: [
        {
          key: 'features',
          title: 'Nouveautés',
          items: [
            {
              title: 'offers_count et <version>',
              pullRequest: 3980,
              url: 'https://github.com/open4good/open4goods/pull/3980',
            },
          ],
        },
        {
          key: 'maintenance',
          items: [{ title: 'Mise à jour sans PR', pullRequest: null }],
        },
      ],
    })
    expect(release?.contentHtml).not.toContain('version: v1.0.96')
    expect(release?.contentHtml).toContain('<h2>Nouveautés</h2>')
    // 2 legacy files only: the generated note does not ask git.
    expect(execFileMock).toHaveBeenCalledTimes(2)
  })

  it('leaves the date unknown rather than using the file time', async () => {
    await fs.writeFile(
      path.join(outputReleasesDirectory, 'v1.0.20.md'),
      '## Old'
    )

    const { getLatestRelease } = await import('~~/server/utils/releases')
    const release = await getLatestRelease()

    expect(release).toMatchObject({
      name: 'v1.0.20',
      publishedAt: null,
      summary: null,
      sections: [],
    })
  })
})
