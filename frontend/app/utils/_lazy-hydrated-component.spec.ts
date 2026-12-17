import { nextTick, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import type { HydrationStrategy } from 'vue'
import { hydrateOnFirst, hydrateWhen } from './_lazy-hydrated-component'

const forEachElement = () => {}

/** A strategy that hydrates when `fire` is called, with a spy on its teardown. */
const manualStrategy = () => {
  let fire = () => {}
  const teardown = vi.fn()
  const strategy: HydrationStrategy = hydrate => {
    fire = hydrate
    return teardown
  }
  return { strategy, teardown, fire: () => fire() }
}

describe('hydrateWhen', () => {
  it('hydrates at once when the condition already holds', () => {
    const hydrate = vi.fn()
    expect(hydrateWhen(() => true)(hydrate, forEachElement)).toBeUndefined()
    expect(hydrate).toHaveBeenCalledTimes(1)
  })

  it('hydrates once when the condition starts to hold', async () => {
    const holds = ref(false)
    const hydrate = vi.fn()
    hydrateWhen(() => holds.value)(hydrate, forEachElement)
    await nextTick()
    expect(hydrate).not.toHaveBeenCalled()
    holds.value = true
    await nextTick()
    holds.value = false
    await nextTick()
    holds.value = true
    await nextTick()
    expect(hydrate).toHaveBeenCalledTimes(1)
  })
})

describe('hydrateOnFirst', () => {
  it('hydrates once, at the first strategy that fires, and tears the others down', () => {
    const first = manualStrategy()
    const second = manualStrategy()
    const hydrate = vi.fn()
    hydrateOnFirst(first.strategy, second.strategy)(hydrate, forEachElement)
    second.fire()
    first.fire()
    expect(hydrate).toHaveBeenCalledTimes(1)
    expect(first.teardown).toHaveBeenCalledTimes(1)
    expect(second.teardown).toHaveBeenCalledTimes(1)
  })

  it('does not set up the next strategies when one hydrates at once', () => {
    const later = vi.fn<HydrationStrategy>()
    const hydrate = vi.fn()
    const teardown = hydrateOnFirst(hydrate => hydrate(), later)(
      hydrate,
      forEachElement
    )
    expect(hydrate).toHaveBeenCalledTimes(1)
    expect(later).not.toHaveBeenCalled()
    teardown?.()
  })

  it('tears every strategy down when the component unmounts first', () => {
    const first = manualStrategy()
    const second = manualStrategy()
    const hydrate = vi.fn()
    hydrateOnFirst(first.strategy, second.strategy)(hydrate, forEachElement)?.()
    expect(first.teardown).toHaveBeenCalledTimes(1)
    expect(second.teardown).toHaveBeenCalledTimes(1)
    expect(hydrate).not.toHaveBeenCalled()
  })
})
