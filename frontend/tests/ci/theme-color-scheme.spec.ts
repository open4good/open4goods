import { expect, test, type Page } from '@playwright/test'

/**
 * Automatic dark theme (GOU-3961). The server only sees the theme cookie: without it, it renders the
 * light theme. A visitor whose system is dark used to get a mixed page: the client switched the
 * Vuetify theme before hydration, `:root` and the logos went dark, the class of `.v-application` (and
 * so every surface under it) stayed light. The client now hydrates the light page, then switches the
 * whole page and stores the cookie, so the next pages are rendered dark by the server.
 */
const COOKIE_NAME = 'open4goods-preferred-theme'
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_PORT ?? 4106}`
const PAGES = ['/', '/televiseurs']
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]

const THEMES = {
  off: { light: 'v-theme--light', dark: 'v-theme--dark' },
  on: { light: 'v-theme--nudger-v1', dark: 'v-theme--dark-v1' },
} as const

// Theme class of the root, and the background variable seen by the root and by `:root`: a mixed page
// has the class of one theme and the `:root` variables of the other.
const readTheme = (page: Page) =>
  page.evaluate(() => {
    const app = document.querySelector('.v-application')!
    const variable = (element: Element) =>
      getComputedStyle(element).getPropertyValue('--v-theme-background').trim()
    return {
      classes: [...app.classList].filter(name => name.startsWith('v-theme--')),
      appBackground: variable(app),
      rootBackground: variable(document.documentElement),
    }
  })

const expectWholePage = async (page: Page, themeClass: string) => {
  await expect
    .poll(async () => (await readTheme(page)).classes)
    .toEqual([themeClass])
  const theme = await readTheme(page)
  expect(theme.appBackground).toBe(theme.rootBackground)
}

const themeCookie = async (page: Page) =>
  (await page.context().cookies()).find(cookie => cookie.name === COOKIE_NAME)
    ?.value ?? null

const renderedRootClass = (html: string) =>
  /class="v-application([^"]*)"/.exec(html)?.[1] ?? ''

for (const [flag, baseURL] of [
  ['off', undefined],
  ['on', DESIGN_V1_URL],
] as const) {
  test.describe(`design v1 flag ${flag}`, () => {
    test.use({ baseURL })
    const themes = THEMES[flag]

    for (const path of PAGES) {
      for (const viewport of VIEWPORTS) {
        test(`dark system, no cookie: ${path} at ${viewport.width} px is dark throughout`, async ({
          page,
        }, testInfo) => {
          await page.setViewportSize(viewport)
          await page.emulateMedia({ colorScheme: 'dark' })

          const response = await page.goto(path, { waitUntil: 'networkidle' })
          expect(response?.status()).toBe(200)
          // The server cannot know the system preference: the first page is rendered light.
          expect(renderedRootClass(await response!.text())).toContain(
            themes.light
          )
          await expectWholePage(page, themes.dark)
          expect(await themeCookie(page)).toBe('dark')
          await testInfo.attach(
            `${flag}-dark${path.replace(/\W/g, '-')}${viewport.width}`,
            {
              body: await page.screenshot(),
              contentType: 'image/png',
            }
          )

          // The cookie now gets the next page rendered dark by the server, without any switch.
          const next = await page.goto(path, { waitUntil: 'networkidle' })
          expect(renderedRootClass(await next!.text())).toContain(themes.dark)
          await expectWholePage(page, themes.dark)
        })
      }

      test(`light system, no cookie: ${path} stays light, no cookie stored`, async ({
        page,
      }) => {
        await page.emulateMedia({ colorScheme: 'light' })
        await page.goto(path, { waitUntil: 'networkidle' })

        await expectWholePage(page, themes.light)
        expect(await themeCookie(page)).toBeNull()
      })
    }

    for (const [cookie, system] of [
      ['light', 'dark'],
      ['dark', 'light'],
    ] as const) {
      test(`cookie ${cookie} wins over a ${system} system`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          {
            name: COOKIE_NAME,
            value: cookie,
            url: baseURL ?? test.info().project.use.baseURL!,
          },
        ])
        await page.emulateMedia({ colorScheme: system })

        const response = await page.goto('/', { waitUntil: 'networkidle' })
        expect(renderedRootClass(await response!.text())).toContain(
          themes[cookie]
        )
        await expectWholePage(page, themes[cookie])
        expect(await themeCookie(page)).toBe(cookie)
      })
    }
  })
}
