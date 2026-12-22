import type { CDPSession, Page } from '@playwright/test'

/** A healthy scroll takes 2 to 5 s in CI; the test itself stops at 30 s. */
const FREEZE_AFTER_MS = 10_000
const CPU_SAMPLE_MS = 2_000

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

const describeFreeze = async (page: Page, debug: CDPSession) => {
  const before = await rendererCpu(page)
  await wait(CPU_SAMPLE_MS)
  const cpu = (await rendererCpu(page)) - before
  const stack = await runningStack(debug)
  return [
    `The page stopped answering while scrolling (${FREEZE_AFTER_MS / 1000} s, GOU-4835).`,
    `Renderer CPU: ${cpu.toFixed(2)} s over ${CPU_SAMPLE_MS / 1000} s.`,
    stack
      ? `JavaScript running in the page:\n${stack}`
      : 'No JavaScript running: the browser itself is waiting (frontend/AGENTS.md, "Browser check").',
  ].join('\n')
}

/**
 * Scrolls the whole page, so that lazy sections and reveal animations render, then back to the top. A page that
 * freezes fails with what it was doing (JavaScript stack, CPU) instead of a bare test timeout.
 */
export const scrollThrough = async (page: Page) => {
  const debug = await page.context().newCDPSession(page)
  // Enabled first: a page stuck in a loop only answers `Debugger.pause`.
  await debug.send('Debugger.enable')
  const scrolled = page.evaluate(async () => {
    for (let y = 0; y < document.documentElement.scrollHeight; y += 600) {
      window.scrollTo(0, y)
      await new Promise(done => setTimeout(done, 80))
    }
    window.scrollTo(0, 0)
    return true
  })
  // Rejects later, when the test closes the frozen page.
  scrolled.catch(() => undefined)
  if (!(await Promise.race([scrolled, wait(FREEZE_AFTER_MS)]))) {
    throw new Error(await describeFreeze(page, debug))
  }
  await debug.detach()
}
