#!/usr/bin/env node
/**
 * Checks the body images and the `::bar-chart` blocks of the blog articles and the buying guides
 * (GOU-3379).
 *
 * For every Markdown file of `content/blog/**` (drafts included) and of
 * `verticals/src/main/resources/guides/**`, outside code, the check fails with the list of
 * `file:line` on:
 * - an image (`![alt](src)` or `::figure{src alt}`) without alt text, unless it is marked
 *   `{decorative}`;
 * - an external image, a relative image outside the blog, or a file missing from `public/` or
 *   `app/public/`: its size cannot be read at build time;
 * - an image wider than 1 200 px or heavier than 300 KB (MAX_WIDTH, MAX_BYTES);
 * - a `::bar-chart` without any valid entry, without `source` or without `date`: such a chart is
 *   rendered empty or without its provenance, with no error on the page.
 *
 * Needs Node 22.18 or later (imports TypeScript modules). Usage: node scripts/check-content-images.mjs
 */
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { basename, join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

import { parse } from 'yaml'

import {
  PUBLIC_DIRS,
  findPublicFile,
  imageSitePath,
  isExternalSrc,
  readImageSize,
} from '../config/content-image-dimensions.ts'
import { toBarChartRows } from '../shared/utils/content-bar-chart.ts'
import { proseLines } from './check-blog-html.mjs'

const FRONTEND_DIR = fileURLToPath(new URL('..', import.meta.url))
const REPO_DIR = join(FRONTEND_DIR, '..')
const BLOG_DIR = join(FRONTEND_DIR, 'content/blog')
const GUIDES_DIR = join(REPO_DIR, 'verticals/src/main/resources/guides')

/** Content column of an article: IPX serves smaller variants, wider sources only weigh more. */
export const MAX_WIDTH = 1200
/**
 * Source file cap. The heaviest body image weighs 225 KB and a 1 200 px photo saved as JPEG
 * (quality 80) about 150 to 250 KB; visitors get AVIF or WebP variants from IPX, so the cap bounds
 * the repository and the raw file served to browsers without them.
 */
export const MAX_BYTES = 300 * 1024

const IMAGE =
  /!\[([^\]]*)\]\(\s*<?([^\s>)]+)>?(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)(\{[^}]*\})?/g
const FIGURE = /^\s*::figure(?:\{(.*)\})?\s*$/
const BAR_CHART = /^\s*::bar-chart(?:\{(.*)\})?\s*$/
const ATTRIBUTE = /([:\w-]+)(?:=(?:"([^"]*)"|'([^']*)'|([^\s"'}]+)))?/g

function listFiles(dir, extension) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) return listFiles(path, extension)
    return entry.name.endsWith(extension) ? [path] : []
  })
}

/**
 * Attributes of an MDC block (`src="a.png" decorative`): a bare name is `''`, as MDC parses it;
 * a `:name` value is JSON.
 */
export function parseAttributes(text = '') {
  const attributes = {}
  for (const [, name, double, single, bare] of text.matchAll(ATTRIBUTE)) {
    const value = double ?? single ?? bare ?? ''
    if (name.startsWith(':')) {
      try {
        attributes[name.slice(1)] = JSON.parse(value)
      } catch {
        attributes[name.slice(1)] = value
      }
    } else {
      attributes[name] = value
    }
  }
  return attributes
}

/** Props of the block opened at `lines[start]`: its YAML block, then its inline attributes. */
function readBlock(lines, start, inline) {
  let end = start
  let yaml = {}
  let error = null
  if (lines[start + 1]?.text.trim() === '---') {
    const close = lines.findIndex(
      (line, index) => index > start + 1 && line.text.trim() === '---'
    )
    end = close === -1 ? lines.length - 1 : close
    try {
      yaml =
        parse(
          lines
            .slice(start + 2, end)
            .map(line => line.text)
            .join('\n')
        ) ?? {}
    } catch (exception) {
      error = `invalid YAML (${exception.message.split('\n')[0]})`
    }
  }
  return { props: { ...yaml, ...parseAttributes(inline) }, end, error }
}

