// Lists the blocking stylesheets (count, gzip size) the SSR links for given route modules (GOU-2915).
// Usage: node scripts/css-per-route.mjs [module ...]  (after `pnpm build`)
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { gzipSync } from 'node:zlib'
import { pathToFileURL } from 'node:url'

const root = process.cwd()
const manifest = (
  await import(
    pathToFileURL(join(root, '.output/server/chunks/build/client.precomputed.mjs'))
  )
).default
const modules = process.argv.slice(2)
const keys = modules.length
  ? modules
  : Object.keys(manifest.dependencies).filter(k => /^(components\/pages\/(Product|Category)Page|pages\/\[\.\.\.slug\]|pages\/index|pages\/blog\/index)/.test(k) && k.endsWith('.vue'))
for (const key of keys) {
  const styles = Object.keys(manifest.dependencies[key]?.styles ?? {})
  let total = 0
  for (const f of styles) {
    total += gzipSync(readFileSync(join(root, '.output/public/_nuxt', f))).length
  }
  console.log(`${key}: ${styles.length} sheets, ${(total / 1024).toFixed(1)} KB gzip`)
}
