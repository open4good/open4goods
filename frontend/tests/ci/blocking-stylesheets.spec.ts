import { expect, test } from '@playwright/test'

/**
 * Blocking stylesheets that the server render links on each page family (GOU-4320). A blog article
 * loaded the core, content (every content page, 32 KB gzip) and listing sheets: a reading page now
 * links core and reading only. `pnpm check:css` reads the build manifest; this test reads the
 * rendered HTML, which also holds the sheets of the components the page renders.
 */
const PAGES: ReadonlyArray<{ path: string; sheets: string[] }> = [
  {
    path: '/blog/quelle-taille-de-tv-choisir-pour-son-salon',
    sheets: ['styles-core', 'styles-reading'],
  },
  {
    path: '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
    sheets: ['styles-core', 'styles-reading'],
  },
  { path: '/', sheets: ['styles-core', 'styles-content'] },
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

for (const { path, sheets } of PAGES) {
  test(`${path} links the ${sheets.join(', ')} sheets only`, async ({
    request,
  }) => {
    const response = await request.get(path)
    expect(response.status()).toBe(200)
    expect(linkedSheets(await response.text()).sort()).toEqual(
      [...sheets].sort()
    )
  })
}
