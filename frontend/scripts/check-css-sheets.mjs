// Fails when a page family links too many or too heavy blocking stylesheets (GOU-2849, GOU-2915).
// With `build.cssCodeSplit: true` and the `ui-*` manual chunks (nuxt.config.ts), the product page
// links entry + ui-cards + ui-product and a listing links entry + ui-cards + ui-category.
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { gzipSync } from 'node:zlib'

const MAX_SHEETS = 4
const MAX_GZIP_BYTES = 70 * 1024
const dir = join(process.cwd(), '.output/public/_nuxt')
const files = readdirSync(dir).filter(file => file.endsWith('.css'))
const pick = prefix => files.find(file => file.startsWith(`${prefix}.`))
const families = {
  product: ['entry', 'ui-cards', 'ui-product'],
  listing: ['entry', 'ui-cards', 'ui-category'],
}

let failed = false
for (const [name, prefixes] of Object.entries(families)) {
  const sheets = prefixes.map(pick).filter(Boolean)
  const gzip = sheets.reduce(
    (sum, file) => sum + gzipSync(readFileSync(join(dir, file))).length,
    0
  )
  const message = `${name}: ${sheets.length}/${prefixes.length} sheets, ${(gzip / 1024).toFixed(1)} KB gzip`
  if (sheets.length !== prefixes.length || sheets.length > MAX_SHEETS || gzip > MAX_GZIP_BYTES) {
    console.error(`CSS budget exceeded (max ${MAX_SHEETS} sheets, ${MAX_GZIP_BYTES / 1024} KB gzip) - ${message}`)
    failed = true
  } else {
    console.log(`CSS budget OK - ${message}`)
  }
}
process.exit(failed ? 1 : 0)
