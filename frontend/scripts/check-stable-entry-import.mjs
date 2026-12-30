#!/usr/bin/env node
/**
 * Guard of the stable chunk names (GOU-5641): a chunk keeps its name from one build to the next unless its own code
 * changes. Run after `pnpm build`. That needs `experimental.entryImportMap` of Nuxt (on by default): the chunks import
 * `#entry`, which an import map of the HTML resolves to the entry file. Without it, every chunk that imports the entry
 * embeds its hashed name and changes name with it at every build: 184 chunks of 293. Nuxt drops it without a message
 * when a `build.target` predates import maps (Safari 16.4, Firefox 108).
 *
 * Fails when the server renders no import map, when a chunk imports the entry by its file name, or when no chunk
 * imports `#entry`.
 *
 * Usage: node scripts/check-stable-entry-import.mjs [outputDir]
 */
import { readdirSync, readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

import { findEntryFile } from './check-entry-chunk-size.mjs'

const DEFAULT_OUTPUT_DIR = fileURLToPath(new URL('../.output', import.meta.url))

/** Entry file the server renderer maps `#entry` to: `void 0` when Nuxt dropped the import map. */
const RENDERED_ENTRY = /\bentryFileName = "([^"]+\.js)"/

/** Server files, recursively. */
const serverFiles = dir =>
  readdirSync(dir, { withFileTypes: true }).flatMap(entry =>
    entry.isDirectory()
      ? serverFiles(join(dir, entry.name))
      : entry.name.endsWith('.mjs')
        ? [join(dir, entry.name)]
        : []
  )

/** `{ entryFile, chunks, importers, errors }` for a build output directory. */
export const checkStableEntryImport = outputDir => {
  const chunksDir = join(outputDir, 'public/_nuxt')
  const entryFile = findEntryFile(
    readFileSync(
      join(outputDir, 'server/chunks/virtual/precomputed.mjs'),
      'utf8'
    )
  )
  if (!entryFile) {
    return { errors: ['Entry chunk not found in precomputed.mjs'] }
  }

  const errors = []
  const rendered = serverFiles(join(outputDir, 'server/chunks'))
    .map(file => readFileSync(file, 'utf8').match(RENDERED_ENTRY)?.[1])
    .find(Boolean)
  if (rendered !== entryFile) {
    errors.push(
      `The server renders no import map of #entry (${rendered ?? 'none'} instead of ${entryFile}): Nuxt drops experimental.entryImportMap when vite.build.target predates import maps (Safari 16.4, Firefox 108)`
    )
  }

  const chunks = readdirSync(chunksDir).filter(
    file => file.endsWith('.js') && file !== entryFile
  )
  const byName = new RegExp(`["'][./]*${entryFile.replaceAll('.', '\\.')}["']`)
  let importers = 0
  const byFileName = []
  for (const file of chunks) {
    const code = readFileSync(join(chunksDir, file), 'utf8')
    if (byName.test(code)) {
      byFileName.push(file)
    }
    if (/["']#entry["']/.test(code)) {
      importers++
    }
  }
  if (byFileName.length) {
    errors.push(
      `${byFileName.length} chunks import the entry by its file name (${byFileName.slice(0, 3).join(', ')}…): they change name at every build`
    )
  }
  if (!importers) {
    errors.push('No chunk imports #entry')
  }

  return { entryFile, chunks: chunks.length, importers, errors }
}

if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) {
  const { entryFile, chunks, importers, errors } = checkStableEntryImport(
    process.argv[2] ?? DEFAULT_OUTPUT_DIR
  )
  if (entryFile) {
    console.log(
      `Entry ${entryFile}: ${importers} of ${chunks} chunks import it as #entry`
    )
  }
  for (const error of errors) {
    console.error(`::error::${error}`)
  }
  process.exitCode = errors.length ? 1 : 0
}