const isBlank = value => value == null || String(value).trim() === ''

function checkBarChart(props) {
  return [
    toBarChartRows(props.data).length === 0 &&
      'bar-chart without a valid entry (label and value 0 or more)',
    isBlank(props.source) && 'bar-chart without source',
    isBlank(props.date) && 'bar-chart without date',
  ].filter(Boolean)
}

/**
 * Syntax errors of one Markdown source, as `file:line message` strings, and its images
 * (`{ line, src }`), checked on disk by checkImageFile.
 */
export function checkSource(source, file) {
  const lines = proseLines(source)
  const errors = []
  const images = []
  const addImage = (line, src, alt, attributes) => {
    images.push({ line, src })
    if (isBlank(alt) && !('decorative' in attributes)) {
      errors.push(
        `${file}:${line} image without alt (write one, or mark it {decorative}): ${src}`
      )
    }
  }
  for (let index = 0; index < lines.length; index++) {
    const { number, prose } = lines[index]
    for (const [, alt, src, block] of prose.matchAll(IMAGE)) {
      addImage(number, src, alt, parseAttributes(block?.slice(1, -1)))
    }
    const figure = FIGURE.exec(prose)
    if (figure) {
      const attributes = parseAttributes(figure[1])
      if (isBlank(attributes.src)) {
        errors.push(`${file}:${number} figure without src`)
      } else {
        addImage(number, attributes.src, attributes.alt, attributes)
      }
    }
    const chart = BAR_CHART.exec(prose)
    if (chart) {
      const { props, end, error } = readBlock(lines, index, chart[1])
      const messages = error ? [`bar-chart: ${error}`] : checkBarChart(props)
      errors.push(...messages.map(message => `${file}:${number} ${message}`))
      index = end
    }
  }
  return { errors, images }
}

/** Errors of an image file, as messages; `slug` resolves the filenames of a blog article. */
export async function checkImageFile(src, slug, publicDirs = PUBLIC_DIRS) {
  if (isExternalSrc(src)) {
    return ['external image (size unknown at build time)']
  }
  const sitePath = imageSitePath(src, slug)
  if (!sitePath) {
    return ['relative image outside the blog: write its path from public/']
  }
  const path = findPublicFile(sitePath, publicDirs)
  if (!path) {
    return [`image not found in public/ nor app/public/: ${sitePath}`]
  }
  const size = await readImageSize(path)
  const bytes = statSync(path).size
  return [
    !size && 'unreadable image',
    size?.width > MAX_WIDTH &&
      `image wider than ${MAX_WIDTH} px (${size.width} px)`,
    bytes > MAX_BYTES &&
      `image over ${MAX_BYTES / 1024} KB (${Math.round(bytes / 1024)} KB)`,
  ].filter(Boolean)
}

/** All errors of one Markdown file, syntax and image files. */
export async function checkFile(source, file, slug, publicDirs = PUBLIC_DIRS) {
  const { errors, images } = checkSource(source, file)
  for (const { line, src } of images) {
    const messages = await checkImageFile(src, slug, publicDirs)
    errors.push(
      ...messages.map(message => `${file}:${line} ${message}: ${src}`)
    )
  }
  return errors
}

async function main() {
  const files = [
    ...listFiles(BLOG_DIR, '.md').map(path => ({
      path,
      slug: basename(path, '.md'),
    })),
    ...listFiles(GUIDES_DIR, '.md').map(path => ({ path })),
  ]
  const errors = []
  for (const { path, slug } of files) {
    errors.push(
      ...(await checkFile(
        readFileSync(path, 'utf8'),
        relative(REPO_DIR, path),
        slug
      ))
    )
  }
  if (errors.length) {
    console.error(
      `content-images: ${errors.length} error(s)\n${errors.join('\n')}`
    )
    process.exit(1)
  }
  console.log(
    `content-images: ${files.length} articles and guides checked, images and bar charts valid`
  )
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  await main()
}
