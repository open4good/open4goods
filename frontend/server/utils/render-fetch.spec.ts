import type { H3Event } from 'h3'
import { describe, expect, it, vi } from 'vitest'

import {
  RENDER_FETCH_CONTEXT_KEY,
  type RenderFetchSlot,
} from '~~/shared/utils/render-fetch'

import { createRenderFetch } from './render-fetch'

type Fetch = typeof globalThis.$fetch

const fetchAnswering = (name: string) =>
  Object.assign(
    vi.fn(async () => name),
    {
      raw: vi.fn(async () => `${name} raw`),
      native: vi.fn(),
      create: vi.fn(),
    }
  ) as unknown as Fetch

const createEvent = () => ({ context: {} }) as H3Event

/** What `app/plugins/csrf-fetch.ts` does at the start of a page render. */
const startRender = (event: H3Event, client: Fetch) => {
  const slot = event.context[RENDER_FETCH_CONTEXT_KEY] as RenderFetchSlot
  slot.client = client
}

describe('createRenderFetch', () => {
  it('keeps the client of each render when two of them cross', async () => {
    const { renderFetch, withRenderSlot } = createRenderFetch(
      fetchAnswering('nitro')
    )
    let secondStarted = () => {}
    const second = new Promise<void>(resolve => (secondStarted = resolve))
    let firstDone = () => {}
    const first = new Promise<void>(resolve => (firstDone = resolve))

    const [firstAnswers, secondAnswer] = await Promise.all([
      withRenderSlot(async event => {
        startRender(event, fetchAnswering('first'))
        await second
        const answers = [
          await renderFetch('/api/a'),
          await renderFetch.raw('/api/a'),
        ]
        firstDone()
        return answers
      })(createEvent()),
      withRenderSlot(async event => {
        startRender(event, fetchAnswering('second'))
        secondStarted()
        await first
        return renderFetch('/api/b')
      })(createEvent()),
    ])

    expect(firstAnswers).toEqual(['first', 'first raw'])
    expect(secondAnswer).toBe('second')
  })

  it('uses the client of Nitro outside a page render', async () => {
    const { renderFetch, withRenderSlot } = createRenderFetch(
      fetchAnswering('nitro')
    )
    // A server route called in process by a page: its own request, no render.
    const route = withRenderSlot(() => renderFetch('/api/route'))
    const page = withRenderSlot(async event => {
      startRender(event, fetchAnswering('page'))
      return [await route(createEvent()), await renderFetch('/api/page')]
    })

    expect(await renderFetch('/api/plugin')).toBe('nitro')
    expect(await page(createEvent())).toEqual(['nitro', 'page'])
  })

  it('releases the client at the end of the request, failed or not', async () => {
    const { withRenderSlot } = createRenderFetch(fetchAnswering('nitro'))
    const event = createEvent()

    await expect(
      withRenderSlot(async current => {
        startRender(current, fetchAnswering('page'))
        throw new Error('render failed')
      })(event)
    ).rejects.toThrow('render failed')

    expect(event.context[RENDER_FETCH_CONTEXT_KEY]).toEqual({
      client: undefined,
    })
  })
})
