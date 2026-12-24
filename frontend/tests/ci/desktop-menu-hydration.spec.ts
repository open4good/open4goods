import { expect, test, type Page } from '@playwright/test'

/**
 * The desktop menu of the header (`TheHeroMenuDesktop.vue`) is in the server HTML of every page but
 * hidden under the Vuetify `md` threshold (840 px). It hydrates only from that width, or when the page
 * leaves the theme of the server HTML: a mobile does not run its setup, its mega menus or its
 * category navigation (GOU-4339). Vue still loads the chunk of a lazily hydrated component before it
 * applies the strategy (`__asyncHydrate`): the 20 KB chunk is downloaded, not hydrated.
 */
const ARTICLE = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const PAGES = ['/', ARTICLE]

const HYDRATION_MESSAGE = /hydration/i
// Compiled in the desktop menu chunk only: a script that holds it is that chunk.
const DESKTOP_MENU_MARKER = 'products-menu__cta-action'
// Elements of the menu that carry a theme class, its mega menus included once mounted.
const MENU_ELEMENTS =
  '#container-main-menu, #container-main-menu *, .products-menu, .products-menu *, .community-menu, .community-menu *'
const MOBILE = { width: 390, height: 844 }
const DESKTOP = { width: 1280, height: 900 }

/** Scripts served while the page loads and the URLs of the category navigation calls. */
const watchPage = (page: Page) => {
  const scripts = new Map<string, Promise<string>>()
  const navigationCalls: string[] = []
  const errors: string[] = []
  page.on('response', response => {
    if (/\/_nuxt\/.+\.js$/.test(response.url())) {
      scripts.set(
        response.url(),
        response.text().catch(() => '')
      )
    }
  })
  page.on('request', request => {
    if (request.url().includes('/api/categories/navigation')) {
      navigationCalls.push(request.url())
    }
  })
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.push(`${message.type()}: ${message.text()}`)
    }
  })
  const desktopMenuScripts = async () => {
    const found: string[] = []
    for (const [url, body] of scripts) {
      if ((await body).includes(DESKTOP_MENU_MARKER)) {
        found.push(url)
      }
    }
    return found
  }
  return { desktopMenuScripts, navigationCalls, errors }
}

/** Menu elements left with the light theme class. */
const lightThemedMenuElements = (page: Page) =>
  page.evaluate(
    selector =>
      [...document.querySelectorAll(selector)]
        .filter(element => element.classList.contains('v-theme--nudger-v1'))
        .map(
          element =>
            `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 3).join('.')}`
        ),
    MENU_ELEMENTS
  )

const waitForHydration = async (page: Page) => {
  await page.waitForLoadState('networkidle')
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
}

test.describe('desktop menu in the server HTML', () => {
  for (const path of PAGES) {
    test(`${path} renders the desktop menu on the server`, async ({
      browser,
      request,
    }) => {
      const response = await request.get(path)
      expect(response.status(), path).toBe(200)
      const context = await browser.newContext({ javaScriptEnabled: false })
      const page = await context.newPage()
      await page.setContent(await response.text())
      const menu = page.locator('#container-main-menu')
      await expect(menu).toHaveCount(1)
      const items = await menu.locator('[role="menuitem"]').allTextContents()
      expect(items.map(item => item.trim())).toEqual([
        'Impact Score',
        'Les produits',
        'Blog',
        expect.any(String),
      ])
      // Vuetify renders overlays on the client only: the server HTML carried no link of the mega menus
      // before GOU-4339 either (`eager` mounts them at hydration). Fails if that changes, so that the SEO
      // effect is decided on purpose.
      await expect(page.locator('.products-menu a[href]')).toHaveCount(0)
      await expect(page.locator('.community-menu a[href]')).toHaveCount(0)
      await context.close()
    })
  }
})

