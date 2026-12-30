import { test, type BrowserContext, type Page } from '@playwright/test'
import {
  FREEZE_ANNOTATION,
  type FreezeRecord,
} from './chromium-freeze-reporter'

/**
 * Known freeze of Chromium (GOU-4835): the page waits inside `window.scrollTo`, without JavaScript nor CPU. Thrown by
 * `scrollThrough` only, and the only error that `replayOnFreeze` replays.
 */
export class ChromiumFreezeError extends Error {
  override name = 'ChromiumFreezeError'

  constructor(
    message: string,
    readonly record: FreezeRecord
  ) {
    super(message)
  }
}

/**
 * Runs the body of a test that scrolls. On the known freeze, and on nothing else, closes the frozen page and runs the
 * whole body once more in a new context with the same options (`test.use`): the body sets its cookies, theme and width
 * itself, on the page it receives. A second freeze fails the test. Each replay is listed in the CI summary.
 */
export const replayOnFreeze = async (
  page: Page,
  body: (fixtures: { page: Page; context: BrowserContext }) => Promise<void>
) => {
  const info = test.info()
  const { timeout } = info
  const startedAt = Date.now()
  // The time spent so far is given back: the replay has the full timeout of the test, and a test without freeze keeps its own.
  const restartTimeout = () => info.setTimeout(timeout + Date.now() - startedAt)

  const frozen = page.context()
  try {
    return await body({ page, context: frozen })
  } catch (error) {
    if (!(error instanceof ChromiumFreezeError)) throw error
    info.annotations.push({
      type: FREEZE_ANNOTATION,
      description: JSON.stringify(error.record),
    })
  }

  restartTimeout()
  await frozen.close()
  // Playwright gives the options of the test (viewport, isMobile, serviceWorkers, baseURL...) to any new context.
  const context = await frozen.browser()!.newContext()
  try {
    restartTimeout()
    await body({ page: await context.newPage(), context })
  } finally {
    await context.close()
  }
}
