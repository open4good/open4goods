// Fails when the build emits more stylesheets than the budget (GOU-2849).
// With `build.cssCodeSplit: false` Nuxt links a single sheet; the budget of 4
// leaves room for a legitimate split while catching a return to per-route CSS.
import { readdirSync } from 'node:fs'
import { join } from 'node:path'

const MAX_SHEETS = 4
const dir = join(process.cwd(), '.output/public/_nuxt')
const sheets = readdirSync(dir).filter(file => file.endsWith('.css'))

if (sheets.length > MAX_SHEETS) {
  console.error(
    `CSS budget exceeded: ${sheets.length} stylesheets in ${dir} (max ${MAX_SHEETS}): ${sheets.join(', ')}`
  )
  process.exit(1)
}
console.log(`CSS budget OK: ${sheets.length}/${MAX_SHEETS} stylesheets`)
