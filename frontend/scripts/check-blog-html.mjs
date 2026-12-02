#!/usr/bin/env node
/**
 * Refuses raw HTML and external images in the blog articles (GOU-3262).
 *
 * The former renderer (markdown-it, `html: false`) printed raw HTML as text;
 * MDC renders it, and also turns a `::script` or `:iframe{...}` component into
 * the element of that name. For every article of `content/blog/**` (drafts
 * included), outside fenced and inline code, the check fails on an HTML tag
 * or comment, on a `script`, `iframe`, `object` or `embed` component, and on
 * an `on*=` event attribute in an MDC attribute block (`{...}`) and on an
 * external image (`![](https://...)`: images live in `public/images/blog/{slug}/`),
 * with the list of `file:line`. Autolinks (`<https://...>`) stay allowed.
 *
 * Usage: node scripts/check-blog-html.mjs
 */
import { readdirSync, readFileSync } from 'node:fs'
import { join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const FRONTEND_DIR = fileURLToPath(new URL('..', import.meta.url))
const REPO_DIR = join(FRONTEND_DIR, '..')
const BLOG_DIR = join(FRONTEND_DIR, 'content/blog')

const FENCE = /^\s{0,3}(`{3,}|~{3,})/
const INLINE_CODE = /(`+)[\s\S]*?\1/g
const RULES = [
  { pattern: /<!--/, message: 'HTML comment' },
  { pattern: /<\/?[a-z][\w-]*(?=[\s/>]|$)/i, message: 'raw HTML tag' },
  {
    pattern: /(^|[\s(])::?(script|iframe|object|embed)\b/i,
    message: 'forbidden MDC component',
  },
  {
    pattern: /\{([^}]*\s)?on[a-z]+\s*=/i,
    message: 'event attribute (on*=)',
  },
  { pattern: /!\[[^\]]*\]\(\s*<?(https?:)?\/\//i, message: 'external image' },
]

function listFiles(dir, extension) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) return listFiles(path, extension)
    return entry.name.endsWith(extension) ? [path] : []
  })
}

/**
 * Lines of a Markdown source outside fenced code, 1-based `number`, with `prose` its text without
 * inline code. Shared with scripts/check-content-images.mjs.
 */
export function proseLines(source) {
  let fence = null
  return source.split('\n').flatMap((text, index) => {
    const opening = FENCE.exec(text)
    if (fence) {
      if (
        opening &&
        opening[1][0] === fence[0] &&
        opening[1].length >= fence.length
      ) {
        fence = null
      }
      return []
    }
    if (opening) {
      fence = opening[1]
      return []
    }
    return [{ number: index + 1, text, prose: text.replace(INLINE_CODE, '') }]
  })
}

/** Errors of one Markdown source, as `file:line message` strings. */
export function checkSource(source, file) {
  return proseLines(source).flatMap(({ number, text, prose }) =>
    RULES.filter(({ pattern }) => pattern.test(prose)).map(
      ({ message }) => `${file}:${number} ${message}: ${text.trim()}`
    )
  )
}

function main() {
  const files = listFiles(BLOG_DIR, '.md')
  const errors = files.flatMap(file =>
    checkSource(readFileSync(file, 'utf8'), relative(REPO_DIR, file))
  )
  if (errors.length) {
    console.error(
      `blog-html: ${errors.length} forbidden construct(s)\n${errors.join('\n')}`
    )
    process.exit(1)
  }
  console.log(
    `blog-html: ${files.length} articles checked, no raw HTML nor external image`
  )
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  main()
}
