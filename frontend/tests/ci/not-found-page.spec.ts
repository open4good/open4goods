import { expect, test } from '@playwright/test'

/**
 * An unknown URL answers 404 with a useful French page (GOU-3463): the audit saw the default
 * "Server Error" text instead. The page offers a search and links to the categories.
 */
test('an unknown URL renders the French 404 page with search and categories', async ({
  page,
}) => {
  const response = await page.goto('/cette-page-nexiste-pas-gou3463')
  expect(response?.status()).toBe(404)

  // The error still carries `statusMessage: "Server Error"` in the payload: it must not show.
  await expect(page.locator('#__nuxt')).not.toContainText('Server Error')
  await expect(page.locator('#__nuxt')).toContainText(
    'Erreur 404 - la ressource demandée est introuvable.'
  )
  await expect(page.locator('h1')).toHaveText('Nous ne trouvons pas cette page')
  await expect(page.getByTestId('error-page-search')).toHaveAttribute(
    'action',
    '/rechercher'
  )
  const categoryLinks = page.getByTestId('error-page-categories').locator('a')
  expect(await categoryLinks.count()).toBeGreaterThan(0)
  await expect(categoryLinks.first()).toHaveAttribute('href', /^\/[a-z-]+$/)
})
