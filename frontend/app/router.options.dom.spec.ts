import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { START_LOCATION, type RouteLocationNormalized } from 'vue-router'

import { KEEP_SCROLL_STATE, SECTION_SCROLL_OFFSET_PX } from '~/constants/scroll'

import routerOptions from './router.options'

const { nuxtAppStub } = vi.hoisted(() => {
  const hooks = new Map<string, () => void>()

  return {
    nuxtAppStub: {
      isHydrating: false,
      hooks: {
        hookOnce: vi.fn((name: string, callback: () => void) => {
          hooks.set(name, callback)
        }),
      },
      callHook: (name: string) => {
        const callback = hooks.get(name)
        hooks.delete(name)
        callback?.()
      },
      reset: () => hooks.clear(),
    },
  }
})

mockNuxtImport('useNuxtApp', () => () => nuxtAppStub)

const route = (path: string, hash = '', query: { page?: string } = {}) =>
  ({
    path,
    hash,
    query,
    fullPath: `${path}${hash}`,
  }) as RouteLocationNormalized

const guide = '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes'

const scroll = (
  to: RouteLocationNormalized,
  from: RouteLocationNormalized,
  savedPosition: { left: number; top: number } | null = null
) => routerOptions.scrollBehavior!(to, from, savedPosition)

describe('router scrollBehavior', () => {
  beforeEach(() => {
    vi.stubGlobal('requestAnimationFrame', (callback: () => void) => {
      callback()
      return 0
    })
    nuxtAppStub.isHydrating = false
    nuxtAppStub.hooks.hookOnce.mockClear()
    nuxtAppStub.reset()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    window.history.replaceState(null, '')
  })

  it('keeps a section title below the fixed bar on a same-page anchor link', () => {
    expect(scroll(route(guide, '#faq'), route(guide))).toEqual({
      el: '#faq',
      top: SECTION_SCROLL_OFFSET_PX,
    })
    expect(nuxtAppStub.hooks.hookOnce).not.toHaveBeenCalled()
  })

  it('waits for hydration before scrolling to the anchor of a direct load', async () => {
    nuxtAppStub.isHydrating = true

    const result = scroll(route(guide, '#faq'), START_LOCATION)

    expect(result).toBeInstanceOf(Promise)
    expect(nuxtAppStub.hooks.hookOnce).toHaveBeenCalledWith(
      'app:suspense:resolve',
      expect.any(Function)
    )

    nuxtAppStub.callHook('app:suspense:resolve')

    await expect(result).resolves.toEqual({
      el: '#faq',
      top: SECTION_SCROLL_OFFSET_PX,
    })
  })

  it('waits for the new page before scrolling to an anchor on another page', async () => {
    const result = scroll(route(guide, '#faq'), route('/frigos'))

    expect(nuxtAppStub.hooks.hookOnce).toHaveBeenCalledWith(
      'page:loading:end',
      expect.any(Function)
    )

    nuxtAppStub.callHook('page:loading:end')

    await expect(result).resolves.toEqual({
      el: '#faq',
      top: SECTION_SCROLL_OFFSET_PX,
    })
  })

  it('restores the saved position first on back navigation', () => {
    const savedPosition = { left: 0, top: 4908 }

    expect(scroll(route(guide, '#faq'), route('/frigos'), savedPosition)).toBe(
      savedPosition
    )
  })

  it('does not scroll on a category state hash', () => {
    expect(scroll(route('/frigos', '#state-abc'), route('/frigos'))).toBe(false)
  })

  it('opens a filtered link to another page at the top', () => {
    expect(scroll(route('/frigos', '#state-abc'), route(guide))).toEqual({
      left: 0,
      top: 0,
    })
  })

  it('does not scroll on the direct load of a filtered page', () => {
    expect(scroll(route('/frigos', '#state-abc'), START_LOCATION)).toBe(false)
  })

  it('restores the saved position when going back to a filtered page', () => {
    const savedPosition = { left: 0, top: 2051 }

    expect(
      scroll(route('/frigos', '#state-abc'), route(guide), savedPosition)
    ).toBe(savedPosition)
  })

  it('goes back to the top on a pagination link that keeps the filters', () => {
    expect(
      scroll(
        route('/frigos', '#state-abc', { page: '2' }),
        route('/frigos', '#state-abc')
      )
    ).toEqual({ left: 0, top: 0 })
  })

  it('stays in place when the page itself writes its state, on that page only', () => {
    window.history.replaceState({ [KEEP_SCROLL_STATE]: true }, '')

    // The last filter is removed, from page 3.
    const filtered = route('/frigos', '#state-abc', { page: '3' })
    expect(scroll(route('/frigos'), filtered)).toBe(false)
    expect(scroll(route(guide), filtered)).toEqual({ left: 0, top: 0 })
  })

  it('scrolls to the top of a page without hash', () => {
    expect(scroll(route('/frigos'), route(guide))).toEqual({
      left: 0,
      top: 0,
    })
  })
})
