import { test, type CDPSession, type Page } from '@playwright/test'
import { ChromiumFreezeError } from './chromium-freeze'

/** A healthy scroll takes 2 to 5 s in CI; the test itself stops at 30 s. */
const FREEZE_AFTER_MS = 10_000
const CPU_SAMPLE_MS = 2_000
/** Known freeze: 0.01 to 0.02 s of CPU over the sample in the cases noted on GOU-4835. */
const KNOWN_FREEZE_MAX_CPU_S = 0.1
/** CPU sample, wait for a JavaScript stack, and some margin. */
const DIAGNOSIS_MS = 10_000

const wait = (ms: number) => new Promise<void>(done => setTimeout(done, ms))

/** CPU time of the renderer processes, in seconds. The browser process answers even when the page is frozen. */
const rendererCpu = async (page: Page) => {
  const session = await page.context().browser()!.newBrowserCDPSession()
  const { processInfo } = await session.send('SystemInfo.getProcessInfo')
  await session.detach()
  return processInfo
    .filter(({ type }) => type === 'renderer')
    .reduce((sum, { cpuTime }) => sum + cpuTime, 0)
}

/** JavaScript stack running in the page, or `null` when the main thread runs no JavaScript. */
const runningStack = async (debug: CDPSession) => {
  const paused = new Promise<string>(done =>
    debug.once('Debugger.paused', ({ callFrames }) =>
      done(
        callFrames
          .map(
            ({ functionName, url, location }) =>
              `    at ${functionName || '(anonymous)'} (${url}:${location.lineNumber + 1}:${(location.columnNumber ?? 0) + 1})`
          )
          .join('\n')
      )
    )
  )
  // Never answered by a page frozen outside JavaScript: do not wait for it.
  debug.send('Debugger.pause').catch(() => undefined)
  return Promise.race([paused, wait(3_000).then(() => null)])
}

/** `theme` is unknown when the page stopped answering before its first scroll: that is not the known freeze. */
const describeFreeze = async (
  page: Page,
  debug: CDPSession,
  theme: string | undefined
) => {
  const before = await rendererCpu(page)
  await wait(CPU_SAMPLE_MS)
  const cpu = (await rendererCpu(page)) - before
  const stack = await runningStack(debug)
  const message = [
    `The page stopped answering while scrolling (${FREEZE_AFTER_MS / 1000} s, GOU-4835).`,
    `Renderer CPU: ${cpu.toFixed(2)} s over ${CPU_SAMPLE_MS / 1000} s.`,
    stack
      ? `JavaScript running in the page:\n${stack}`
      : 'No JavaScript running: the browser itself is waiting (frontend/AGENTS.md, "Browser check").',
  ].join('\n')
  // `cpu` is negative when a renderer went away during the sample.
  const isKnown =
    stack === null &&
    theme !== undefined &&
    cpu >= 0 &&
    cpu <= KNOWN_FREEZE_MAX_CPU_S
  if (!isKnown) return new Error(message)
  const { pathname, search } = new URL(page.url())
  return new ChromiumFreezeError(message, {
    page: pathname + search,
    width: page.viewportSize()?.width,
    theme,
    cpu,
  })
}

/**
 * Scrolls the whole page, so that lazy sections and reveal animations render, then back to the top. A page that
 * freezes fails with what it was doing (JavaScript stack, CPU) instead of a bare test timeout. The known freeze of
 * Chromium, without stack nor CPU, is a `ChromiumFreezeError`: call this inside `replayOnFreeze`.
 */
export const scrollThrough = async (page: Page) => {
  const debug = await page.context().newCDPSession(page)
  // Enabled first: a page stuck in a loop only answers `Debugger.pause`.
  await debug.send('Debugger.enable')
  let theme: string | undefined
  const scroll = async () => {
    // Read before: a frozen page can no longer say which theme it shows.
    theme = await page.evaluate(
      () =>
        document
          .querySelector('.v-application')
          ?.className.match(/v-theme--([\w-]+)/)?.[1] ?? 'unknown'
    )
    return page.evaluate(async () => {
      for (let y = 0; y < document.documentElement.scrollHeight; y += 600) {
        window.scrollTo(0, y)
        await new Promise(done => setTimeout(done, 80))
      }
      window.scrollTo(0, 0)
      return true
    })
  }
  const scrolled = scroll()
  // Rejects later, when the test closes the frozen page.
  scrolled.catch(() => undefined)
  if (!(await Promise.race([scrolled, wait(FREEZE_AFTER_MS)]))) {
    // Late in a long test, the diagnosis would not fit in the timeout. A page that answers keeps its timeout.
    test.setTimeout(test.info().timeout + DIAGNOSIS_MS)
    throw await describeFreeze(page, debug, theme)
  }
  await debug.detach()
}
