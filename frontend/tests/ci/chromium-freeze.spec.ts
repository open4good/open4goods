import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { FREEZE_ANNOTATION } from './chromium-freeze-reporter'
import { ChromiumFreezeError, replayOnFreeze } from './chromium-freeze'
import { runChecks, type Check, type Visit } from './page-matrix-checks'
import { scrollThrough } from './scroll-through'

/**
 * What the CI lets through (GOU-5582): the known freeze of Chromium is replayed once, any other failure stays red at
 * the first try. The page blocks on its first scroll, in a real browser, and goes through the real diagnosis.
 */
const PATH = '/chromium-freeze-test'

/** Main thread asleep in the browser, as in the freeze: no stack to read, no CPU. */
const WAIT = `
  window.scrollTo = () => {
    const request = new XMLHttpRequest()
    request.open('GET', '/never-answers', false)
    request.send()
  }`

const BLOCKS = {
  none: '',
  freeze: WAIT,
  // The scroll never ends, but the page still runs its scripts, almost without CPU.
  script: `
    window.setTimeout = () => 0
    setInterval(function runsForever() {}, 100)`,
  // Same renderer process, kept busy by a worker: CPU, and no stack on the main thread.
  busy: `${WAIT}
    new Worker(URL.createObjectURL(new Blob(['for (;;) {}'])))`,
}

const open = async (page: Page, block: keyof typeof BLOCKS) => {
  await page.route('**/never-answers', () => undefined)
  await page.route(`**${PATH}`, route =>
    route.fulfill({
      contentType: 'text/html',
      body: `<div class="v-application v-theme--dark-v1" style="height: 3000px"></div><script>${BLOCKS[block]}</script>`,
    })
  )
  await page.goto(PATH)
}

/** Runs a body that meets one block per try, and returns how it ended. */
const play = async (page: Page, blocks: Array<keyof typeof BLOCKS>) => {
  const contexts: BrowserContext[] = []
  const error = await replayOnFreeze(page, async fixtures => {
    const block = blocks[contexts.length]
    contexts.push(fixtures.context)
    await open(fixtures.page, block!)
    await scrollThrough(fixtures.page)
  }).then(
    () => null,
    (reason: Error) => reason
  )
  return { error, tries: contexts.length }
}

/** Freezes noted for the CI summary, taken out of it: these ones are simulated. */
const takeRecords = () =>
  test
    .info()
    .annotations.splice(0)
    .map(({ type, description }) => {
      expect(type).toBe(FREEZE_ANNOTATION)
      return JSON.parse(description!)
    })

test.describe.configure({ mode: 'parallel' })
test.use({
  viewport: { width: 390, height: 844 },
  hasTouch: true,
  serviceWorkers: 'block',
})

test('the known freeze is replayed once, on a new page with the same options', async ({
  page: firstPage,
}) => {
  const pages: Page[] = []
  await replayOnFreeze(firstPage, async ({ page, context }) => {
    pages.push(page)
    expect(await context.cookies()).toEqual([])
    await context.addCookies([
      {
        name: 'left-by-the-first-try',
        value: '1',
        url: test.info().project.use.baseURL!,
      },
    ])
    await open(page, pages.length === 1 ? 'freeze' : 'none')
    expect(
      await page.evaluate(async () => ({
        width: window.innerWidth,
        touch: navigator.maxTouchPoints > 0,
        // Playwright answers nothing to a blocked registration.
        worker: await navigator.serviceWorker.register('/sw.js'),
      }))
    ).toEqual({ width: 390, touch: true, worker: undefined })
    await scrollThrough(page)
  })

  expect(pages).toHaveLength(2)
  expect(pages[1]!.context()).not.toBe(pages[0]!.context())
  expect(pages.every(page => page.isClosed())).toBe(true)
  const records = takeRecords()
  expect(records).toEqual([
    { page: PATH, width: 390, theme: 'dark-v1', cpu: expect.any(Number) },
  ])
  expect(records[0].cpu).toBeLessThanOrEqual(0.1)
  // TEMPORARY (GOU-5582): leaves the simulated freeze in the CI summary, removed before the merge.
  test.info().annotations.push({
    type: FREEZE_ANNOTATION,
    description: JSON.stringify(records[0]),
  })
})

test('a second freeze fails', async ({ page }) => {
  const { error, tries } = await play(page, ['freeze', 'freeze', 'none'])
  expect(error).toBeInstanceOf(ChromiumFreezeError)
  expect(tries).toBe(2)
  expect(takeRecords()).toHaveLength(1)
})

test('a block with a JavaScript stack fails at once, even without CPU', async ({
  page,
}) => {
  const { error, tries } = await play(page, ['script', 'none'])
  expect(error).not.toBeInstanceOf(ChromiumFreezeError)
  expect(error?.message).toMatch(
    /JavaScript running in the page:\n.*runsForever/
  )
  expect(tries).toBe(1)
  expect(takeRecords()).toEqual([])
})

test('a busy processor without a stack fails at once', async ({ page }) => {
  const { error, tries } = await play(page, ['busy', 'none'])
  expect(error).not.toBeInstanceOf(ChromiumFreezeError)
  expect(error?.message).toContain('No JavaScript running')
  expect(tries).toBe(1)
  expect(takeRecords()).toEqual([])
})

test('a check of the page matrix that failed before the freeze stays red', async ({
  page: firstPage,
}) => {
  const played: string[] = []
  const check = (title: string, run: Check['run']): Check => ({
    title,
    run: async visit => {
      played.push(title)
      await run(visit)
    },
  })
  const error = await replayOnFreeze(firstPage, async ({ page }) => {
    await open(page, 'freeze')
    await runChecks(
      [
        check('failed', async () => expect('red').toBe('green')),
        check('frozen', visit => scrollThrough(visit.page)),
        check('after the freeze', async () => undefined),
      ],
      { page } as Visit
    )
  }).then(
    () => null,
    (reason: Error) => reason
  )
  expect(error?.message).toContain('[failed]')
  expect(error?.message).toContain('[frozen]')
  // One try, stopped at the freeze.
  expect(played).toEqual(['failed', 'frozen'])
  expect(takeRecords()).toEqual([])
})
