import { expect, test, type Locator, type Page } from '@playwright/test'

/**
 * Assistant opened in a dialog, from a category page and from the header menu (GOU-5211): the products are taller than
 * the screen, so the dialog scrolls down to its last controls, and going back shows the title of the step without
 * moving the page behind. Only a browser shows it.
 */
const openFromCategory = async (page: Page) => {
  await page.goto('/televiseurs', { waitUntil: 'networkidle' })
  // Down the page, to see it move.
  await page.evaluate(() => window.scrollTo(0, 120))
  await page.getByRole('button', { name: 'Filtres', exact: true }).click()
  await page
    .locator('.v-navigation-drawer--active')
    .getByRole('button', { name: "Ouvrir l'assistant Nudger" })
    .click()
}

const openFromMenu = async (page: Page) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  await page
    .locator('#container-main-menu')
    .getByRole('menuitem', { name: 'Les produits' })
    .hover()
  await page.locator('.products-menu__nudge-button').click()
  await page
    .locator('.v-dialog')
    .getByRole('button', { name: 'Téléviseurs' })
    .click()
}

const goToProducts = async (page: Page) => {
  const dialog = page.locator('.v-dialog .nudge-wizard')
  const title = dialog.locator('h2').last()
  const next = dialog
    .locator('.nudge-wizard__footer')
    .getByRole('button', { name: 'Suivant' })
  await expect(next).toBeVisible()
  while ((await title.textContent())?.trim() !== 'Nos propositions') {
    await next.click()
    await page.waitForTimeout(700)
  }
  await expect(
    dialog.locator('.nudge-step-recos .category-product-card-col').first()
  ).toBeVisible()
  await page.waitForTimeout(700)
  return { dialog, title }
}

/** The whole element is on screen and nothing covers or cuts it. */
const isShown = (locator: Locator) =>
  locator.evaluate(element => {
    const { left, width, top, bottom } = element.getBoundingClientRect()
    return [top + 1, bottom - 1].every(y =>
      element.contains(document.elementFromPoint(left + width / 2, y))
    )
  })

/** With the wheel, as a visitor: Playwright also scrolls what a visitor cannot. */
const scrollToBottom = async (page: Page, dialog: Locator) => {
  const { width, height } = page.viewportSize()!
  await page.mouse.move(width / 2, height / 2)
  await page.mouse.wheel(0, 5000)
  await expect
    .poll(() => isShown(dialog.locator('.nudge-wizard__reco-count')))
    .toBe(true)
}

const pagePosition = (page: Page) =>
  page.evaluate(() => [
    window.scrollY,
    document.querySelector('main')!.getBoundingClientRect().top,
  ])

for (const { name, open, viewport } of [
  {
    name: 'a category page at 390 px',
    open: openFromCategory,
    viewport: { width: 390, height: 844 },
  },
  {
    name: 'the header menu on a low screen',
    open: openFromMenu,
    viewport: { width: 1280, height: 600 },
  },
]) {
  test(`from ${name}, the products scroll and "Précédent" shows the title`, async ({
    page,
  }) => {
    test.setTimeout(60000)
    await page.setViewportSize(viewport)
    await open(page)
    const { dialog, title } = await goToProducts(page)
    const before = await pagePosition(page)

    await scrollToBottom(page, dialog)
    const previous = dialog.getByRole('button', { name: 'Précédent' })
    expect(await isShown(previous)).toBe(true)
    for (const bubble of await dialog
      .locator('.nudge-wizard__progress-bubble')
      .all()) {
      expect(await isShown(bubble)).toBe(true)
    }
    expect(await isShown(title)).toBe(false)

    await previous.click()
    await expect(title).toHaveText('Neuf ou occasion ?')
    await expect.poll(() => isShown(title)).toBe(true)
    // Still there once the heights have settled.
    await page.waitForTimeout(700)
    expect(await isShown(title)).toBe(true)
    expect(await pagePosition(page)).toEqual(before)
  })
}
