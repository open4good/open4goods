import {
  expect,
  test,
  type APIRequestContext,
  type Page,
} from '@playwright/test'

/**
 * Vuetify's theme sheet (GOU-4319). It weighed 163 KB in the `<body>` of every page: four themes and a
 * `bg-`, `text-`, `border-` and `on-` class for each of their colours. The server now writes only the two
 * themes the flag can serve and the colour classes of the page, in `<head>`; the client writes the full sheet
 * into the same element at hydration.
 */
const COOKIE_NAME = 'open4goods-preferred-theme'
const DESIGN_V1_OFF_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_OFF_PORT ?? 4106}`
const ARTICLE_PATH = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const PAGES = ['/', ARTICLE_PATH, '/televiseurs']
const MAX_SHEET_LENGTH = 60_000

const SHEET_PATTERN =
  /<style id="vuetify-theme-stylesheet"[^>]*>([\s\S]*?)<\/style>/g
const COLOUR_CLASS_RULE = /(?:^|[{}\s])\.((?:bg|text|border|on)-[\w-]+)\s*\{/g

const themeBlocks = (css: string) =>
  [...css.matchAll(/\.v-theme--([\w-]+)\s*\{/g)].map(match => match[1])

const colourClasses = (css: string) =>
  new Set([...css.matchAll(COLOUR_CLASS_RULE)].map(match => match[1]!))

const classesOf = (html: string) =>
  new Set(
    [...html.matchAll(/\sclass="([^"]*)"/g)].flatMap(match =>
      (match[1] ?? '').split(/\s+/).filter(Boolean)
    )
  )

const readServerSheet = async (
  request: APIRequestContext,
  url: string,
  theme?: 'dark'
) => {
  const response = await request.get(url, {
    headers: theme ? { cookie: `${COOKIE_NAME}=${theme}` } : {},
  })
  expect(response.status()).toBe(200)
  const html = await response.text()
  const sheets = [...html.matchAll(SHEET_PATTERN)]
  expect(sheets).toHaveLength(1)
  const sheet = sheets[0]!

  return {
    css: sheet[1] ?? '',
    inHead: sheet.index! < html.indexOf('</head>'),
    pageClasses: classesOf(html.replace(sheet[0], '')),
  }
}

const readClientSheet = (page: Page) =>
  page.evaluate(() => {
    const sheets = document.querySelectorAll('style#vuetify-theme-stylesheet')
    return {
      count: sheets.length,
      inHead: sheets[0]?.parentElement === document.head,
      css: sheets[0]?.textContent ?? '',
    }
  })

for (const path of PAGES) {
  for (const theme of [undefined, 'dark'] as const) {
    test(`${path} (${theme ?? 'light'}): the server sheet carries the v1 themes and the colour classes of the page`, async ({
      page,
      request,
    }) => {
      const server = await readServerSheet(request, path, theme)

      expect(server.inHead).toBe(true)
      expect(server.css.length).toBeLessThanOrEqual(MAX_SHEET_LENGTH)
      expect(themeBlocks(server.css)).toEqual(['nudger-v1', 'dark-v1'])

      if (theme) {
        await page.context().addCookies([
          {
            name: COOKIE_NAME,
            value: theme,
            url: test.info().project.use.baseURL!,
          },
        ])
      }
      await page.goto(path)
      await expect
        .poll(async () => (await readClientSheet(page)).css.length)
        .toBeGreaterThan(server.css.length)
      const client = await readClientSheet(page)

      expect(client.count).toBe(1)
      expect(client.inHead).toBe(true)
      expect(themeBlocks(client.css)).toEqual(['nudger-v1', 'dark-v1'])

      // Every colour class an element of the page carries, with a rule in the full sheet, has it in the
      // server sheet too: nothing loses its colour before hydration.
      const serverClasses = colourClasses(server.css)
      const missing = [...colourClasses(client.css)].filter(
        className =>
          server.pageClasses.has(className) && !serverClasses.has(className)
      )
      expect(missing).toEqual([])
      // And the client keeps every colour class, for what it renders itself.
      expect(colourClasses(client.css).size).toBeGreaterThan(400)
    })
  }
}

test('flag off: the server sheet carries the current themes only', async ({
  request,
}) => {
  const server = await readServerSheet(
    request,
    `${DESIGN_V1_OFF_URL}${ARTICLE_PATH}`
  )

  expect(server.inHead).toBe(true)
  expect(themeBlocks(server.css)).toEqual(['light', 'dark'])
})
