import { moveVuetifyThemeStylesheetToHead } from '../utils/vuetify-theme-stylesheet'

/**
 * Vuetify's theme sheet, pruned to the colour classes of the page and moved to `<head>` (GOU-4319). The client
 * writes the full sheet into the same element at hydration.
 */
export default defineNitroPlugin(nitroApp => {
  nitroApp.hooks.hook('render:html', html => {
    moveVuetifyThemeStylesheetToHead(html)
  })
})
