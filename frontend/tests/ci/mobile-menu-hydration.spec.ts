import { expect, test, type Page } from '@playwright/test'

/**
 * The closed mobile menu keeps the HTML of the page the server rendered until its first opening. After a
 * navigation, it must show the current page: search field (absent on the home page only) and active entry,
 * without a hydration mismatch (GOU-5116). Vue does not patch classes at hydration, so a wrong active entry
 * logs nothing: it is checked on its own. The install entry, never in the server HTML, must not make a
 * mismatch either (GOU-5169).
 */
test.use({
  viewport: { width: 390, height: 844 },
  hasTouch: true,
  // `page.route` does not see the requests of the service worker.
  serviceWorkers: 'block',
})

const HYDRATION_MESSAGE = /hydration/i

const menu = (page: Page) => page.locator('.mobile-menu-drawer')

const watchErrors = (page: Page) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.push(`${message.type()}: ${message.text()}`)
    }
  })
  return errors
}

/** Marks the menu of the server HTML: the mark goes away when the menu is mounted afresh. */
const markServerMenu = (page: Page) =>
  menu(page)
    .locator('nav.mobile-menu')
    .evaluate(element => element.setAttribute('data-server-menu', ''))

const clickLink = async (page: Page, path: string) => {
  await page
    .locator(`a[href="${path}"]:visible:not(.mobile-menu-drawer a)`)
    .first()
    .click()
  await expect(page).toHaveURL(url => url.pathname === path)
  await page.waitForLoadState('networkidle')
}

const openMenu = async (page: Page) => {
  await page.getByRole('button', { name: 'Ouvrir le menu' }).click()
  await expect(menu(page)).toHaveClass(/v-navigation-drawer--active/)
}

const expectMenuOf = async (
  page: Page,
  { search, active }: { search: boolean; active: string[] }
) => {
  await expect(menu(page).locator('nav.mobile-menu')).toHaveCount(1)
  await expect(menu(page).locator('.mobile-menu__search input')).toHaveCount(
    search ? 1 : 0
  )
  // Our class, and the one Vuetify sets from the router.
  for (const activeClass of [
    'mobile-menu__item--active',
    'v-list-item--active',
  ]) {
    await expect
      .poll(
        () =>
          menu(page)
            .locator(`a.${activeClass}`)
            .evaluateAll(links => links.map(link => link.getAttribute('href'))),
        { message: activeClass }
      )
      .toEqual(active)
  }
}

const CASES = [
  { from: '/', to: '/blog', search: true, active: ['/blog'] },
  { from: '/blog', to: '/', search: false, active: [] },
  { from: '/blog', to: '/televiseurs', search: true, active: [] },
]

for (const { from, to, search, active } of CASES) {
  test(`arrival on ${from}, then ${to}: the menu is the one of ${to}`, async ({
    page,
  }) => {
    const errors = watchErrors(page)
    await page.goto(from, { waitUntil: 'networkidle' })
    await markServerMenu(page)
    await clickLink(page, to)
    // The navigation itself does not run the menu: about 430 ms of CPU on a mobile (GOU-4321).
    await expect(menu(page).locator('[data-server-menu]')).toHaveCount(1)

    await openMenu(page)
    await expectMenuOf(page, { search, active })

    // The menu works and follows the next navigation.
    await menu(page).locator('a[href="/categories"]').click()
    await expect(page).toHaveURL(/\/categories$/)
    await expect(menu(page)).not.toHaveClass(/v-navigation-drawer--active/)
    await openMenu(page)
    await expectMenuOf(page, { search: true, active: ['/categories'] })
    expect(errors, 'page errors and hydration messages').toEqual([])
  })
}

test('without navigation, the menu of the server HTML is hydrated, not replaced', async ({
  page,
}) => {
  const errors = watchErrors(page)
  await page.goto('/blog', { waitUntil: 'networkidle' })
  await markServerMenu(page)
  await openMenu(page)
  await expectMenuOf(page, { search: true, active: ['/blog'] })
  await expect(menu(page).locator('[data-server-menu]')).toHaveCount(1)
  await menu(page).getByRole('button', { name: 'Fermer le menu' }).click()
  await expect(menu(page)).not.toHaveClass(/v-navigation-drawer--active/)
  expect(errors, 'page errors and hydration messages').toEqual([])
})

test('install offered before the first opening: the entry shows, the menu of the server HTML is hydrated', async ({
  page,
}) => {
  const errors = watchErrors(page)
  await page.goto('/blog', { waitUntil: 'networkidle' })
  await markServerMenu(page)
  // Chrome sends it by itself when the app can be installed.
  await page.evaluate(() =>
    window.dispatchEvent(new Event('beforeinstallprompt'))
  )
  await openMenu(page)
  await expect(
    menu(page).locator('[data-testid="mobile-install-cta"]')
  ).toBeVisible()
  await expectMenuOf(page, { search: true, active: ['/blog'] })
  await expect(menu(page).locator('[data-server-menu]')).toHaveCount(1)
  expect(errors, 'page errors and hydration messages').toEqual([])
})
