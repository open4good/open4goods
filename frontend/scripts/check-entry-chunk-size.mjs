#!/usr/bin/env node
/**
 * Budget guard for the JavaScript every page downloads before hydration: the client entry chunk (GOU-2698) and the
 * chunks it imports statically, followed recursively (GOU-5266). Run after `pnpm build`: reads the entry file from the
 * server-side client manifest and the imports from the built files, and fails when:
 * - their total gzip size (KiB) exceeds the budget;
 * - one of them holds a library loaded on demand (`ON_DEMAND_LIBRARIES`), whatever its size;
 * - no chunk of the build holds such a library: its marker is out of date and the check above would be blind.
 *
 * Why the static imports: Nuxt 4.7.1 (GOU-4843) moved the Vue runtime into the `vendor-echarts` chunk. The entry alone
 * stayed at 212 KB, within its budget of 215 KB, while every page downloaded 483 KB with ECharts. Vue is back in the
 * entry, which now weighs 261.6 KB with its imports.
 *
 * The budget leaves about 3 KB of headroom: every page adds its route record to the entry, so a budget set at the
 * measured size blocks any new page (0.5 KB for /assistant-ia, ADR 0022). A library or a table that comes back is far
 * over it: @mdi/js 800 KB (GOU-2698), the `mdi-*` icon table 37 KB (GOU-4343, and tests/ci/mdi-icon-hydration.spec.ts).
 *
 * Usage: node scripts/check-entry-chunk-size.mjs [budgetKb] [outputDir]
 */
import { readdirSync, readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { gzipSync } from 'node:zlib'

const DEFAULT_BUDGET_KB = 265
const DEFAULT_OUTPUT_DIR = fileURLToPath(new URL('../.output', import.meta.url))

/** Text of each library that minification keeps. The chunk names are not in the build output. */
const ON_DEMAND_LIBRARIES = {
  ECharts: '_echarts_instance_',
  'the PDF reader': 'GlobalWorkerOptions',
}

/** `import … from "./x.js"`, `export … from "./x.js"` and `import "./x.js"`, not `import("./x.js")`. */
const STATIC_IMPORT = /\b(?:from|import)\s*["']\.\/([^"']+\.js)["']/g

/** Entry file named by the client manifest of the server bundle. */
export const findEntryFile = manifest => {
  const entryIndex = manifest.indexOf('isEntry:true')
  return entryIndex < 0
    ? undefined
    : [
        ...manifest
          .slice(Math.max(0, entryIndex - 600), entryIndex + 200)
          .matchAll(/file:"([^"]+\.js)"/g),
      ].at(-1)?.[1]
}

/** The entry file, then every file it imports statically, directly or not. */
export const collectStaticFiles = (entryFile, readChunk) => {
  const files = new Set([entryFile])
  // A Set also iterates over what is added on the way.
  for (const file of files) {
    for (const [, imported] of readChunk(file).matchAll(STATIC_IMPORT)) {
      files.add(imported)
    }
  }
  return [...files]
}

/** `{ files: [{ file, rawKb, gzipKb }], totalKb, errors }` for a build output directory. */
export const checkEntryWeight = (outputDir, budgetKb = DEFAULT_BUDGET_KB) => {
  const chunksDir = join(outputDir, 'public/_nuxt')
  const readChunk = file => readFileSync(join(chunksDir, file), 'utf8')
  const entryFile = findEntryFile(
    readFileSync(
      join(outputDir, 'server/chunks/virtual/precomputed.mjs'),
      'utf8'
    )
  )
  if (!entryFile) {
    return {
      files: [],
      totalKb: 0,
      errors: ['Entry chunk not found in precomputed.mjs'],
    }
  }

  const files = collectStaticFiles(entryFile, readChunk).map(file => {
    const content = readFileSync(join(chunksDir, file))
    return {
      file,
      rawKb: content.length / 1024,
      gzipKb: gzipSync(content, { level: 9 }).length / 1024,
    }
  })
  const totalKb = files.reduce((total, { gzipKb }) => total + gzipKb, 0)

  const errors = []
  const allChunks = readdirSync(chunksDir).filter(file => file.endsWith('.js'))
  for (const [library, marker] of Object.entries(ON_DEMAND_LIBRARIES)) {
    const holders = allChunks.filter(file => readChunk(file).includes(marker))
    if (!holders.length) {
      errors.push(
        `No chunk holds ${library} ("${marker}"): update ON_DEMAND_LIBRARIES`
      )
    }
    for (const { file } of files.filter(({ file }) => holders.includes(file))) {
      errors.push(
        `${file} holds ${library} and loads on every page: the entry imports it statically (codeSplitting groups of nuxt.config.ts)`
      )
    }
  }
  if (totalKb > budgetKb) {
    errors.push(
      `Entry chunk and its static imports exceed ${budgetKb} KB gzip (${totalKb.toFixed(1)} KB)`
    )
  }
  return { files, totalKb, errors }
}

if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) {
  const budgetKb = Number(process.argv[2] ?? DEFAULT_BUDGET_KB)
  const { files, totalKb, errors } = checkEntryWeight(
    process.argv[3] ?? DEFAULT_OUTPUT_DIR,
    budgetKb
  )
  for (const { file, rawKb, gzipKb } of files) {
    console.log(
      `${file}: ${rawKb.toFixed(0)} KB raw, ${gzipKb.toFixed(1)} KB gzip`
    )
  }
  console.log(
    `Entry chunk with its static imports: ${totalKb.toFixed(1)} KB gzip (budget ${budgetKb} KB)`
  )
  for (const error of errors) {
    console.error(`::error::${error}`)
  }
  process.exitCode = errors.length ? 1 : 0
}
