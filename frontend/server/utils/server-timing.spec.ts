import type { H3Event } from 'h3'
import { describe, expect, it, vi } from 'vitest'

import { createServerTiming } from './server-timing'

const API_URL = 'http://front-api.internal:8082'
const event = { context: {} } as H3Event

/** Clock moved by hand, with `wait(ms)` resolved when it gets there. */
const createClock = () => {
  let time = 0
  const waiting: { at: number; resolve: () => void }[] = []
  return {
    now: () => time,
    wait: (ms: number) =>
      new Promise<void>(resolve => waiting.push({ at: time + ms, resolve })),
    async advance(ms: number) {
      for (let step = 0; step < ms; step++) {
        time++
        waiting.filter(({ at }) => at === time).forEach(w => w.resolve())
        await new Promise(resolve => setImmediate(resolve))
      }
    },
  }
}

const createTiming = () => {
  const clock = createClock()
  const timing = createServerTiming(API_URL, clock.now)
  /** A call answered after `ms`, with a body read in `bodyMs`. */
  const call = (
    ms: number,
    { bodyMs = 0, url = `${API_URL}/products/1`, header = '' } = {}
  ) =>
    timing.withFetchTiming(async () => {
      await clock.wait(ms)
      const response = new Response('{}', {
        headers: header ? { 'Server-Timing': header } : {},
      })
      response.json = async () => {
        if (bodyMs) {
          await clock.wait(bodyMs)
        }
        return {}
      }
      return response
    })(url)
  return { ...timing, clock, call }
}

describe('createServerTiming', () => {
  it('counts parallel calls once in the wait, and the read of their body', async () => {
    const { withRequestTiming, serverTimingHeader, clock, call } =
      createTiming()
    const render = withRequestTiming(async () => {
      await clock.wait(5)
      await Promise.all([
        call(10),
        call(20, { bodyMs: 10 }).then(r => r.json()),
      ])
      await clock.wait(15)
      return serverTimingHeader()
    })(event)
    await clock.advance(50)

    expect(await render).toBe(
      'render;dur=50.0, wait;dur=30.0, api;dur=40.0;desc="2 calls"'
    )
  })

  it('adds up the figures its routes give over HTTP, and keeps two renders apart', async () => {
    const { withRequestTiming, serverTimingHeader, clock, call } =
      createTiming()
    // The route of a page: 8 ms in front-api out of 10.
    const route = () =>
      call(10, {
        url: 'http://127.0.0.1:3000/api/products/1',
        header: 'render;dur=9.0, wait;dur=8.0, api;dur=8.0;desc="2 calls"',
      })
    const page = (routes: number) =>
      withRequestTiming(async () => {
        for (let index = 0; index < routes; index++) {
          await route()
        }
        return serverTimingHeader()
      })(event)
    const pages = Promise.all([page(1), page(3)])
    await clock.advance(30)

    expect(await pages).toEqual([
      'render;dur=10.0, wait;dur=10.0, api;dur=8.0;desc="2 calls"',
      'render;dur=30.0, wait;dur=30.0, api;dur=24.0;desc="6 calls"',
    ])
  })

  it('counts a call to another host in the wait only, whatever Server-Timing it sends', async () => {
    const { withRequestTiming, serverTimingHeader, clock, call } =
      createTiming()
    const render = withRequestTiming(async () => {
      await call(10, {
        url: 'https://example.org/',
        header: 'cfOrigin;dur=9, db;desc="secret"',
      })
      return serverTimingHeader()
    })(event)
    await clock.advance(10)

    expect(await render).toBe(
      'render;dur=10.0, wait;dur=10.0, api;dur=0.0;desc="0 calls"'
    )
  })

  it('counts a failed call and passes its error on', async () => {
    const { withRequestTiming, withFetchTiming, serverTimingHeader } =
      createTiming()
    const failing = withFetchTiming(async () => {
      throw new TypeError('fetch failed')
    })

    const header = await withRequestTiming(async () => {
      await expect(failing(`${API_URL}/`)).rejects.toThrow('fetch failed')
      return serverTimingHeader()
    })(event)

    expect(header).toContain('desc="1 calls"')
  })

  it('leaves the calls outside a request alone', async () => {
    const { withFetchTiming, serverTimingHeader } = createTiming()
    const response = new Response('{}')
    const base = vi.fn(async () => response)

    expect(await withFetchTiming(base)(`${API_URL}/`)).toBe(response)
    expect(serverTimingHeader()).toBeUndefined()
  })
})
