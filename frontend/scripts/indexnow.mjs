#!/usr/bin/env node
/**
 * Tells IndexNow (Bing and the other engines of the protocol, not Google) which blog posts, guides and category pages
 * a release adds, updates or removes (GOU-4628). Run by releaseDeployProd.yml once the frontend is published.
 *
 * The pages live at the two tags are compared, not the changed files: enabling a vertical also publishes its guides
 * and subcategories, whose files did not change.
 * - added / removed: the URL is live at one tag only;
 * - updated: live at both, and `updatedAt` (or `date`) changed to the day of the previous release or later. A typo
 *   fix, a mass edit or a re-dating to the past sends nothing. Category pages have no date: never "updated".
 *
 * Node builtins only: the release runs it from the deploy-tools checkout, without node_modules; git runs on the
 * checked out tag.
 *
 * Usage: node frontend/scripts/indexnow.mjs --to v1.0.99 [--from v1.0.98] [--submit]
 *   --from    previous prod release; defaults to the greatest `vX.Y.Z` GitHub Release below `--to`
 *             (`gh release list`), else the previous `vX.Y.Z` tag
 *   --submit  sends the URLs; without it they are only printed
 */
import { execFileSync } from 'node:child_process'
import { appendFileSync } from 'node:fs'
import { posix } from 'node:path'
import { fileURLToPath } from 'node:url'

import { previousVersionTag } from './release-notes.mjs'

export const SITE = 'https://nudger.fr'
export const ENDPOINT = 'https://api.indexnow.org/indexnow'

/** Public by design: `frontend/app/public/<key>.txt` proves that we own the site. */
export const INDEXNOW_KEY = 'e005456ba69edaadfa3539d6b31dc10f'

export const BLOG_DIR = 'frontend/content/blog/fr'
const RESOURCES = 'verticals/src/main/resources'
export const GUIDES_DIR = `${RESOURCES}/guides`
export const CATEGORIES_DIR = `${RESOURCES}/categories`
export const VERTICALS_DIR = `${RESOURCES}/verticals`

const unquote = value => {
  const quoted = /^"(.*)"$/.exec(value) ?? /^'(.*)'$/.exec(value)
  return quoted ? quoted[1] : value
}

