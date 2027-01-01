import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, useTemplateRef } from 'vue'
import { useHomeParallax } from './useHomeParallax'

// Layout of the page: the product of a section, 200 px high, 1 000 px from the top of the page.
const SECTION_TOP = 1000
const SCREEN = 800

let frames: Map<number, FrameRequestCallback>
let resizePage: () => void
let pageWatched: boolean
let media: {
  matches: boolean
  addEventListener: ReturnType<typeof vi.fn>
  removeEventListener: ReturnType<typeof vi.fn>
}
let sectionTop: number
let scrolled: number
let measures: number

const runFrames = () => {
  const pending = [...frames.values()]
  frames.clear()
  for (const callback of pending) callback(0)
}
const scrollTo = (y: number) => {
  scrolled = y
  window.dispatchEvent(new Event('scroll'))
  runFrames()
}

const mountPage = () => {
  const wrapper = mount(
    defineComponent({
      setup() {
        useHomeParallax(useTemplateRef<HTMLElement>('root'))
        return () =>
          h('div', { ref: 'root' }, [
            h('i', { id: 'banner', 'data-parallax-scroll': '-0.2' }),
            h('i', { id: 'section', 'data-parallax': '-0.1' }),
          ])
      },
    })
  )
  runFrames()
  return wrapper
}

const translateOf = (wrapper: ReturnType<typeof mountPage>, id: string) =>
  wrapper.find<HTMLElement>(id).element.style.translate

describe('useHomeParallax', () => {
  beforeEach(() => {
    frames = new Map()
    sectionTop = SECTION_TOP
    measures = 0
    pageWatched = false
    media = {
      matches: true,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }
    let lastFrame = 0
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) => {
      frames.set(++lastFrame, callback)
      return lastFrame
    })
    vi.stubGlobal('cancelAnimationFrame', (id: number) => frames.delete(id))
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: () => void) {
          resizePage = callback
        }
        // The browser calls back once on observe.
        observe() {
          pageWatched = true
          resizePage()
        }
        disconnect() {
          pageWatched = false
        }
      }
    )
    vi.spyOn(window, 'matchMedia').mockImplementation(
      () => media as unknown as MediaQueryList
    )
    scrolled = 0
    vi.spyOn(window, 'scrollY', 'get').mockImplementation(() => scrolled)
    vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(SCREEN)
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(
      function (this: HTMLElement) {
        measures++
        const moved = Number.parseFloat(this.style.translate.split(' ')[1]!)
        const top = sectionTop - window.scrollY + (moved || 0)
        return { top, height: 200 } as DOMRect
      }
    )
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('moves each element at its speed, from the top of the page or the middle of the screen', () => {
    const wrapper = mountPage()
    expect(translateOf(wrapper, '#banner')).toBe('')

    scrollTo(100)
    expect(translateOf(wrapper, '#banner')).toBe('0 -20px')
    // Its middle is 1 100 px down the page, that of the screen 500 px.
    expect(translateOf(wrapper, '#section')).toBe('0 -60px')

    scrollTo(700)
    expect(translateOf(wrapper, '#section')).toBe('0 0px')
    wrapper.unmount()
  })

  it('measures the layout once, then again when the page changes height, its own movement aside', () => {
    const wrapper = mountPage()
    const first = measures
    scrollTo(100)
    scrollTo(200)
    expect(measures).toBe(first)

    // A section above loads late: everything below goes down by 300 px.
    sectionTop += 300
    resizePage()
    runFrames()
    expect(measures).toBe(2 * first)
    // 1 400 px down the page, screen at 600 px.
    expect(translateOf(wrapper, '#section')).toBe('0 -80px')

    window.dispatchEvent(new Event('resize'))
    runFrames()
    expect(translateOf(wrapper, '#section')).toBe('0 -80px')
    wrapper.unmount()
  })

  it('stays still with reduced motion or below 960 px, and stops when that changes', () => {
    media.matches = false
    const wrapper = mountPage()
    expect(window.matchMedia).toHaveBeenCalledWith(
      '(min-width: 960px) and (prefers-reduced-motion: no-preference)'
    )
    scrollTo(100)
    expect(measures).toBe(0)
    expect(translateOf(wrapper, '#banner')).toBe('')

    const change = media.addEventListener.mock.calls[0]![1] as () => void
    media.matches = true
    change()
    runFrames()
    expect(translateOf(wrapper, '#banner')).toBe('0 -20px')

    media.matches = false
    change()
    expect(translateOf(wrapper, '#banner')).toBe('')
    expect(translateOf(wrapper, '#section')).toBe('')
    wrapper.unmount()
  })

  it('leaves nothing behind once unmounted', () => {
    const wrapper = mountPage()
    window.dispatchEvent(new Event('scroll'))
    expect(frames.size).toBe(1)

    wrapper.unmount()
    expect(frames.size).toBe(0)
    expect(pageWatched).toBe(false)
    expect(media.removeEventListener).toHaveBeenCalledTimes(1)
    window.dispatchEvent(new Event('scroll'))
    window.dispatchEvent(new Event('resize'))
    expect(frames.size).toBe(0)
  })
})
