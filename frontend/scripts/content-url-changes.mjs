#!/usr/bin/env node
/**
 * Public URLs of the blog posts and buying guides that a release adds, updates or removes (GOU-3632).
 *
 * One computation for every consumer: the « Search Console » step of releaseDeployProd.yml posts the added and
 * updated URLs to a Paperclip routine (the Web agent clicks « Demander l'indexation », Google has no API for it), and
 * IndexNow can read the same JSON. Node builtins only: the release runs it from the deploy-tools checkout, without
 * node_modules; git runs on the checked out tag.
 *
 * A file of the range counts by its front matter, not by its diff, so a typo fix or a mass edit sends nothing:
 * - added: live at `to` and not live at `from` (new file, or `draft: true` flipped to false);
 * - updated: live at both, and `updatedAt` (or `date`) changed;
 * - removed: live at `from` and not live at `to` (deleted, or put back in draft).
 * Live means `draft` is not true, `published` is not false, `noindex` is not true and, for a guide, its vertical is
 * enabled. Blog: `frontend/content/blog/fr/<slug>.md` → `/blog/<slug>`. Guide:
 * `verticals/src/main/resources/guides/<vertical>/<slug>.md` → `/<fr verticalHomeUrl>/<slug>`, or `/guides/<slug>`
 * for `default`.
 *
 * Usage: node frontend/scripts/content-url-changes.mjs --to v1.0.99 [--from v1.0.98] [--output <file>]
 *          [--post-search-console]
 *   --from                 previous prod release; defaults to the greatest `vX.Y.Z` GitHub Release below `--to`
 *                          (`gh release list`), else the previous `vX.Y.Z` tag
 *   --output               JSON file; stdout if absent
 *   --post-search-console  posts the Search Console selection to SEARCH_CONSOLE_WEBHOOK_URL, signed with
 *                          SEARCH_CONSOLE_WEBHOOK_SECRET (Paperclip `hmac_sha256`); not configured or empty = no call
 */
import { execFileSync } from 'node:child_process'
import { createHmac } from 'node:crypto'
import { appendFileSync, writeFileSync } from 'node:fs'
import { posix } from 'node:path'
import { fileURLToPath } from 'node:url'

import { previousVersionTag } from './release-notes.mjs'

export const SITE = 'https://nudger.fr'
export const BLOG_DIR = 'frontend/content/blog/fr'
export const GUIDES_DIR = 'verticals/src/main/resources/guides'
export const VERTICALS_DIR = 'verticals/src/main/resources/verticals'

/** Google's quota for « Demander l'indexation » is small and unpublished (about 10 a day). */
export const SEARCH_CONSOLE_MAX_URLS = 10

const SCALAR = /^([A-Za-z][\w-]*):\s*(.*?)\s*$/

const unquote = value => {
  const quoted = /^"(.*)"$/.exec(value) ?? /^'(.*)'$/.exec(value)
  return quoted ? quoted[1] : value
}

