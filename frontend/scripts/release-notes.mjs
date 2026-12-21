#!/usr/bin/env node
/**
 * Release notes in French, built from the squash commits of `git log <from>..<to>` (GOU-3477).
 *
 * Every commit of main is a squash titled `type(scope)!: title (GOU-…) (#N)`: no GitHub API nor token is needed.
 * The output is read by frontend/server/utils/releases.ts (front matter, summary, `## <section>` lists).
 *
 * Usage: node scripts/release-notes.mjs --to v1.0.96 [--from v1.0.95] [--output <file>] [--body-output <file>]
 *   --from         previous tag; defaults to the previous `vX.Y.Z` tag by version, not by date
 *   --output       Markdown with front matter (frontend/app/public/reports/releases/<version>.md); stdout if absent
 *   --body-output  same Markdown without front matter (body of the GitHub Release)
 *
 * Usage: node scripts/release-notes.mjs --all --since v1.0.54 --output-dir <directory>
 *   Writes `<tag>.md` with front matter for every `vX.Y.Z` tag from `--since` on that HEAD contains
 *   (`git tag --merged HEAD`), overwriting without deleting. Run by every frontend build, beta and prod (GOU-4821).
 */
import { execFileSync } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

export const PULL_REQUEST_URL = 'https://github.com/open4good/open4goods/pull/'

export const SECTIONS = [
  { key: 'features', title: 'Nouveautés' },
  { key: 'fixes', title: 'Correctifs' },
  { key: 'performance', title: 'Performance' },
  { key: 'maintenance', title: 'Maintenance' },
]

