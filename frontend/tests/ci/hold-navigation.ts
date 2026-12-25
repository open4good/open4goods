import type { Page } from '@playwright/test'
import type { Router } from 'vue-router'

type HeldWindow = Window & {
  useNuxtApp: () => { $router: Router }
  __releaseNavigation: () => void
}

/**
 * Holds the navigations of the hydrated page before they change the address, as a busy browser does (GOU-5164).
 * Returns the function that lets them go, then waits until the last one is over.
 */
export const holdNavigation = async (page: Page) => {
  await page.evaluate(() => {
    const held = window as unknown as HeldWindow
    const released = new Promise<void>(resolve => {
      held.__releaseNavigation = resolve
    })
    held.useNuxtApp().$router.beforeEach(() => released)
  })

  return () =>
    page.evaluate(async () => {
      const held = window as unknown as HeldWindow
      held.__releaseNavigation()
      // The guards are promises only: the address is written well before.
      await new Promise(resolve => setTimeout(resolve, 500))
    })
}
