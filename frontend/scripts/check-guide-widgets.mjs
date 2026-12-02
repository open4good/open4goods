#!/usr/bin/env node
/**
 * Checks the `::guide-product-grid` widgets of the blog articles (GOU-3343).
 *
 * For every widget of `content/blog/**` (drafts included), `vertical` must be the
 * id of a vertical YAML and `subcategory`, when set, the id of one of its
 * sub-categories (`categories/{vertical}/*.yml`) or of one of its top-level
 * `subsets`. An unknown id renders nothing on the page; the check fails with
 * the list of `file:line` instead.
 *
 * Usage: node scripts/check-guide-widgets.mjs
 */
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

import { parse } from 'yaml'

const FRONTEND_DIR = fileURLToPath(new URL('..', import.meta.url))
const REPO_DIR = join(FRONTEND_DIR, '..')
const BLOG_DIR = join(FRONTEND_DIR, 'content/blog')
const RESOURCES_DIR = join(REPO_DIR, 'verticals/src/main/resources')

const WIDGET = /^\s*::guide-product-grid\{([^}]*)\}/
const ATTRIBUTE = /([\w-]+)="([^"]*)"/g

function listFiles(dir, extension) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) return listFiles(path, extension)
    return entry.name.endsWith(extension) ? [path] : []
  })
}

/** Widgets of a Markdown source: `{ line, vertical, subcategory }`, line 1-based. */
export function findWidgets(source) {
  return source.split('\n').flatMap((text, index) => {
    const match = WIDGET.exec(text)
    if (!match) return []
    const attributes = Object.fromEntries(
      [...match[1].matchAll(ATTRIBUTE)].map(([, name, value]) => [name, value])
    )
    return [
      {
        line: index + 1,
        vertical: attributes.vertical,
        subcategory: attributes.subcategory,
      },
    ]
  })
}

/**
 * Known ids by vertical: `Map<verticalId, Set<subcategoryOrSubsetId>>`, read from
 * `verticals/*.yml` (top-level `subsets`) and `categories/{vertical}/*.yml`.
 */
export function loadVerticals(resourcesDir = RESOURCES_DIR) {
  const verticalsDir = join(resourcesDir, 'verticals')
  const verticals = new Map()
  for (const entry of readdirSync(verticalsDir)) {
    if (!entry.endsWith('.yml') || entry.startsWith('_')) continue
    const config = parse(readFileSync(join(verticalsDir, entry), 'utf8')) ?? {}
    const id = `${config.id ?? entry.replace(/\.yml$/, '')}`
    const ids = new Set(
      (config.subsets ?? []).map(subset => subset?.id).filter(Boolean)
    )
    const categoriesDir = join(resourcesDir, 'categories', id)
    if (existsSync(categoriesDir)) {
      for (const file of listFiles(categoriesDir, '.yml')) {
        const category = parse(readFileSync(file, 'utf8')) ?? {}
        if (category.id) ids.add(`${category.id}`)
      }
    }
    verticals.set(id, ids)
  }
  return verticals
}

/** Errors of one Markdown source, as `file:line message` strings. */
export function checkSource(source, file, verticals) {
  return findWidgets(source).flatMap(({ line, vertical, subcategory }) => {
    const where = `${file}:${line}`
    if (!vertical) return [`${where} widget without vertical`]
    const ids = verticals.get(vertical)
    if (!ids) return [`${where} unknown vertical "${vertical}"`]
    if (subcategory && !ids.has(subcategory)) {
      return [
        `${where} unknown subcategory "${subcategory}" for vertical "${vertical}" (neither a categories/${vertical}/*.yml id nor a subset id)`,
      ]
    }
    return []
  })
}

function main() {
  const verticals = loadVerticals()
  const files = listFiles(BLOG_DIR, '.md')
  const errors = files.flatMap(file =>
    checkSource(readFileSync(file, 'utf8'), relative(REPO_DIR, file), verticals)
  )
  if (errors.length) {
    console.error(
      `guide-product-grid: ${errors.length} invalid widget(s)\n${errors.join('\n')}`
    )
    process.exit(1)
  }
  console.log(
    `guide-product-grid: ${files.length} articles checked, all widgets valid`
  )
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  main()
}
