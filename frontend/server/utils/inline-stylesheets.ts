/**
 * Stylesheets written into the page instead of linked (GOU-4330).
 *
 * Every linked sheet blocks the first paint until it is downloaded: on a blog article, the 4 KB gzip of
 * `styles-reading` cost ~0.6 s of render-blocking time, as much as a sheet ten times larger, because the
 * cost is mostly the request itself. The server writes such a small sheet into a `<style>` at the place of
 * its `<link>`, so the cascade and the `@layer` order stay the same. On the client, Vite still links the
 * file when it loads the page chunk, after the first paint, for the pages visited next.
 */

export const INLINE_STYLESHEET_ATTRIBUTE = 'data-inline-sheet'

type HtmlHead = { head: string[] }

const escapeRegExp = (value: string) =>
  value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/**
 * Replaces, in `html.head`, the `<link rel="stylesheet">` of each file of `sheets` (file name → CSS) with a
 * `<style>` holding its CSS. A sheet that could close the `<style>` element is left linked.
 */
export const inlineStylesheets = (
  html: HtmlHead,
  sheets: ReadonlyMap<string, string>
): void => {
  for (const [fileName, css] of sheets) {
    if (/<\/style/i.test(css)) {
      continue
    }

    const link = new RegExp(
      `<link rel="stylesheet" href="[^"]*/${escapeRegExp(fileName)}"[^>]*>`
    )
    const index = html.head.findIndex(part => link.test(part))

    if (index !== -1) {
      html.head[index] = html.head[index]!.replace(
        link,
        () =>
          `<style ${INLINE_STYLESHEET_ATTRIBUTE}="${fileName}">${css}</style>`
      )
    }
  }
}
