import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, h, nextTick, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'

import SectionReveal from './SectionReveal.vue'

const motion = vi.hoisted(() => ({ preference: 'reduce' }))

vi.mock('@vueuse/core', () => ({
  usePreferredReducedMotion: () => ref(motion.preference),
}))

type ObserverCallback = (
  entries: Array<Pick<IntersectionObserverEntry, 'isIntersecting'>>,
  observer: IntersectionObserver
) => void

// The compiled component uses Vuetify's own v-intersect directive, which
// drives a real IntersectionObserver: fake that instead of the directive.
const observerCallbacks: ObserverCallback[] = []

class FakeIntersectionObserver {
  constructor(callback: ObserverCallback) {
    observerCallbacks.push(callback)
  }

  observe = vi.fn()
  unobserve = vi.fn()
  disconnect = vi.fn()
  takeRecords = vi.fn(() => [])
}

const mountReveal = (props: Record<string, unknown> = {}) => {
  const wrapper = mount(SectionReveal, {
    props,
    slots: {
      default: '<p>Editorial content</p>',
    },
  })

  const intersect = async (isIntersecting: boolean) => {
    const observer = new FakeIntersectionObserver(() => {})
    observerCallbacks.forEach(callback =>
      callback(
        [{ isIntersecting }],
        observer as unknown as IntersectionObserver
      )
    )
    await wrapper.vm.$nextTick()
  }

  return { wrapper, intersect }
}

const createRevealApp = () =>
  createSSRApp({
    render: () =>
      h(
        SectionReveal,
        { transition: 'slide-y' },
        {
          default: ({ reveal }: { reveal: boolean }) =>
            h('p', { class: { revealed: reveal } }, 'Editorial content'),
        }
      ),
  })

/** Hydrates the server HTML, which never knows the preference of the visitor. */
const hydrateReveal = async (visitor: Partial<typeof motion>) => {
  Object.assign(motion, { preference: 'no-preference' })
  const root = document.createElement('div')
  root.innerHTML = await renderToString(createRevealApp())
  const content = root.querySelector('.section-reveal__content')!
  expect(content.classList).toContain('section-reveal__content--hidden')

  Object.assign(motion, visitor)
  const app = createRevealApp()
  app.mount(root)
  await nextTick()
  // Same element: hydrated, not rendered again.
  expect(root.querySelector('.section-reveal__content')).toBe(content)
  return { app, content }
}

describe('SectionReveal', () => {
  beforeEach(() => {
    motion.preference = 'reduce'
    observerCallbacks.length = 0
    vi.stubGlobal('IntersectionObserver', FakeIntersectionObserver)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('does not force centered text or alignment classes on slot content', () => {
    const { wrapper } = mountReveal()

    const content = wrapper.get('.section-reveal__content')

    expect(content.classes()).not.toContain('text-center')
    expect(content.classes()).not.toContain('align-center')
  })

  it('keeps the content laid out before it scrolls into view (no layout shift)', () => {
    motion.preference = 'no-preference'
    const { wrapper } = mountReveal({ transition: 'slide-y' })

    const content = wrapper.get('.section-reveal__content')

    expect(content.text()).toBe('Editorial content')
    expect(content.attributes('style') ?? '').not.toContain('display: none')
    expect(content.classes()).toContain('section-reveal__content--hidden')
    expect(content.classes()).toContain('section-reveal__content--slide-y')
  })

  it('reveals the content once it intersects', async () => {
    motion.preference = 'no-preference'
    const { wrapper, intersect } = mountReveal()

    await intersect(false)
    expect(wrapper.get('.section-reveal__content').classes()).toContain(
      'section-reveal__content--hidden'
    )

    await intersect(true)
    expect(wrapper.get('.section-reveal__content').classes()).not.toContain(
      'section-reveal__content--hidden'
    )
  })

  it('shows the content immediately when motion is reduced', async () => {
    const { wrapper } = mountReveal()
    await nextTick()

    const content = wrapper.get('.section-reveal__content')

    expect(content.classes()).not.toContain('section-reveal__content--hidden')
    expect(content.classes()).toContain('section-reveal__content--static')
  })

  it('shows the hidden content of the server HTML when the system asks for less motion', async () => {
    const { app, content } = await hydrateReveal({ preference: 'reduce' })

    expect(content.classList).not.toContain('section-reveal__content--hidden')
    expect(content.classList).toContain('section-reveal__content--static')
    expect(content.querySelector('p')!.classList).toContain('revealed')
    app.unmount()
  })

  it('keeps the server HTML hidden until it intersects without a motion preference', async () => {
    const { app, content } = await hydrateReveal({})
    expect(content.classList).toContain('section-reveal__content--hidden')

    observerCallbacks.forEach(callback =>
      callback(
        [{ isIntersecting: true }],
        new FakeIntersectionObserver(
          () => {}
        ) as unknown as IntersectionObserver
      )
    )
    await nextTick()
    expect(content.classList).not.toContain('section-reveal__content--hidden')
    app.unmount()
  })
})