/** Scalar at a path of nested YAML maps (`['slug', 'fr']`), or null. Enough for the keys read here. */
export function yamlScalar(yaml, path) {
  const parents = []
  for (const line of (yaml ?? '').split(/\r?\n/)) {
    const match = /^( *)([\w-]+):(?:\s+(.*?))?\s*$/.exec(line)
    if (!match) {
      continue
    }
    const indent = match[1].length
    while (parents.length && parents.at(-1).indent >= indent) {
      parents.pop()
    }
    parents.push({ indent, key: match[2] })
    const value = match[3]?.replace(/\s+#.*$/, '')
    if (
      value &&
      parents.length === path.length &&
      parents.every(({ key }, index) => key === path[index])
    ) {
      return unquote(value)
    }
  }
  return null
}

/** The leading `---` block of a Markdown file, or an empty string. */
export const frontMatter = markdown =>
  /^---\r?\n([\s\S]*?)\r?\n---/.exec(markdown)?.[1] ?? ''

/**
 * Pages live at a ref: url → date of the last significant change (`updatedAt`, else `date`), null for a category page.
 * `paths`: files of the ref; `read`: path → content.
 */
export function livePages(paths, read) {
  const pages = new Map()
  const homes = new Map()
  const inDirectory = directory =>
    paths.filter(path => path.startsWith(`${directory}/`))

  for (const path of inDirectory(VERTICALS_DIR)) {
    const { dir, name, ext } = posix.parse(path)
    const yaml = dir === VERTICALS_DIR && ext === '.yml' ? read(path) : null
    const home = yamlScalar(yaml, ['i18n', 'fr', 'verticalHomeUrl'])
    if (home && yamlScalar(yaml, ['enabled']) === 'true') {
      homes.set(name, `${SITE}/${home}`)
      pages.set(`${SITE}/${home}`, null)
      pages.set(`${SITE}/${home}/ecoscore`, null)
    }
  }

  for (const path of inDirectory(CATEGORIES_DIR)) {
    const home = homes.get(posix.basename(posix.dirname(path)))
    const slug = home && yamlScalar(read(path), ['slug', 'fr'])
    if (slug) {
      pages.set(`${home}/${slug}`, null)
    }
  }

  for (const path of [...inDirectory(BLOG_DIR), ...inDirectory(GUIDES_DIR)]) {
    const { dir, name, ext } = posix.parse(path)
    // `guides/<vertical>/<language>/` holds the guides of the other editions, which are not on this site.
    const vertical = posix.dirname(dir) === GUIDES_DIR && posix.basename(dir)
    const base =
      dir === BLOG_DIR
        ? `${SITE}/blog`
        : vertical === 'default'
          ? `${SITE}/guides`
          : homes.get(vertical)
    if (ext !== '.md' || !base) {
      continue
    }
    const meta = frontMatter(read(path))
    const hidden =
      yamlScalar(meta, ['draft']) === 'true' ||
      yamlScalar(meta, ['published']) === 'false' ||
      yamlScalar(meta, ['noindex']) === 'true'
    if (!hidden) {
      pages.set(
        `${base}/${name}`,
        yamlScalar(meta, ['updatedAt']) ?? yamlScalar(meta, ['date'])
      )
    }
  }
  return pages
}

/** `sinceDay`: day (`YYYY-MM-DD`) of the previous release; an older `updatedAt` is not news. */
export function compare(before, after, sinceDay) {
  return {
    added: [...after.keys()].filter(url => !before.has(url)),
    updated: [...after]
      .filter(
        ([url, date]) =>
          date &&
          before.has(url) &&
          before.get(url) !== date &&
          date.slice(0, 10) >= sinceDay
      )
      .map(([url]) => url),
    removed: [...before.keys()].filter(url => !after.has(url)),
  }
}

const git = (...args) =>
  execFileSync('git', args, { encoding: 'utf-8', maxBuffer: 64 * 1024 * 1024 })

const pagesAt = ref =>
  livePages(
    git(
      'ls-tree',
      '-r',
      '--name-only',
      ref,
      '--',
      BLOG_DIR,
      GUIDES_DIR,
      CATEGORIES_DIR,
      VERTICALS_DIR
    )
      .split('\n')
      .filter(Boolean),
    path => git('show', `${ref}:${path}`)
  )

/** Greatest GitHub Release below `to`, so that the content of a failed deployment leaves with the next release. */
const previousRelease = to => {
  try {
    const released = execFileSync(
      'gh',
      ['release', 'list', '--limit', '100', '--json', 'tagName'],
      { encoding: 'utf-8', stdio: ['ignore', 'pipe', 'ignore'] }
    )
    const tag = previousVersionTag(
      JSON.parse(released).map(({ tagName }) => tagName),
      to
    )
    if (tag) {
      return tag
    }
  } catch {
    // No gh or no token: the tags decide.
  }
  return previousVersionTag(git('tag', '--list').split('\n'), to)
}

const report = line => {
  console.log(line)
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${line}\n`)
  }
}

/**
 * Sends the URLs, or throws. The key file is read first: IndexNow answers 403 when it cannot read it.
 * 200 and 202 (key being validated, usual for a first call) are both a success.
 */
export async function submit(urls, request = fetch) {
  const keyLocation = `${SITE}/${INDEXNOW_KEY}.txt`
  const signal = () => AbortSignal.timeout(30000)
  const keyFile = await request(`${keyLocation}?t=${Date.now()}`, {
    signal: signal(),
  })
  if (!keyFile.ok || (await keyFile.text()).trim() !== INDEXNOW_KEY) {
    throw new Error(
      `IndexNow key file not served (HTTP ${keyFile.status}): nothing sent`
    )
  }
  const response = await request(ENDPOINT, {
    method: 'POST',
    signal: signal(),
    headers: { 'Content-Type': 'application/json; charset=utf-8' },
    body: JSON.stringify({
      host: new URL(SITE).host,
      key: INDEXNOW_KEY,
      keyLocation,
      urlList: urls,
    }),
  })
  if (![200, 202].includes(response.status)) {
    throw new Error(`IndexNow refused the URLs: HTTP ${response.status}`)
  }
  return response.status
}

async function main(argv) {
  const option = name =>
    argv.includes(name) ? argv[argv.indexOf(name) + 1] : undefined
  const to = option('--to')
  if (!to) {
    throw new Error('--to <tag> is required')
  }
  const from = option('--from') ?? previousRelease(to)
  if (!from) {
    throw new Error(`No release before ${to}: pass --from`)
  }
  const sinceDay = new Date(git('log', '-1', '--format=%cI', from).trim())
    .toISOString()
    .slice(0, 10)
  const changes = compare(pagesAt(from), pagesAt(to), sinceDay)
  const urls = Object.values(changes).flat()

  report(`### IndexNow (${from}..${to}) : ${urls.length} URL`)
  for (const [change, list] of Object.entries(changes)) {
    list.forEach(url => report(`- ${change} : ${url}`))
  }
  if (urls.length && argv.includes('--submit')) {
    report(`Envoyées : HTTP ${await submit(urls)}`)
  }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  try {
    await main(process.argv.slice(2))
  } catch (error) {
    console.log(`::warning title=IndexNow::${error.message}`)
    process.exitCode = 1
  }
}
