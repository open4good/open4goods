import { expect, test, type Page } from '@playwright/test'

/**
 * One reading sheet for the blog and the guides (`.docs-prose`, app/assets/sass/components/_docs.sass,
 * GOU-3267): same text and titles on both, rounded images in the text, and product cards of a widget
 * left to their own sizes (the former article rule gave them a 24 px margin and stretched them).
 */
const ARTICLE_PATH = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const ARTICLE_WITH_IMAGE_PATH = '/blog/impact-ecologique-des-televiseurs'
const GUIDE_PATH = '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'

/**
 * An H2 of the text. A widget title keeps its own style: the TV size calculator opens the article with an
 * H2 (GOU-4617). Its id comes from Vue useId() (`…-v-0-1-4`), as in blog-mdc-render.spec.ts.
 */
const PROSE_H2 = '.docs-prose h2[id]:not([id*="-v-"])'

const TEXT_PROPERTIES = ['fontSize', 'lineHeight', 'color'] as const
const TITLE_PROPERTIES = [
  'fontSize',
  'fontWeight',
  'lineHeight',
  'marginTop',
  'scrollMarginTop',
] as const

const readStyles = async (
  page: Page,
  selector: string,
  properties: readonly string[]
) =>
  page
    .locator(selector)
    .first()
    .evaluate((element, names) => {
      const style = getComputedStyle(element)
      return Object.fromEntries(
        names.map(name => [
          name,
          style.getPropertyValue(
            name.replace(/[A-Z]/g, c => `-${c.toLowerCase()}`)
          ),
        ])
      )
    }, properties)

const proseStyles = async (page: Page, path: string) => {
  await page.goto(path)
  return {
    text: await readStyles(page, '.docs-prose p', TEXT_PROPERTIES),
    title: await readStyles(page, PROSE_H2, TITLE_PROPERTIES),
  }
}

test('the blog and the guides share the prose styles', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 })
  const article = await proseStyles(page, ARTICLE_PATH)
  const guide = await proseStyles(page, GUIDE_PATH)

  expect(article.title.scrollMarginTop).toBe('96px')
  expect(guide).toEqual(article)
})

test('an image of the text is rounded, a product card image keeps its own box', async ({
  page,
}) => {
  await page.goto(ARTICLE_WITH_IMAGE_PATH)
  const image = page.locator('.docs-prose .content-prose-img__img').first()
  await expect(image).toHaveCSS('border-top-left-radius', '12px')
  await expect(image).toHaveCSS('margin-top', '24px')

  await page.goto(ARTICLE_PATH)
  // Image of a list card B (GOU-4362), the widget card since then: its 96 x 96 box, without the prose margin.
  const cardImage = page
    .locator('.docs-prose .list-product-card__image img')
    .first()
  await cardImage.scrollIntoViewIfNeeded()
  await expect(cardImage).toHaveCSS('margin-top', '0px')
})
