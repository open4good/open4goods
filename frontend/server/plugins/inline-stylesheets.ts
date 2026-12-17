import { inlineStylesheets } from '../utils/inline-stylesheets'

// The prerenderer mounts the whole client directory, whatever the pattern: keep the reading sheet only.
const INLINE_SHEET = /^styles-reading\.[\w-]+\.css$/

let sheets: Promise<Map<string, string>> | undefined

const loadSheets = async (): Promise<Map<string, string>> => {
  const storage = useStorage('assets:inline-stylesheets')
  const keys = (await storage.getKeys()).filter(key => INLINE_SHEET.test(key))
  const entries = await Promise.all(
    keys.map(
      async key => [key, String((await storage.getItem(key)) ?? '')] as const
    )
  )

  return new Map(entries.filter(([, css]) => css.length > 0))
}

/**
 * Writes the reading sheet into the pages that link it, instead of linking it (GOU-4330). The sheet is
 * bundled with the server (`inline-stylesheets` server assets, `nuxt.config.ts`); in development it is not
 * built and the pages keep their links.
 */
export default defineNitroPlugin(nitroApp => {
  nitroApp.hooks.hook('render:html', async html => {
    sheets ??= loadSheets()
    inlineStylesheets(html, await sheets)
  })
})
