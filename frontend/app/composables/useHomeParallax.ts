import { onBeforeUnmount, onMounted, type Ref } from 'vue'

// Below 960 px the movement is CSS only (`data-parallax-drift`, HomeVitrine.vue).
const ACTIVE_QUERY =
  '(min-width: 960px) and (prefers-reduced-motion: no-preference)'
// An element further from the middle of the screen is out of sight: nothing to write.
const MAX_SCREENS = 1.6

interface Layer {
  element: HTMLElement
  speed: number
  /** Middle of the element in the page without its movement, or `null` when it only follows the scroll. */
  middle: number | null
  offset: number
}

const startParallax = (root: HTMLElement) => {
  let layers: Layer[] = []
  let frame = 0
  let toMeasure = true

  // The only layout read: the current movement is taken off, so no style has to be reset first.
  const measure = () => {
    const offsets = new Map(layers.map(layer => [layer.element, layer.offset]))
    layers = [
      ...root.querySelectorAll<HTMLElement>(
        '[data-parallax], [data-parallax-scroll]'
      ),
    ].map(element => {
      const { parallax, parallaxScroll } = element.dataset
      const offset = offsets.get(element) ?? 0
      const { top, height } = element.getBoundingClientRect()
      element.style.willChange = 'translate'
      return {
        element,
        speed: Number(parallaxScroll ?? parallax) || 0,
        middle:
          parallaxScroll === undefined
            ? top + window.scrollY - offset + height / 2
            : null,
        offset,
      }
    })
  }

  const render = () => {
    frame = 0
    if (toMeasure) {
      toMeasure = false
      measure()
    }
    const scroll = window.scrollY
    const screenMiddle = scroll + window.innerHeight / 2
    for (const layer of layers) {
      const distance =
        layer.middle === null ? scroll : layer.middle - screenMiddle
      if (
        layer.middle !== null &&
        Math.abs(distance) > window.innerHeight * MAX_SCREENS
      ) {
        continue
      }
      const offset = Math.round(distance * layer.speed * 10) / 10
      if (offset !== layer.offset) {
        layer.offset = offset
        layer.element.style.translate = `0 ${offset}px`
      }
    }
  }

  const requestRender = () => {
    frame ||= requestAnimationFrame(render)
  }
  const requestMeasure = () => {
    toMeasure = true
    requestRender()
  }

  // A late section or image changes the height of the page, hence the place of what follows. Also called at the start.
  const pageObserver = new ResizeObserver(requestMeasure)
  pageObserver.observe(document.body)
  window.addEventListener('scroll', requestRender, { passive: true })
  window.addEventListener('resize', requestMeasure)

  return () => {
    cancelAnimationFrame(frame)
    pageObserver.disconnect()
    window.removeEventListener('scroll', requestRender)
    window.removeEventListener('resize', requestMeasure)
    for (const { element } of layers) {
      element.style.translate = ''
      element.style.willChange = ''
    }
  }
}

/**
 * Parallax of the "Vitrine" home page (GOU-5944), the only page allowed to move on scroll (docs/design/echelles.md).
 *
 * An element inside `root` opts in with its speed, in pixels per scrolled pixel:
 * - `data-parallax-scroll="-0.2"` starts from the top of the page (banner);
 * - `data-parallax="-0.05"` is at its place when it crosses the middle of the screen (any other section).
 *
 * Decorative elements only, never a text one has to read. Off below 960 px and with reduced motion.
 */
export const useHomeParallax = (root: Readonly<Ref<HTMLElement | null>>) => {
  let media: MediaQueryList | undefined
  let stop: (() => void) | undefined

  const sync = () => {
    stop?.()
    stop = media?.matches && root.value ? startParallax(root.value) : undefined
  }

  onMounted(() => {
    media = window.matchMedia(ACTIVE_QUERY)
    media.addEventListener('change', sync)
    sync()
  })

  onBeforeUnmount(() => {
    media?.removeEventListener('change', sync)
    stop?.()
    stop = undefined
  })
}
