import { execFile } from 'node:child_process'
import { promises as fs } from 'node:fs'
import path from 'node:path'
import { promisify } from 'node:util'
import DOMPurify from 'isomorphic-dompurify'
import MarkdownIt from 'markdown-it'
import type {
  ReleaseNote,
  ReleaseNoteItem,
  ReleaseNoteSection,
  ReleaseNoteSectionKey,
} from '~~/types/releases'

const execFileAsync = promisify(execFile)
const markdown = new MarkdownIt({
  html: true,
  linkify: true,
  breaks: true,
})

const PROJECT_ROOT = path.resolve(process.cwd())
// Build output (beta, prod), then the notes written by the generator (dev). The legacy
// `public/reports/releases` (v0.9.x notes without date) is not read (GOU-3542).
const RELEASES_DIRECTORY_CANDIDATES = [
  path.join(PROJECT_ROOT, '.output', 'public', 'reports', 'releases'),
  path.join(PROJECT_ROOT, 'app', 'public', 'reports', 'releases'),
]

let cachedReleasesDirectory: string | null = null

let cachedReleaseNotes: ReleaseNote[] | null = null

// Only `vX.Y.Z.md` files are releases: `latest.md` and other names are ignored (GOU-3477).
const RELEASE_FILE_NAME = /^v(\d+\.\d+\.\d+)\.md$/i
const FRONT_MATTER = /^---\r?\n([\s\S]*?)\r?\n---\r?\n?/
// Section titles and item lines written by scripts/release-notes.mjs.
const SECTION_KEYS: Record<string, ReleaseNoteSectionKey> = {
  Nouveautés: 'features',
  Correctifs: 'fixes',
  Performance: 'performance',
  Maintenance: 'maintenance',
}
const SECTION_ITEM = /^- (.+?)(?: \(\[#(\d+)\]\((https:\/\/[^)\s]+)\)\))?$/
const MARKDOWN_ESCAPE = /\\([\\`*_[\]<>])/g

export const releaseNameFromFile = (fileName: string): string | null => {
  const match = RELEASE_FILE_NAME.exec(fileName)
  return match ? `v${match[1]}` : null
}

const unescapeMarkdown = (text: string): string =>
  text.replace(MARKDOWN_ESCAPE, '$1')

export const parseFrontMatter = (
  rawContent: string
): { data: Record<string, string> | null; body: string } => {
  const match = FRONT_MATTER.exec(rawContent)
  if (!match) {
    return { data: null, body: rawContent }
  }

  const data: Record<string, string> = {}
  for (const line of (match[1] ?? '').split(/\r?\n/)) {
    const separator = line.indexOf(':')
    if (separator > 0) {
      data[line.slice(0, separator).trim()] = line.slice(separator + 1).trim()
    }
  }

  return { data, body: rawContent.slice(match[0].length) }
}

/** Summary (text before the first `## `) and sections of a generated release note body. */
export const parseReleaseBody = (
  body: string
): { summary: string | null; sections: ReleaseNoteSection[] } => {
  const summaryLines: string[] = []
  const sections: ReleaseNoteSection[] = []
  let current: ReleaseNoteSection | null = null
  let inSections = false

  for (const line of body.split(/\r?\n/)) {
    const heading = /^## (.+)$/.exec(line)
    if (heading) {
      inSections = true
      const title = (heading[1] ?? '').trim()
      const key = SECTION_KEYS[title]
      current = key ? { key, title, items: [] } : null
      if (current) {
        sections.push(current)
      }
      continue
    }

    if (!inSections) {
      summaryLines.push(line)
      continue
    }

    const item = current ? SECTION_ITEM.exec(line) : null
    if (current && item) {
      const entry: ReleaseNoteItem = {
        title: unescapeMarkdown(item[1] ?? ''),
        pullRequest: item[2] ? Number(item[2]) : null,
        url: item[3] ?? null,
      }
      current.items.push(entry)
    }
  }

  const summary = unescapeMarkdown(summaryLines.join(' ').trim())
  return { summary: summary || null, sections }
}

const parseDate = (value: string | undefined): string | null => {
  const time = value ? Date.parse(value) : Number.NaN
  return Number.isNaN(time) ? null : new Date(time).toISOString()
}

const parseVersion = (name: string): number[] | null => {
  const match = /^v?(\d+(?:\.\d+)*)/i.exec(name)
  return match?.[1] ? match[1].split('.').map(Number) : null
}

export const compareReleasesDescending = (
  left: ReleaseNote,
  right: ReleaseNote
): number => {
  const leftParts = parseVersion(left.name)
  const rightParts = parseVersion(right.name)

  if (leftParts && rightParts) {
    const length = Math.max(leftParts.length, rightParts.length)
    for (let index = 0; index < length; index += 1) {
      const diff = (rightParts[index] ?? 0) - (leftParts[index] ?? 0)
      if (diff !== 0) {
        return diff
      }
    }
  } else if (leftParts || rightParts) {
    return leftParts ? -1 : 1
  }

  return (
    (right.publishedAt ? Date.parse(right.publishedAt) : 0) -
    (left.publishedAt ? Date.parse(left.publishedAt) : 0)
  )
}

const getCreationDateFromGit = async (
  filePath: string
): Promise<string | null> => {
  try {
    const gitResult = await execFileAsync(
      'git',
      [
        'log',
        '--diff-filter=A',
        '--follow',
        '--format=%cI',
        '-1',
        '--',
        filePath,
      ],
      { cwd: PROJECT_ROOT }
    )

    const stdout =
      typeof gitResult === 'string' ? gitResult : (gitResult.stdout ?? '')
    const isoDate = stdout.trim().split('\n').filter(Boolean).at(-1)

    return isoDate ?? null
  } catch (error: unknown) {
    console.warn('Unable to compute release creation date from git', error)
    return null
  }
}

const resolveReleasesDirectory = async (): Promise<string> => {
  if (cachedReleasesDirectory) {
    return cachedReleasesDirectory
  }

  for (const candidate of RELEASES_DIRECTORY_CANDIDATES) {
    try {
      const stats = await fs.stat(candidate)
      if (stats.isDirectory()) {
        cachedReleasesDirectory = candidate
        return cachedReleasesDirectory
      }
    } catch (error: unknown) {
      if ((error as NodeJS.ErrnoException).code !== 'ENOENT') {
        throw error
      }
    }
  }

  cachedReleasesDirectory = RELEASES_DIRECTORY_CANDIDATES.at(-1) ?? PROJECT_ROOT
  return cachedReleasesDirectory
}

const buildReleaseNote = async (
  releasesDirectory: string,
  fileName: string
): Promise<ReleaseNote | null> => {
  const name = releaseNameFromFile(fileName)
  if (!name) {
    return null
  }

  const fullPath = path.join(releasesDirectory, fileName)
  const rawContent = await fs.readFile(fullPath, 'utf-8')
  const { data, body } = parseFrontMatter(rawContent)
  // Never the file time: in the deployed image it is the build or start time.
  const publishedAt =
    parseDate(data?.date) ?? (await getCreationDateFromGit(fullPath))
  const { summary, sections } = data
    ? parseReleaseBody(body)
    : { summary: null, sections: [] }

  return {
    name,
    slug: name,
    contentHtml: DOMPurify.sanitize(markdown.render(body)),
    publishedAt,
    summary,
    sections,
  }
}

export const getReleaseNotes = async (): Promise<ReleaseNote[]> => {
  if (cachedReleaseNotes) {
    return cachedReleaseNotes
  }

  try {
    const releasesDirectory = await resolveReleasesDirectory()
    // Lowercase `v` first, so that `v1.0.52.md` wins over a duplicate `V1.0.52.md`.
    const files = (await fs.readdir(releasesDirectory)).sort(
      (left, right) =>
        Number(left.startsWith('V')) - Number(right.startsWith('V'))
    )
    const releases = (
      await Promise.all(
        files.map(fileName => buildReleaseNote(releasesDirectory, fileName))
      )
    ).filter(
      (release, index, list): release is ReleaseNote =>
        release !== null &&
        list.findIndex(other => other?.name === release.name) === index
    )

    cachedReleaseNotes = releases.sort(compareReleasesDescending)

    return cachedReleaseNotes
  } catch (error: unknown) {
    console.error('Failed to read release notes', error)
    cachedReleaseNotes = []
    return cachedReleaseNotes
  }
}

export const warmReleaseCache = async (): Promise<ReleaseNote[]> => {
  cachedReleaseNotes = null
  cachedReleasesDirectory = null
  return getReleaseNotes()
}

export const getLatestRelease = async (): Promise<ReleaseNote | null> => {
  const releases = await getReleaseNotes()

  return releases[0] ?? null
}
