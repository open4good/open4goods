// Fails when a page family links too many blocking stylesheets or outgrows its gzip budget (GOU-2849, GOU-2915, GOU-2934, GOU-3589, GOU-3969, GOU-4008, GOU-4320, GOU-4792, GOU-4981, GOU-5944, GOU-5948, GOU-5949).
// Styles are grouped into CSS-only chunks by `config/style-chunks.ts`. The sheets of a family are those the SSR links for
// the entry, the default layout and the family's route components (client manifest, after `pnpm build`).
// Budgets are the measured gzip size plus 2 KB; product and category pages must stay at or below 70 KB.
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { gzipSync } from 'node:zlib'

const KB = 1024
const MAX_SHEETS = 3
const STYLE_SHEET =
  /^styles-(core|catalog|product|category|listing|content|reading|admin|compare|home|home-vitrine|code-highlight|on-demand)\.[\w-]+\.css$/
const FAMILIES = [
  // 64 KB: 61.9 KB measured once the styles shared by the reading pages and the other ones (page banner) moved
  // to core, off the third sheet of the article (GOU-4320).
  {
    name: 'product',
    budget: 64 * KB,
    chunks: [{ src: 'pages/[...slug].vue' }, { name: 'ProductPage' }],
  },
  // 56 KB: 54.4 KB measured once ProductCard and the lists import the v1 note (GOU-3885).
  {
    name: 'category',
    budget: 56 * KB,
    chunks: [
      { src: 'pages/[...slug].vue' },
      { src: 'components/pages/CategoryPage.vue' },
    ],
  },
  // Home page: core and its own sheet, off the sheet of the other content pages (GOU-5948). 54.2 KB measured plus 5 %.
  {
    name: 'home',
    budget: 57 * KB,
    maxSheets: 2,
    chunks: [
      { src: 'pages/index.vue' },
      { src: 'components/home/vitrine/HomeVitrine.vue' },
    ],
  },
  // Former home page, when `homeVitrineEnabled` is off (GOU-5949).
  {
    name: 'home-former',
    budget: 54 * KB,
    maxSheets: 2,
    chunks: [
      { src: 'pages/index.vue' },
      { src: 'components/home/HomeFormer.vue' },
    ],
  },
  // 72 KB: 70.4 KB measured once the reading pages have their own sheet (GOU-4320).
  {
    name: 'blog',
    budget: 72 * KB,
    chunks: [{ src: 'pages/blog/index.vue' }],
  },
  // Reading pages (article, guide, CMS page): core and reading only, two sheets (GOU-4320).
  {
    name: 'article',
    budget: 55 * KB,
    maxSheets: 2,
    chunks: [{ src: 'pages/blog/[slug].vue' }],
  },
  {
    name: 'guide',
    budget: 55 * KB,
    maxSheets: 2,
    chunks: [{ src: 'pages/[categorySlug]/[...guideSlug].vue' }],
  },
  {
    name: 'content',
    budget: 55 * KB,
    maxSheets: 2,
    chunks: [
      { src: 'pages/[...slug].vue' },
      { src: 'components/cms/CmsFullPageRenderer.vue' },
    ],
  },
  // Content page that lists products: core, content and listing (GOU-3589). 78 KB: 76.2 KB measured once the
  // ImpactScore and content pages read the DA v1 tokens, `var(--space-*)` being longer than the literals (GOU-3969).
  {
    name: 'search',
    budget: 78 * KB,
    chunks: [{ src: 'pages/search/index.vue' }],
  },
  // Comparator: core, content and its own sheet, kept off the blog (GOU-4981).
  {
    name: 'compare',
    budget: 74 * KB,
    chunks: [{ src: 'pages/compare/index.vue' }],
  },
]

const root = process.cwd()
const publicDir = join(root, '.output/public/_nuxt')
const { dependencies, entrypoints } = (
  await import(
    pathToFileURL(join(root, '.output/server/chunks/virtual/precomputed.mjs'))
  )
).default

const errors = []
const unknownSheets = readdirSync(publicDir).filter(
  file => file.endsWith('.css') && !STYLE_SHEET.test(file)
)
if (unknownSheets.length) {
  errors.push(
    `sheets outside config/style-chunks.ts: ${unknownSheets.join(', ')}`
  )
}

const ownMeta = key => dependencies[key]?.preload?.[key] ?? {}
const findChunks = selector =>
  Object.keys(dependencies).filter(key => {
    const meta = ownMeta(key)
    return selector.src
      ? key === selector.src || meta.src === selector.src
      : meta.name === selector.name
  })
const gzipSize = file => gzipSync(readFileSync(join(publicDir, file))).length

for (const family of FAMILIES) {
  const keys = [...entrypoints, 'layouts/default.vue']
  for (const selector of family.chunks) {
    const found = findChunks(selector)
    if (!found.length) {
      errors.push(`${family.name}: no chunk for ${JSON.stringify(selector)}`)
    }
    keys.push(...found)
  }
  const sheets = [
    ...new Set(
      keys.flatMap(key => Object.keys(dependencies[key]?.styles ?? {}))
    ),
  ]
  const gzip = sheets.reduce((sum, file) => sum + gzipSize(file), 0)
  const line = `${family.name}: ${sheets.length} sheet(s), ${(gzip / KB).toFixed(1)} KB gzip (budget ${family.budget / KB} KB) - ${sheets.join(', ')}`
  console.log(line)
  if (
    sheets.length > (family.maxSheets ?? MAX_SHEETS) ||
    gzip > family.budget
  ) {
    errors.push(line)
  }
}

// Sheet of the modules that a layout or the error page loads on demand, in no family (GOU-4007): 0.9 KB measured.
const ON_DEMAND_BUDGET = 2 * KB
for (const file of readdirSync(publicDir).filter(file =>
  file.startsWith('styles-on-demand.')
)) {
  const line = `on-demand: ${(gzipSize(file) / KB).toFixed(1)} KB gzip (budget ${ON_DEMAND_BUDGET / KB} KB) - ${file}`
  console.log(line)
  if (gzipSize(file) > ON_DEMAND_BUDGET) {
    errors.push(line)
  }
}

if (errors.length) {
  console.error(
    `CSS budget exceeded (${MAX_SHEETS} sheets per page at most):\n- ${errors.join('\n- ')}`
  )
  process.exit(1)
}
console.log('CSS budget OK')
