// Fails when the build links more than one blocking stylesheet or when it outgrows its budget (GOU-2849, GOU-2915).
// With `build.cssCodeSplit: false` Nuxt links a single sheet on every page (product, listing, home, blog, content);
// the budget is the measured gzip size plus 2 KB. The next reduction is tracked in GOU-2934.
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { gzipSync } from 'node:zlib'

const MAX_SHEETS = 1
const MAX_GZIP_BYTES = 100 * 1024
const dir = join(process.cwd(), '.output/public/_nuxt')
const sheets = readdirSync(dir).filter(file => file.endsWith('.css'))
const gzip = sheets.reduce(
  (sum, file) => sum + gzipSync(readFileSync(join(dir, file))).length,
  0
)
const message = `${sheets.length} blocking sheet(s), ${(gzip / 1024).toFixed(1)} KB gzip`
if (sheets.length !== MAX_SHEETS || gzip > MAX_GZIP_BYTES) {
  console.error(
    `CSS budget exceeded (${MAX_SHEETS} sheet, ${MAX_GZIP_BYTES / 1024} KB gzip) - ${message}`
  )
  process.exit(1)
}
console.log(`CSS budget OK - ${message}`)