const VERSION_TAG = /^v(\d+)\.(\d+)\.(\d+)$/i
const CONVENTIONAL = /^([a-z]+)(?:\(([^()]*)\))?(!)?:\s*(.+)$/i
const PULL_REQUEST_SUFFIX = /\s*\(#(\d+)\)\s*$/
const ISSUE_REFERENCES = /\s*\([^()]*\bGOU-\d+[^()]*\)/g
const PULL_REQUEST_REFERENCES = /\s*\(#\d+\)/g

/** Title without `type(scope):`, `(GOU-…)` nor `(#N)`, and without trailing dot. */
export function cleanTitle(title) {
  return title
    .replace(ISSUE_REFERENCES, '')
    .replace(PULL_REQUEST_REFERENCES, '')
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/[\s.]+$/, '')
}

export function classify(type, scope) {
  if (scope === 'deps' || type === 'deps') {
    return 'maintenance'
  }
  switch (type) {
    case 'feat':
    case 'feature':
      return 'features'
    case 'fix':
      return 'fixes'
    case 'perf':
      return 'performance'
    default:
      return 'maintenance'
  }
}

/** Splits a squash commit subject into its Conventional Commits parts and PR number. */
export function parseSubject(subject) {
  let text = subject.trim()
  let pullRequest = null
  const pullRequestMatch = PULL_REQUEST_SUFFIX.exec(text)
  if (pullRequestMatch) {
    pullRequest = Number(pullRequestMatch[1])
    text = text.slice(0, pullRequestMatch.index)
  }

  const conventional = CONVENTIONAL.exec(text)
  const type = conventional ? conventional[1].toLowerCase() : null
  const scope = conventional?.[2]?.trim().toLowerCase() || null

  return {
    type,
    scope,
    breaking: Boolean(conventional?.[3]),
    title: cleanTitle(conventional ? conventional[4] : text),
    pullRequest,
    section: classify(type, scope),
  }
}

// Only a plain lowercase first word: identifiers such as `matchGtin` or `offers_count` keep their case.
const capitalize = text =>
  /^\p{Ll}+(?![\p{L}\p{N}_./:-])/u.test(text)
    ? text.charAt(0).toLocaleUpperCase('fr') + text.slice(1)
    : text

// Titles are plain text: `<version>` would be read as HTML, `*` or `_` as emphasis.
export const escapeMarkdown = text => text.replace(/[\\`*_[\]<>]/g, '\\$&')

const plural = (count, singular, pluralForm) =>
  `${count} ${count > 1 ? pluralForm : singular}`

const joinFrench = items =>
  items.length > 1
    ? `${items.slice(0, -1).join(', ')} et ${items.at(-1)}`
    : (items[0] ?? '')

/** 1 to 3 sentences derived from the entries: counts, highlights (feat, else fix, else perf), maintenance. */
export function summarize(entries) {
  const bySection = key => entries.filter(entry => entry.section === key)
  const features = bySection('features')
  const fixes = bySection('fixes')
  const performance = bySection('performance')
  const maintenance = bySection('maintenance')

  const counts = [
    features.length && plural(features.length, 'nouveauté', 'nouveautés'),
    fixes.length && plural(fixes.length, 'correctif', 'correctifs'),
    performance.length &&
      plural(
        performance.length,
        'amélioration de performance',
        'améliorations de performance'
      ),
  ].filter(Boolean)

  if (counts.length === 0) {
    return 'Version de maintenance.'
  }

  const highlights = [features, fixes, performance].find(list => list.length)
  // Titles often contain commas: highlights are separated by semicolons.
  const sentences = [
    `Cette version apporte ${joinFrench(counts)}.`,
    `À noter : ${highlights
      .slice(0, 3)
      .map(entry => escapeMarkdown(entry.title))
      .join(' ; ')}.`,
  ]
  if (maintenance.length) {
    sentences.push(
      `Elle comprend aussi ${plural(maintenance.length, 'changement', 'changements')} de maintenance.`
    )
  }
  return sentences.join(' ')
}

const formatEntry = entry => {
  const breaking = entry.breaking ? ' (changement incompatible)' : ''
  const link = entry.pullRequest
    ? ` ([#${entry.pullRequest}](${PULL_REQUEST_URL}${entry.pullRequest}))`
    : ''
  return `- ${escapeMarkdown(capitalize(entry.title))}${breaking}${link}`
}

/** Markdown body: summary, then one `## <section>` list per non-empty section. */
export function renderBody(subjects) {
  const entries = subjects.map(parseSubject).filter(entry => entry.title)
  const blocks = [summarize(entries)]
  for (const { key, title } of SECTIONS) {
    const lines = entries
      .filter(entry => entry.section === key)
      .map(formatEntry)
    if (lines.length) {
      blocks.push(`## ${title}\n\n${lines.join('\n')}`)
    }
  }
  return `${blocks.join('\n\n')}\n`
}

export function renderFrontMatter({ version, date, previous }) {
  const lines = [`version: ${version}`, `date: ${date}`]
  if (previous) {
    lines.push(`previous: ${previous}`)
  }
  return `---\n${lines.join('\n')}\n---\n\n`
}

const parseVersion = tag => VERSION_TAG.exec(tag)?.slice(1).map(Number) ?? null

const compareVersions = (left, right) => {
  for (let index = 0; index < 3; index += 1) {
    const diff = left[index] - right[index]
    if (diff !== 0) {
      return diff
    }
  }
  return 0
}

/** Greatest `vX.Y.Z` tag lower than `to`, or null. */
export function previousVersionTag(tags, to) {
  const target = parseVersion(to)
  if (!target) {
    throw new Error(`--to ${to} is not a vX.Y.Z tag: pass --from explicitly`)
  }
  let best = null
  for (const tag of tags) {
    const version = parseVersion(tag)
    if (
      version &&
      compareVersions(version, target) < 0 &&
      (!best || compareVersions(version, best.version) > 0)
    ) {
      best = { tag, version }
    }
  }
  return best?.tag ?? null
}

/**
 * `vX.Y.Z` tags (any case) from `since` on, sorted by version; a lowercase tag wins over its `V` twin, as in
 * frontend/server/utils/releases.ts. `tags` is the output of `git tag --merged HEAD`.
 */
export function versionsToGenerate(tags, since) {
  const floor = parseVersion(since)
  if (!floor) {
    throw new Error(`--since ${since} is not a vX.Y.Z tag`)
  }
  const byVersion = new Map()
  for (const tag of tags.map(name => name.trim())) {
    const version = parseVersion(tag)
    if (!version || compareVersions(version, floor) < 0) {
      continue
    }
    const key = version.join('.')
    if (!byVersion.has(key) || tag.startsWith('v')) {
      byVersion.set(key, { tag, version })
    }
  }
  return [...byVersion.values()]
    .sort((left, right) => compareVersions(left.version, right.version))
    .map(({ tag }) => tag)
}

const git = (...args) =>
  execFileSync('git', args, { encoding: 'utf-8', maxBuffer: 64 * 1024 * 1024 })

/** Creator date of the tag (tagger date, or commit date for a lightweight tag), as ISO UTC. */
const refDate = ref => {
  const tagDate = git(
    'for-each-ref',
    '--format=%(creatordate:iso-strict)',
    `refs/tags/${ref}`
  ).trim()
  const date = tagDate || git('log', '-1', '--format=%cI', ref).trim()
  return new Date(date).toISOString()
}

export function buildReleaseNotes({ from, to, tags }) {
  const previous =
    from ?? previousVersionTag(tags ?? git('tag', '--list').split('\n'), to)
  const range = previous ? `${previous}..${to}` : to
  const subjects = git(
    'log',
    '--first-parent',
    '--reverse',
    '--format=%s',
    range
  )
    .split('\n')
    .filter(Boolean)
  const body = renderBody(subjects)
  const frontMatter = renderFrontMatter({
    version: to,
    date: refDate(to),
    previous,
  })
  return { body, markdown: frontMatter + body }
}

/**
 * Notes of every version from `since` on that HEAD contains, written to `<outputDir>/<tag>.md`. `previous` is still
 * searched among all the tags, as with `--to`, so both modes write the same file. Throws when no tag is selected:
 * a checkout without tags or history would otherwise build a site without its recent versions.
 */
export function writeAllReleaseNotes({ since, outputDir }) {
  const versions = versionsToGenerate(
    git('tag', '--merged', 'HEAD').split('\n'),
    since
  )
  if (versions.length === 0) {
    throw new Error(
      `No vX.Y.Z tag from ${since} on in HEAD: fetch the tags and the history (fetch-depth: 0)`
    )
  }
  const tags = git('tag', '--list').split('\n')
  mkdirSync(outputDir, { recursive: true })
  for (const to of versions) {
    const { markdown } = buildReleaseNotes({ to, tags })
    writeFileSync(path.join(outputDir, `${to}.md`), markdown)
  }
  return versions
}

const FLAGS = ['all']
const VALUES = ['from', 'to', 'output', 'body-output', 'since', 'output-dir']

const parseArguments = argv => {
  const options = {}
  for (let index = 0; index < argv.length; index += 1) {
    const name = argv[index]?.replace(/^--/, '')
    if (FLAGS.includes(name)) {
      options[name] = true
      continue
    }
    const value = argv[index + 1]
    if (!VALUES.includes(name) || !value || value.startsWith('--')) {
      throw new Error(`Unexpected argument: ${argv[index]}`)
    }
    options[name] = value
    index += 1
  }
  if (options.all) {
    if (!options.since || !options['output-dir']) {
      throw new Error('--all needs --since <tag> and --output-dir <directory>')
    }
    if (
      options.to ||
      options.from ||
      options.output ||
      options['body-output']
    ) {
      throw new Error('--all takes no --to, --from, --output nor --body-output')
    }
  } else if (!options.to) {
    throw new Error('--to <tag> (or --all) is required')
  }
  return options
}

const writeOneReleaseNote = options => {
  const { body, markdown } = buildReleaseNotes(options)
  if (options['body-output']) {
    writeFileSync(options['body-output'], body)
  }
  if (options.output) {
    writeFileSync(options.output, markdown)
  } else {
    process.stdout.write(markdown)
  }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const options = parseArguments(process.argv.slice(2))
  if (options.all) {
    const versions = writeAllReleaseNotes({
      since: options.since,
      outputDir: options['output-dir'],
    })
    console.log(
      `${versions.length} release notes (${versions[0]} to ${versions.at(-1)}) written to ${options['output-dir']}`
    )
  } else {
    writeOneReleaseNote(options)
  }
}
