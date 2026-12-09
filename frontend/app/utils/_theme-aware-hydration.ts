import { hydrateOnVisible, type HydrationStrategy } from 'vue'

/**
 * Lazy hydration that follows the system theme switch (GOU-4088).
 *
 * Without a theme cookie the server renders light, and `plugins/vuetify-theme.ts` switches to the
 * system theme once the app is hydrated. A section hydrated later (`hydrateOnVisible`) keeps the
 * `v-theme--<light>` classes of the server HTML: Vue does not patch a class on a hydration
 * mismatch, so its Vuetify components stay light in a dark page. When a switch is pending, the
 * section hydrates with the app, before the switch, and then re-renders with the rest of the page.
 */
let themeSwitchPending = false

export const markThemeSwitchPending = () => {
  themeSwitchPending = true
}

export const hydrateOnVisibleUnlessThemeSwitch =
  (options?: IntersectionObserverInit): HydrationStrategy =>
  (hydrate, forEachElement) => {
    if (themeSwitchPending) {
      hydrate()
      return
    }
    return hydrateOnVisible(options)(hydrate, forEachElement)
  }
