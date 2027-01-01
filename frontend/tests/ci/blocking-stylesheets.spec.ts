import { expect, test } from '@playwright/test'

/**
 * Blocking stylesheets that the server render links on each page family (GOU-4320). A blog article
 * loaded the core, content (every content page, 32 KB gzip) and listing sheets: a reading page now
 * links core and reading only, and the server writes the reading sheet into the page instead of
 * linking it (GOU-4330): one blocking request. `pnpm check:css` reads the build manifest; this test
 * reads the rendered HTML, which also holds the sheets of the components the page renders.
 */
const PAGES: ReadonlyArray<{
  path: string
  sheets: string[]
  inlineSheets?: string[]
}> = [
  {
    path: '/blog/quelle-taille-de-tv-choisir-pour-son-salon',
    sheets: ['styles-core'],
    inlineSheets: ['styles-reading'],
  },
  {
    path: '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
    sheets: ['styles-core'],
    inlineSheets: ['styles-reading'],
  },
  // No sheet of their own: a scoped style in the sign-in page would link `styles-content` (GOU-5341).
  { path: '/auth/login', sheets: ['styles-core'] },
  {
    path: '/mentions-legales',
    sheets: ['styles-core'],
    inlineSheets: ['styles-reading'],
  },
  // Off the sheet of the other content pages (GOU-5948).
  { path: '/', sheets: ['styles-core', 'styles-home'] },
  { path: '/blog', sheets: ['styles-core', 'styles-content'] },
  {
    path: '/televiseurs',
    sheets: ['styles-core', 'styles-category', 'styles-listing'],
  },
  {
    path: '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025',
    sheets: ['styles-core', 'styles-product'],
  },
]

const linkedSheets = (html: string): string[] =>
  [
    ...html.matchAll(
      /<link rel="stylesheet" href="[^"]*\/(styles-[a-z-]+)\.[\w-]+\.css"/g
    ),
  ].map(match => match[1]!)

// The inline copy takes the place of the link, before the other `<head>` styles: same cascade and layer order.
const inlinedSheets = (html: string): string[] =>
  [
    ...html.matchAll(
      /<style data-inline-sheet="(styles-[a-z-]+)\.[\w-]+\.css">[^<]+<\/style>/g
    ),
  ].map(match => match[1]!)

for (const { path, sheets, inlineSheets = [] } of PAGES) {
  test(`${path} links the ${sheets.join(', ')} sheets only`, async ({
    request,
  }, { project }) => {
    // `/` runs in the `home-vitrine` project too: one sheet more, of its own (GOU-5944).
    const expected =
      project.name === 'home-vitrine'
        ? [...sheets, 'styles-home-vitrine']
        : sheets
    const response = await request.get(path)
    expect(response.status()).toBe(200)
    const html = await response.text()
    expect(linkedSheets(html).sort()).toEqual([...expected].sort())
    expect(inlinedSheets(html)).toEqual(inlineSheets)
    if (inlineSheets.length) {
      expect(html.indexOf('data-inline-sheet=')).toBeLessThan(
        html.indexOf('<style id="vuetify-theme-stylesheet"')
      )
    }
  })
}