test.describe('desktop menu on a mobile', () => {
  for (const path of PAGES) {
    test(`${path} does not hydrate it at 390 px`, async ({ browser }) => {
      const context = await browser.newContext({
        viewport: MOBILE,
        isMobile: true,
        hasTouch: true,
        userAgent:
          'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36',
      })
      const page = await context.newPage()
      const watched = watchPage(page)
      await page.goto(path)
      await waitForHydration(page)

      // Hydrated, the menu mounts its `eager` mega menus in the overlay container.
      await expect(page.locator('.products-menu')).toHaveCount(0)
      // Its code left the entry chunk.
      const entry = await page
        .locator('script[type="module"][src]')
        .first()
        .getAttribute('src')
      expect(await watched.desktopMenuScripts()).not.toContainEqual(
        expect.stringContaining(String(entry))
      )
      await expect(page.locator('#container-main-menu')).toBeHidden()
      await expect(
        page.getByRole('button', { name: 'Ouvrir le menu' })
      ).toBeVisible()
      expect(watched.errors, 'page errors and hydration messages').toEqual([])

      // Wider than the threshold (tablet turned, window resized): it hydrates.
      await page.setViewportSize(DESKTOP)
      await expect(page.locator('.products-menu')).toHaveCount(1)
      await page
        .locator('#container-main-menu')
        .getByRole('menuitem', { name: 'Les produits' })
        .hover()
      await expect(page.locator('.products-menu')).toBeVisible()
      expect(watched.navigationCalls, 'navigation fetched again').toEqual([])
      expect(watched.errors, 'page errors and hydration messages').toEqual([])
      await context.close()
    })
  }

  test('a dark system hydrates it in dark at 390 px', async ({ page }) => {
    await page.setViewportSize(MOBILE)
    await page.emulateMedia({ colorScheme: 'dark' })
    await page.goto(ARTICLE)
    await waitForHydration(page)
    await expect(page.locator('.v-application')).toHaveClass(/v-theme--dark-v1/)
    await expect(
      page.locator('#container-main-menu .v-list').first()
    ).toHaveClass(/v-theme--dark-v1/)
    expect(await lightThemedMenuElements(page)).toEqual([])
  })
})

