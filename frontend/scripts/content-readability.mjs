#!/usr/bin/env node
/**
 * Readability report for the blog and guide Markdown (GOU-3086).
 *
 * Parses each file with markdown-it (syntax tree, no text regex) plus a small
 * block rule for MDC widgets (`::name{...}` ... `::`). Front matter and code are
 * excluded from the word counts. Report only: exits 0 even when thresholds are
 * exceeded, unless `--strict` is passed (not enabled in CI yet).
 *
 * Usage: node scripts/content-readability.mjs [--strict] [--json <file>] [--summary <file>]
 * Thresholds: config/content-readability.json
 */
import {
  appendFileSync,
  readdirSync,
  readFileSync,
  writeFileSync,
} from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join, relative } from 'node:path'

import MarkdownIt from 'markdown-it'

const FRONTEND_DIR = fileURLToPath(new URL('..', import.meta.url))
const REPO_DIR = join(FRONTEND_DIR, '..')
const CONTENT_DIRS = [
  join(FRONTEND_DIR, 'content/blog'),
  join(REPO_DIR, 'verticals/src/main/resources/guides'),
]

/** Block rule: `::name{...}` opens an MDC widget, a bare `::` line closes it. */
function mdcBlock(state, startLine, endLine, silent) {
  const start = state.bMarks[startLine] + state.tShift[startLine]
  const max = state.eMarks[startLine]
  if (state.sCount[startLine] - state.blkIndent >= 4) return false
  const line = state.src.slice(start, max).trimEnd()
  let colons = 0
  while (line[colons] === ':') colons++
  if (colons < 2) return false
  const rest = line.slice(colons)
  if (rest !== '') {
    const first = rest.codePointAt(0)
    const isLetter =
      (first >= 97 && first <= 122) || (first >= 65 && first <= 90)
    if (!isLetter) return false
  }
  if (silent) return true
  const open = rest !== ''
  const token = state.push(
    open ? 'mdc_open' : 'mdc_close',
    'div',
    open ? 1 : -1
  )
  token.block = true
  token.map = [startLine, startLine + 1]
  if (open) token.info = rest.split('{')[0]
  state.line = startLine + 1
  return true
}

const md = new MarkdownIt({ html: false })
md.block.ruler.before('paragraph', 'mdc', mdcBlock, {
  alt: ['paragraph', 'reference', 'blockquote', 'list'],
})

/** Strip the YAML front matter: lines between the leading `---` and the next `---`. */
export function stripFrontMatter(source) {
  const lines = source.split('\n')
  if (lines[0]?.trim() !== '---') return source
  const end = lines.findIndex((l, i) => i > 0 && l.trim() === '---')
  return end === -1 ? source : lines.slice(end + 1).join('\n')
}

function countWords(text) {
  return text.split(/\s+/u).filter(w => /[\p{L}\p{N}]/u.test(w)).length
}

/** Words of an inline token, links/emphasis included, inline code and images excluded. */
function inlineWords(token) {
  let text = ''
  for (const child of token.children ?? []) {
    if (child.type === 'text') text += child.content
    else if (child.type === 'softbreak' || child.type === 'hardbreak')
      text += ' '
  }
  return countWords(text)
}

function median(values) {
  if (!values.length) return 0
  const sorted = [...values].sort((a, b) => a - b)
  const mid = Math.floor(sorted.length / 2)
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2
}

export function measureMarkdown(source, thresholds) {
  const tokens = md.parse(stripFrontMatter(source), {})
  const paragraphs = []
  const sections = [0]
  let words = 0
  let tables = 0
  let images = 0
  let widgets = 0
  let maxTableColumns = 0
  let columns = 0
  let inTable = false
  let inHeading = false
  let paragraphOpen = false

  for (const token of tokens) {
    switch (token.type) {
      case 'heading_open':
        inHeading = true
        if (token.tag === 'h2' || token.tag === 'h3') sections.push(0)
        break
      case 'heading_close':
        inHeading = false
        break
      case 'paragraph_open':
        paragraphOpen = !token.hidden
        break
      case 'paragraph_close':
        paragraphOpen = false
        break
      case 'table_open':
        tables++
        inTable = true
        columns = 0
        break
      case 'th_open':
        if (inTable) columns++
        break
      case 'tr_close':
        if (inTable && columns) {
          maxTableColumns = Math.max(maxTableColumns, columns)
          inTable = false
        }
        break
      case 'mdc_open':
        widgets++
        break
      case 'inline': {
        images += (token.children ?? []).filter(c => c.type === 'image').length
        const count = inlineWords(token)
        words += count
        if (!inHeading) sections[sections.length - 1] += count
        if (paragraphOpen) paragraphs.push(count)
        break
      }
      default:
    }
  }
  // Table header row ends the column counting; keep the flag consistent for the next table.
  const visuals = tables + images + widgets
  const result = {
    words,
    paragraphs: {
      count: paragraphs.length,
      maxWords: Math.max(0, ...paragraphs),
      medianWords: median(paragraphs),
      overThreshold: thresholds
        ? paragraphs.filter(p => p > thresholds.maxParagraphWords).length
        : 0,
    },
    maxWordsBetweenHeadings: Math.max(...sections),
    visuals: { tables, images, widgets, total: visuals },
    wordsPerVisual: visuals ? Math.round(words / visuals) : null,
    maxTableColumns,
  }
  return result
}

