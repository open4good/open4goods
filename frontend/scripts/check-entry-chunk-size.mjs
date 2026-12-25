#!/usr/bin/env node
/**
 * Budget guard for the client entry chunk (GOU-2698). Run after `pnpm build`:
 * reads the entry file from the server-side client manifest and fails when its
 * gzip size (KiB) exceeds the budget. Before GOU-2698 the entry embedded the whole
 * @mdi/js package (1 MB gzip). The budget leaves about 2 KB of headroom over the measured
 * entry: every page adds its route record to the entry, so a budget set at the measured
 * size blocks any new page (the /assistant-ia page added 0.5 KB, ADR 0022), while a
 * regression of the GOU-2698 kind is hundreds of KB. GOU-4343 moved the `mdi-*` icon table and
 * the @mdi/js paths of the pages out of the entry (246.9 KB to 209.5 KB): their return adds about
 * 37 KB, far over the headroom, and tests/ci/mdi-icon-hydration.spec.ts looks for the table itself.
 * GOU-4902 raised the budget from 212 KB to 215 KB: @nuxtjs/i18n 10.8 and vue-i18n 11.5 add 3.8 KB
 * (208.7 KB to 212.5 KB) of library runtime, first the HTML sanitizer of @intlify/shared. The client
 * needs the message compiler (no `dropMessageCompiler`): it receives the messages as plain text.
 * GOU-5183 kept the budget and took out two libraries no page runs (214.9 KB to 211.9 KB): the unused @nuxt/icon
 * module and vue-hotjar, now downloaded only when Hotjar runs.
 *
 * Usage: node scripts/check-entry-chunk-size.mjs [budgetKb]
 */
import { readFileSync } from 'node:fs'
import { gzipSync } from 'node:zlib'

const BUDGET_KB = Number(process.argv[2] ?? 215)
const manifest = readFileSync(
  new URL('../.output/server/chunks/virtual/precomputed.mjs', import.meta.url),
  'utf8'
)

const entryIndex = manifest.indexOf('isEntry:true')
const entryFile = manifest
  .slice(Math.max(0, entryIndex - 600), entryIndex + 200)
  .match(/file:"([^"]+\.js)"/g)
  ?.at(-1)
  ?.match(/file:"([^"]+)"/)?.[1]

if (entryIndex < 0 || !entryFile) {
  console.error('::error::Entry chunk not found in precomputed.mjs')
  process.exit(1)
}

const content = readFileSync(
  new URL(`../.output/public/_nuxt/${entryFile}`, import.meta.url)
)
const gzipKb = gzipSync(content, { level: 9 }).length / 1024
console.log(
  `Entry chunk ${entryFile}: ${(content.length / 1024).toFixed(0)} KB raw, ${gzipKb.toFixed(1)} KB gzip (budget ${BUDGET_KB} KB)`
)

if (gzipKb > BUDGET_KB) {
  console.error(`::error::Entry chunk exceeds ${BUDGET_KB} KB gzip`)
  process.exit(1)
}