/** Top-level scalars of the leading `---` block: strings, and `true`/`false` as booleans. */
export function parseFrontMatter(markdown) {
  const lines = (markdown ?? '').split(/\r?\n/)
  if (lines[0]?.trim() !== '---') {
    return {}
  }
  const result = {}
  for (const line of lines.slice(1)) {
    if (line.trim() === '---') {
      break
    }
    const match = SCALAR.exec(line)
    if (!match || match[2] === '') {
      continue
    }
    const value = unquote(match[2].replace(/\s+#.*$/, ''))
    result[match[1]] =
      value === 'true' ? true : value === 'false' ? false : value
  }
  return result
}

/** `enabled` and the French `i18n.fr.verticalHomeUrl` of a vertical YAML, read line by line. */
export function parseVertical(yaml) {
  let enabled = false
  let homeUrl = null
  let section = null
  for (const line of (yaml ?? '').split(/\r?\n/)) {
    if (/^\S/.test(line)) {
      section = line.startsWith('i18n:') ? 'i18n' : null
      const top = /^enabled:\s*(true|false)\b/.exec(line)
      if (top) {
        enabled = top[1] === 'true'
      }
      continue
    }
    if (section === 'i18n' || section === 'fr') {
      const language = /^ {2}([\w-]+):\s*$/.exec(line)
      if (language) {
        section = language[1] === 'fr' ? 'fr' : 'i18n'
        continue
      }
    }
    if (section === 'fr' && !homeUrl) {
      const url = /^ {4}verticalHomeUrl:\s*(.+?)\s*$/.exec(line)
      if (url) {
        homeUrl = unquote(url[1])
      }
    }
  }
  return { enabled, homeUrl }
}

/** `{ type, slug, vertical }` of a content path, or null for any other file. */
export function contentEntry(path) {
  const { dir, name, ext } = posix.parse(path)
  if (ext !== '.md') {
    return null
  }
  if (dir === BLOG_DIR) {
    return { type: 'blog', slug: name, vertical: null }
  }
  if (posix.dirname(dir) === GUIDES_DIR) {
    return { type: 'guide', slug: name, vertical: posix.basename(dir) }
  }
  return null
}

/** Public URL of a content file at a ref, or null when it is not live there. */
export function liveUrl(path, read) {
  const entry = contentEntry(path)
  const markdown = entry && read(path)
  if (markdown == null) {
    return null
  }
  const meta = parseFrontMatter(markdown)
  if (
    meta.draft === true ||
    meta.published === false ||
    meta.noindex === true
  ) {
    return null
  }
  if (entry.type === 'blog') {
    return `${SITE}/blog/${entry.slug}`
  }
  if (entry.vertical === 'default') {
    return `${SITE}/guides/${entry.slug}`
  }
  const vertical = parseVertical(read(`${VERTICALS_DIR}/${entry.vertical}.yml`))
  return vertical.enabled && vertical.homeUrl
    ? `${SITE}/${vertical.homeUrl}/${entry.slug}`
    : null
}

/** Day (`YYYY-MM-DD`) of `updatedAt`, else `date`, or null. */
export function contentDay(markdown) {
  const meta = parseFrontMatter(markdown)
  const value = meta.updatedAt ?? meta.date
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}/.test(value)
    ? value.slice(0, 10)
    : null
}

/**
 * Changes of the content files touched between two refs.
 * `paths`: files of `git diff --name-only from to`; `readFrom` / `readTo`: path → file content at that ref, or null.
 */
export function collectChanges({ paths, readFrom, readTo }) {
  const changes = []
  for (const path of paths) {
    const entry = contentEntry(path)
    if (!entry) {
      continue
    }
    const before = liveUrl(path, readFrom)
    const after = liveUrl(path, readTo)
    const day = after ? contentDay(readTo(path)) : null
    if (after && after !== before) {
      changes.push({ url: after, type: entry.type, change: 'added', path, day })
    } else if (after) {
      const [previous, current] = [readFrom(path), readTo(path)].map(
        parseFrontMatter
      )
      if (
        previous.updatedAt !== current.updatedAt ||
        previous.date !== current.date
      ) {
        changes.push({
          url: after,
          type: entry.type,
          change: 'updated',
          path,
          day,
        })
      }
    }
    if (before && before !== after) {
      changes.push({
        url: before,
        type: entry.type,
        change: 'removed',
        path,
        day: null,
      })
    }
  }
  return changes
}

/**
 * URLs worth a « Demander l'indexation »: every added page, and the updated ones whose `updatedAt` is on or after
 * `sinceDay` (the previous release's day), so a re-dating to the past or a mass edit sends nothing. Added pages
 * first, then the most recent updates, at most `max`; the rest is returned as `dropped`.
 */
export function selectForSearchConsole(
  changes,
  { sinceDay, max = SEARCH_CONSOLE_MAX_URLS }
) {
  const added = changes.filter(change => change.change === 'added')
  const updated = changes
    .filter(change => change.change === 'updated')
    .filter(change => !sinceDay || (change.day && change.day >= sinceDay))
    .sort((left, right) => (right.day ?? '').localeCompare(left.day ?? ''))
  const ranked = [...added, ...updated]
  return { selected: ranked.slice(0, max), dropped: ranked.slice(max) }
}

const LABELS = { added: 'nouvelle page', updated: 'mise à jour' }

/** Body of the Paperclip webhook: its top-level keys are the routine variables. */
export function searchConsolePayload({ version, selected }) {
  return {
    version,
    count: String(selected.length),
    urls: selected
      .map(
        change => `- ${change.url} (${LABELS[change.change]}, ${change.type})`
      )
      .join('\n'),
  }
}

/** Paperclip `hmac_sha256`: hex HMAC-SHA256 of `<unix seconds>.<raw body>`. */
export function sign(secret, timestamp, body) {
  return createHmac('sha256', secret)
    .update(`${timestamp}.${body}`)
    .digest('hex')
}

const git = (...args) =>
  execFileSync('git', args, { encoding: 'utf-8', maxBuffer: 64 * 1024 * 1024 })

const reader = ref => path => {
  try {
    return execFileSync('git', ['show', `${ref}:${path}`], {
      encoding: 'utf-8',
      maxBuffer: 64 * 1024 * 1024,
      stdio: ['ignore', 'pipe', 'ignore'],
    })
  } catch {
    return null
  }
}

/** UTC day of the tag (tagger date, or commit date for a lightweight tag), as in release-notes.mjs. */
const refDay = ref => {
  const tagDate = git(
    'for-each-ref',
    '--format=%(creatordate:iso-strict)',
    `refs/tags/${ref}`
  ).trim()
  const date = tagDate || git('log', '-1', '--format=%cI', ref).trim()
  return new Date(date).toISOString().slice(0, 10)
}

/** Previous prod release: greatest GitHub Release below `to`, else the previous tag (a failed deploy is resent). */
const previousRelease = to => {
  try {
    const released = execFileSync(
      'gh',
      [
        'release',
        'list',
        '--limit',
        '100',
        '--json',
        'tagName',
        '--jq',
        '.[].tagName',
      ],
      { encoding: 'utf-8', stdio: ['ignore', 'pipe', 'ignore'] }
    ).split('\n')
    const tag = previousVersionTag(released, to)
    if (tag) {
      return tag
    }
  } catch {
    // No gh or no token: the tags decide.
  }
  return previousVersionTag(git('tag', '--list').split('\n'), to)
}

export function buildChanges({ from, to }) {
  const previous = from ?? previousRelease(to)
  if (!previous) {
    throw new Error(`No release before ${to}: pass --from`)
  }
  const paths = git(
    'diff',
    '--name-only',
    '--no-renames',
    previous,
    to,
    '--',
    BLOG_DIR,
    GUIDES_DIR
  )
    .split('\n')
    .filter(Boolean)
  return {
    from: previous,
    to,
    sinceDay: refDay(previous),
    changes: collectChanges({
      paths,
      readFrom: reader(previous),
      readTo: reader(to),
    }),
  }
}

/** A 404 or 410 on prod means the URL is wrong or not live: never sent. Other answers are kept. */
const isGone = async url => {
  try {
    const response = await fetch(url, {
      redirect: 'manual',
      signal: AbortSignal.timeout(15000),
      headers: { 'User-Agent': 'open4goods-release-content-check/1.0' },
    })
    return response.status === 404 || response.status === 410
  } catch {
    return false
  }
}

const summary = line => {
  console.log(line)
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${line}\n`)
  }
}

async function postSearchConsole(result) {
  const url = process.env.SEARCH_CONSOLE_WEBHOOK_URL
  const secret = process.env.SEARCH_CONSOLE_WEBHOOK_SECRET
  const { selected, dropped } = selectForSearchConsole(result.changes, {
    sinceDay: result.sinceDay,
  })
  const live = []
  for (const change of selected) {
    if (await isGone(change.url)) {
      summary(`- ignorée, 404 en prod : ${change.url}`)
    } else {
      live.push(change)
    }
  }
  summary(
    `### 🔎 Search Console (${result.from}..${result.to}) : ${live.length} URL`
  )
  for (const change of live) {
    summary(`- ${change.url} (${LABELS[change.change]})`)
  }
  for (const change of dropped) {
    summary(
      `- au-delà du plafond de ${SEARCH_CONSOLE_MAX_URLS}, non envoyée : ${change.url}`
    )
  }
  if (!live.length) {
    summary("Aucune URL à faire indexer : pas d'appel.")
    return
  }
  if (!url || !secret) {
    summary("Webhook Search Console non configuré : pas d'appel.")
    return
  }
  const body = JSON.stringify(
    searchConsolePayload({ version: result.to, selected: live })
  )
  const timestamp = String(Math.floor(Date.now() / 1000))
  const response = await fetch(url, {
    method: 'POST',
    body,
    signal: AbortSignal.timeout(30000),
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': `search-console-${result.to}`,
      'X-Paperclip-Timestamp': timestamp,
      'X-Paperclip-Signature': `sha256=${sign(secret, timestamp, body)}`,
    },
  })
  summary(`Webhook Search Console : HTTP ${response.status}`)
  if (!response.ok) {
    process.exitCode = 1
  }
}

const parseArguments = argv => {
  const options = {}
  for (let index = 0; index < argv.length; index += 1) {
    const name = argv[index]?.replace(/^--/, '')
    if (name === 'post-search-console') {
      options[name] = true
      continue
    }
    const value = argv[index + 1]
    if (!['from', 'to', 'output'].includes(name) || !value) {
      throw new Error(`Unexpected argument: ${argv[index]}`)
    }
    options[name] = value
    index += 1
  }
  if (!options.to) {
    throw new Error('--to <tag> is required')
  }
  return options
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const options = parseArguments(process.argv.slice(2))
  const result = buildChanges(options)
  const json = `${JSON.stringify(result, null, 2)}\n`
  if (options.output) {
    writeFileSync(options.output, json)
  } else if (!options['post-search-console']) {
    process.stdout.write(json)
  }
  if (options['post-search-console']) {
    await postSearchConsole(result)
  }
}
