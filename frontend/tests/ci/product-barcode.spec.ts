import {
  BinaryBitmap,
  HybridBinarizer,
  MultiFormatReader,
  RGBLuminanceSource,
} from '@zxing/library'
import { expect, test } from '@playwright/test'
import sharp from 'sharp'
import { replayOnFreeze } from './chromium-freeze'

/**
 * The barcode of the product page is an SVG of our own server HTML (GOU-5636), no longer an image of a third-party
 * service. ZXing reads the screenshot of what the visitor sees, in both themes, on a phone and on a desktop.
 */
const GTIN = '8718863041000'
const PRODUCT_PATH = `/televiseurs/${GTIN}-television-philips-40pfs600912-2024`
const SCREENS = [
  { width: 390, height: 844, deviceScaleFactor: 3 },
  { width: 1440, height: 900, deviceScaleFactor: 1 },
]

/**
 * The screenshot is rounded out to whole CSS pixels and keeps a fringe of the page. It is cut off: the JavaScript port
 * of ZXing misses any EAN with something dark on its left, whatever the margin (ZXing C++ reads it).
 */
const read = async (screenshot: Buffer, fringe: number) => {
  const { width, height } = await sharp(screenshot).metadata()
  const { data, info } = await sharp(screenshot)
    .extract({
      left: fringe,
      top: fringe,
      width: width - 2 * fringe,
      height: height - 2 * fringe,
    })
    .flatten()
    .greyscale()
    .raw()
    .toBuffer({ resolveWithObject: true })
  const grey = Uint8ClampedArray.from(
    { length: info.width * info.height },
    (_, index) => data[index * info.channels]!
  )
  return new MultiFormatReader()
    .decode(
      new BinaryBitmap(
        new HybridBinarizer(
          new RGBLuminanceSource(grey, info.width, info.height)
        )
      )
    )
    .getText()
}

for (const { deviceScaleFactor, ...viewport } of SCREENS) {
  test.describe(`${viewport.width} px`, () => {
    test.use({ viewport, deviceScaleFactor })

    for (const theme of ['light', 'dark'] as const) {
      test(`a reader decodes the barcode of the product page (${theme})`, async ({
        page: firstPage,
      }) => {
        await replayOnFreeze(firstPage, async ({ page, context }) => {
          await context.addCookies([
            {
              name: 'open4goods-preferred-theme',
              value: theme,
              url: test.info().project.use.baseURL!,
            },
          ])
          await page.emulateMedia({ colorScheme: theme })
          const response = await page.goto(PRODUCT_PATH, {
            waitUntil: 'networkidle',
          })
          const html = await response!.text()
          expect(html).not.toContain('metafloor')
          // Size known before any CSS: no layout shift.
          expect(html).toMatch(
            /<svg[^>]*viewBox="0 0 113 40"[^>]*width="226"[^>]*height="80"/
          )

          const barcode = page.getByRole('img', { name: GTIN, exact: true })
          await barcode.scrollIntoViewIfNeeded()
          const box = (await barcode.boundingBox())!
          expect(box.width / box.height).toBeCloseTo(113 / 40, 1)
          expect(
            await read(await barcode.screenshot(), 2 * deviceScaleFactor)
          ).toBe(GTIN)
          await expect(
            page.locator('.product-attributes__gtin-value')
          ).toHaveText(GTIN)
        })
      })
    }
  })
}