/** Names of the thresholds a measured file goes over. */
export function exceededThresholds(m, t) {
  const out = []
  if (m.paragraphs.overThreshold > 0) out.push('paragraphs')
  if (m.maxWordsBetweenHeadings > t.maxWordsBetweenHeadings)
    out.push('wordsBetweenHeadings')
  if (
    m.wordsPerVisual === null
      ? t.maxWordsPerVisual !== null && m.words > t.maxWordsPerVisual
      : t.maxWordsPerVisual !== null && m.wordsPerVisual > t.maxWordsPerVisual
  )
    out.push('wordsPerVisual')
  if (
    t.minWordsPerVisual !== null &&
    m.wordsPerVisual !== null &&
    m.wordsPerVisual < t.minWordsPerVisual
  )
    out.push('wordsPerVisualMin')
  if (m.maxTableColumns > t.maxTableColumns) out.push('tableColumns')
  return out
}

function listMarkdown(dir) {
  return readdirSync(dir, { recursive: true, withFileTypes: true })
    .filter(e => e.isFile() && e.name.endsWith('.md'))
    .map(e => join(e.parentPath, e.name))
    .sort()
}

export function buildReport(files, thresholds, root = REPO_DIR) {
  const rows = files.map(file => {
    const metrics = measureMarkdown(readFileSync(file, 'utf8'), thresholds)
    return {
      file: relative(root, file),
      ...metrics,
      exceeded: exceededThresholds(metrics, thresholds),
    }
  })
  rows.sort(
    (a, b) =>
      b.exceeded.length - a.exceeded.length || a.file.localeCompare(b.file)
  )
  return rows
}

export function toMarkdownTable(rows, thresholds) {
  const over = rows.filter(r => r.exceeded.length).length
  const lines = [
    '## Content readability (report only)',
    '',
    `${rows.length} files, ${over} over at least one threshold. Thresholds: \`${JSON.stringify(thresholds, (k, v) => (k === '_comment' ? undefined : v))}\``,
    '',
    '| File | Words | Max paragraph | Median paragraph | Long paragraphs | Max words between h2/h3 | Tables | Images | Widgets | Words/visual | Max table cols | Over |',
    '|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|',
  ]
  for (const r of rows) {
    lines.push(
      `| ${r.file} | ${r.words} | ${r.paragraphs.maxWords} | ${r.paragraphs.medianWords} | ${r.paragraphs.overThreshold} | ${r.maxWordsBetweenHeadings} | ${r.visuals.tables} | ${r.visuals.images} | ${r.visuals.widgets} | ${r.wordsPerVisual ?? '-'} | ${r.maxTableColumns} | ${r.exceeded.join(', ')} |`
    )
  }
  return lines.join('\n') + '\n'
}

function main(argv) {
  const strict = argv.includes('--strict')
  const valueOf = flag =>
    argv.includes(flag) ? argv[argv.indexOf(flag) + 1] : undefined
  const thresholds = JSON.parse(
    readFileSync(join(FRONTEND_DIR, 'config/content-readability.json'), 'utf8')
  )
  const rows = buildReport(CONTENT_DIRS.flatMap(listMarkdown), thresholds)
  const table = toMarkdownTable(rows, thresholds)
  const summary = valueOf('--summary') ?? process.env.GITHUB_STEP_SUMMARY
  if (summary) appendFileSync(summary, table)
  else process.stdout.write(table)
  const json = valueOf('--json')
  if (json)
    writeFileSync(json, JSON.stringify({ thresholds, files: rows }, null, 2))
  const over = rows.filter(r => r.exceeded.length).length
  console.log(
    `content-readability: ${rows.length} files, ${over} over a threshold${strict ? ' (strict)' : ' (report only)'}`
  )
  return strict && over > 0 ? 1 : 0
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = main(process.argv.slice(2))
}
