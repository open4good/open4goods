// @vitest-environment node
import { describe, expect, it, vi } from 'vitest'
import { evaluateChecks, type PageObservation } from './checks'
import { navigate, networkIdleNote, type NavigablePage } from './navigation'
import { renderMarkdown, urlPassed, type UrlReport } from './report'

const timeoutError = () =>
  Object.assign(new Error('Timeout 15000ms exceeded.'), {
    name: 'TimeoutError',
  })

const fakePage = (waitForLoadState: NavigablePage['waitForLoadState']) => ({
  goto: vi.fn(async () => ({ status: () => 200 })),
  waitForLoadState: vi.fn(waitForLoadState),
  waitForTimeout: vi.fn(async () => {}),
})

const ok: PageObservation = {
  status: 200,
  title: 'Guide TV',
  h1: 'Guide TV',
  scrollWidth: 390,
  innerWidth: 390,
  viewportWidth: 390,
  widestElement: null,
  widgets: [],
  errorPageDetected: false,
  pageErrors: [],
  consoleErrors: [],
}

describe('content review navigation', () => {
  it('navigates until load, then waits for networkidle and hydration', async () => {
    const page = fakePage(async () => {})
    expect(await navigate(page, 'https://nudger.fr/blog/x')).toEqual({
      status: 200,
      networkIdle: true,
    })
    expect(page.goto).toHaveBeenCalledWith('https://nudger.fr/blog/x', {
      waitUntil: 'load',
      timeout: 60_000,
    })
    expect(page.waitForLoadState).toHaveBeenCalledWith('networkidle', {
      timeout: 15_000,
    })
    expect(page.waitForTimeout).toHaveBeenCalledWith(1500)
  })

  it('does not fail the page when networkidle is never reached', async () => {
    const page = fakePage(async () => {
      throw timeoutError()
    })
    const nav = await navigate(page, 'https://nudger.fr/blog/x')
    expect(nav).toEqual({ status: 200, networkIdle: false })
    expect(page.waitForTimeout).toHaveBeenCalledWith(1500)

    const report: UrlReport = {
      url: 'https://nudger.fr/blog/x',
      slug: 'nudger-fr-blog-x',
      title: ok.title,
      h1: ok.h1,
      screenshots: [],
      checks: evaluateChecks({ ...ok, status: nav.status }),
      notes: [networkIdleNote('mobile')],
    }
    expect(urlPassed(report)).toBe(true)
    expect(renderMarkdown([report])).toContain(
      '- note: mobile: networkidle not reached within 15 s'
    )
  })

  it('propagates errors other than a networkidle timeout', async () => {
    const page = fakePage(async () => {
      throw new Error('Target page, context or browser has been closed')
    })
    await expect(navigate(page, 'https://nudger.fr/blog/x')).rejects.toThrow(
      'has been closed'
    )
  })
})
