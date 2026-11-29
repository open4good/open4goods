/** Page navigation for the content review (no Playwright import: unit-tested with a fake page). */

/** Subset of Playwright's Page used by navigate(). */
export interface NavigablePage {
  goto(
    url: string,
    options: { waitUntil: 'load'; timeout: number }
  ): Promise<{ status(): number } | null>
  waitForLoadState(
    state: 'networkidle',
    options: { timeout: number }
  ): Promise<void>
  waitForTimeout(timeout: number): Promise<void>
}

export interface NavigationTimeouts {
  /** page.goto until `load`. */
  load: number
  /** Extra wait for `networkidle`; not reaching it is not a failure. */
  networkIdle: number
  /** Hydration settle time (late 404 swaps happen after networkidle). */
  hydration: number
}

export const DEFAULT_TIMEOUTS: NavigationTimeouts = {
  load: 60_000,
  networkIdle: 15_000,
  hydration: 1500,
}

export interface NavigationResult {
  status: number | null
  /** False when networkidle was not reached within the bounded wait (fell back to load). */
  networkIdle: boolean
}

/**
 * Navigates until `load`, then waits for `networkidle` for a bounded time without failing
 * (analytics or long polling can keep the network busy), then lets hydration settle.
 */
export const navigate = async (
  page: NavigablePage,
  url: string,
  timeouts: NavigationTimeouts = DEFAULT_TIMEOUTS
): Promise<NavigationResult> => {
  const response = await page.goto(url, {
    waitUntil: 'load',
    timeout: timeouts.load,
  })
  let networkIdle = true
  try {
    await page.waitForLoadState('networkidle', {
      timeout: timeouts.networkIdle,
    })
  } catch (e) {
    if ((e as Error).name !== 'TimeoutError') throw e
    networkIdle = false
  }
  await page.waitForTimeout(timeouts.hydration)
  return { status: response?.status() ?? null, networkIdle }
}

/** Informative report note when the navigation fell back to `load`. */
export const networkIdleNote = (
  context: string,
  timeouts: NavigationTimeouts = DEFAULT_TIMEOUTS
): string =>
  `${context}: networkidle not reached within ${timeouts.networkIdle / 1000} s, checks run after load (informative)`