test.describe('desktop menu on a desktop', () => {
  test('hydrates with the page, opens the mega menus and searches', async ({
    page,
  }) => {
    await page.setViewportSize(DESKTOP)
    const watched = watchPage(page)
    await page.goto(ARTICLE)
    await waitForHydration(page)
    expect(await watched.desktopMenuScripts()).toHaveLength(1)

    const menu = page.locator('#container-main-menu')
    await menu.getByRole('menuitem', { name: 'Les produits' }).hover()
    const products = page.locator('.products-menu')
    await expect(products).toBeVisible()
    expect(await products.locator('a[href]').count()).toBeGreaterThan(0)

    await menu.locator('.main-menu-items--community').hover()
    const community = page.locator('.community-menu')
    await expect(community).toBeVisible()
    expect(await community.locator('a[href]').count()).toBeGreaterThan(0)

    // The navigation of the server payload is reused: no second call at hydration.
    expect(watched.navigationCalls, 'navigation fetched again').toEqual([])

    await menu
      .getByRole('button', { name: 'Ouvrir la recherche rapide' })
      .click()
    const search = menu.locator('.main-menu-search__field input')
    await expect(search).toBeFocused()
    await search.fill('televiseur')
    await search.press('Enter')
    await expect(page).toHaveURL(/[?&]q=televiseur/)
    expect(watched.errors, 'page errors and hydration messages').toEqual([])
  })

  test('a mega menu link navigates', async ({ page }) => {
    await page.setViewportSize(DESKTOP)
    await page.goto(ARTICLE)
    await waitForHydration(page)
    await page
      .locator('#container-main-menu')
      .getByRole('menuitem', { name: 'Les produits' })
      .hover()
    const link = page.locator('.products-menu a[href^="/"]').first()
    await expect(link).toBeVisible()
    const href = await link.getAttribute('href')
    await link.click()
    await expect(page).toHaveURL(new RegExp(`${href}$`))
  })

  test('a dark system without cookie renders it in dark', async ({ page }) => {
    await page.setViewportSize(DESKTOP)
    await page.emulateMedia({ colorScheme: 'dark' })
    await page.goto(ARTICLE)
    await waitForHydration(page)
    await expect(page.locator('.v-application')).toHaveClass(/v-theme--dark-v1/)
    await page
      .locator('#container-main-menu')
      .getByRole('menuitem', { name: 'Les produits' })
      .hover()
    await expect(page.locator('.products-menu')).toBeVisible()
    await expect(page.locator('.products-menu')).toHaveClass(/v-theme--dark-v1/)
    expect(await lightThemedMenuElements(page)).toEqual([])
  })

  // 840 px: the narrowest header that shows this menu, where a button more cut the logo; 1145 px: the narrowest
  // one that shows the account name (GOU-5114).
  for (const { width, session } of [
    { width: 840, session: 'anonymous' },
    { width: 840, session: 'signed in' },
    { width: 1145, session: 'signed in' },
  ]) {
    test(`the theme button holds in the header at ${width} px, ${session}`, async ({
      browser,
      baseURL,
    }) => {
      const context = await browser.newContext({
        viewport: { width, height: 900 },
        serviceWorkers: 'block',
      })
      if (session === 'signed in') {
        const part = (value: object) =>
          Buffer.from(JSON.stringify(value)).toString('base64url')
        // Only decoded by the frontend, never verified there: a session of the stub needs no signature.
        const token = `${part({ alg: 'none' })}.${part({
          sub: 'prenom.compose-testeur',
          roles: [],
          exp: Math.floor(Date.now() / 1000) + 3600,
        })}.x`
        await context.addCookies([
          { name: 'access_token', value: token, url: baseURL! },
        ])
      }
      const page = await context.newPage()
      const box = () => page.getByTestId('hero-theme-toggle').boundingBox()

      // Without the scripts: the box of the server HTML is the hydrated one, nothing moves.
      await page.route(/\/_nuxt\/.+\.js$/, route => route.abort())
      await page.goto(ARTICLE)
      const served = await box()
      expect(served).toMatchObject({ width: 48, height: 48 })

      await page.unroute(/\/_nuxt\/.+\.js$/)
      await page.goto(ARTICLE)
      await waitForHydration(page)
      await expect(page.getByTestId('hero-account-menu-activator')).toHaveCount(
        session === 'signed in' ? 1 : 0
      )
      expect(await box()).toEqual(served)

      const overflow = await page.evaluate(() => {
        const header = document.querySelector('header.v-app-bar, .v-app-bar')!
        const { right } = header.getBoundingClientRect()
        return [...header.querySelectorAll('a, button, img, [role="menuitem"]')]
          .map(element => element.getBoundingClientRect())
          .filter(rect => rect.width && (rect.right > right || rect.left < 0))
          .length
      })
      expect(overflow, 'header elements out of the window').toBe(0)
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth)
      ).toBeLessThanOrEqual(width)

      // The title of the bar cuts what it cannot hold: a cut logo overflows nothing, compare the two boxes.
      const cut = await page.evaluate(() => {
        const logo = document.querySelector('#main-logo-link')!
        const title = logo.closest('.v-toolbar-title')!
        return (
          logo.getBoundingClientRect().right -
          title.getBoundingClientRect().right
        )
      })
      expect(cut, 'pixels of the logo cut').toBeLessThanOrEqual(0)

      // The open search field takes the place of the logo: it does not push the theme button out.
      if (session === 'anonymous') {
        await page
          .getByRole('button', { name: 'Ouvrir la recherche rapide' })
          .click()
        await expect(page.locator('.main-menu-search__activator')).toHaveCount(
          0
        )
        await expect
          .poll(async () => {
            const { x, width: size } = (await box())!
            return x + size
          })
          .toBeLessThanOrEqual(width)
      }
      await context.close()
    })
  }

  test('the theme button works from the keyboard, with a visible focus', async ({
    page,
  }) => {
    await page.setViewportSize(DESKTOP)
    await page.goto(ARTICLE)
    await waitForHydration(page)
    const button = page.getByTestId('hero-theme-toggle')
    // The search button is just before it.
    await page
      .getByRole('button', { name: 'Ouvrir la recherche rapide' })
      .focus()
    await page.keyboard.press('Tab')
    await expect(button).toBeFocused()
    await expect(button).toHaveCSS('outline-style', 'solid')
    await expect(button).toHaveCSS('outline-width', '2px')
    await page.keyboard.press('Enter')
    await expect(page.locator('.v-application')).toHaveClass(/v-theme--dark-v1/)
    await expect(button).toBeFocused()
    await expect(button).toHaveAccessibleName('Passer au thème clair')
    expect(await lightThemedMenuElements(page)).toEqual([])
  })
})
