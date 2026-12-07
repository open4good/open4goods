import type { RouteLocationNormalized } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, defineComponent, h, ref, Suspense } from 'vue'
import type { Ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import middleware from '~/middleware/affiliation-content.global'
import { resolveOfferHref } from '~/utils/_product-pricing'

// One state per Nuxt app: a new one per server request, the payload copy on the client.
const app = vi.hoisted(() => ({ state: null as unknown as Ref<string | null> }))

vi.mock('~/composables/useAffiliationContentPath', () => ({
  useAffiliationContentPath: () => app.state,
}))

const visit = (path: string) =>
  (middleware as unknown as (to: Partial<RouteLocationNormalized>) => void)({
    path,
  })

describe('affiliation-content middleware (GOU-1829, GOU-3795)', () => {
  beforeEach(() => {
    app.state = ref(null)
  })

  it('remembers a blog article or a guide', () => {
    visit('/blog/mon-article')
    expect(app.state.value).toBe('/blog/mon-article')

    visit('/guides/four')
    expect(app.state.value).toBe('/guides/four')
  })

  it('keeps the last article on product and listing pages', () => {
    visit('/fours/a')
    expect(app.state.value).toBeNull()

    visit('/blog/mon-article')
    visit('/fours/a')
    visit('/guides')
    visit('/')
    expect(app.state.value).toBe('/blog/mon-article')
  })

  it('records no invalid article path', () => {
    visit(`/blog/${'a'.repeat(200)}`)
    expect(app.state.value).toBeNull()
  })
})

describe('offer links of an article hydrated after an async child (GOU-3795)', () => {
  const ARTICLE = '/blog/mon-article'
  const gates = {
    card: Promise.resolve(),
    widget: Promise.resolve(),
    onResolve: () => {},
  }

  // Offer card whose setup awaits its data, like GuideProductGrid → ProductPriceRows.
  const offerCard = (token: string, gate: () => Promise<void>) =>
    defineComponent({
      async setup() {
        await gate()
        const contentPath = app.state
        return () =>
          h(
            'a',
            {
              href: resolveOfferHref(
                { affiliationToken: token },
                contentPath.value
              ),
            },
            token
          )
      },
    })

  const Card = offerCard('card', () => gates.card)
  const Widget = offerCard('widget', () => gates.widget)

  // The widget sits in a nested <Suspense> (MDC body): it hydrates after the page resolves.
  const Article = defineComponent({
    setup: () => () =>
      h(
        Suspense,
        { onResolve: () => gates.onResolve() },
        {
          default: () =>
            h('main', [
              h(Card),
              h(Suspense, null, { default: () => h(Widget) }),
            ]),
        }
      ),
  })

  const deferred = () => {
    let release = () => {}
    const promise = new Promise<void>(resolve => {
      release = resolve
    })
    return { promise, release }
  }

  const flush = async () => {
    for (let i = 0; i < 5; i++) {
      await new Promise(resolve => setTimeout(resolve, 0))
    }
  }

  let warn: ReturnType<typeof vi.spyOn>
  let error: ReturnType<typeof vi.spyOn>
  let container: HTMLElement

  beforeEach(() => {
    warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    error = vi.spyOn(console, 'error').mockImplementation(() => {})
    container = document.createElement('div')
    document.body.append(container)
  })

  afterEach(() => {
    container.remove()
    vi.restoreAllMocks()
  })

  /** Server render then hydration, the widget resolving after the page. */
  const loadArticle = async (writeState: {
    server: () => void
    client: () => void
    onResolve: () => void
  }) => {
    app.state = ref(null)
    gates.card = Promise.resolve()
    gates.widget = Promise.resolve()
    gates.onResolve = () => {}
    writeState.server()
    const html = await renderToString(createSSRApp(Article))

    const payload = app.state.value
    app.state = ref(payload)
    const card = deferred()
    const widget = deferred()
    gates.card = card.promise
    gates.widget = widget.promise
    gates.onResolve = writeState.onResolve
    writeState.client()
    container.innerHTML = html
    createSSRApp(Article).mount(container)

    card.release()
    await flush()
    widget.release()
    await flush()

    return [...container.querySelectorAll('a')].map(a => a.getAttribute('href'))
  }

  const hydrationWarnings = () =>
    [...warn.mock.calls, ...error.mock.calls]
      .map(args => String(args[0]))
      .filter(message => message.includes('Hydration'))

  it('renders every offer link with from on the server and keeps it on hydration', async () => {
    const hrefs = await loadArticle({
      server: () => visit(ARTICLE),
      client: () => visit(ARTICLE),
      onResolve: () => {},
    })

    expect(hrefs).toEqual([
      '/contrib/card?from=%2Fblog%2Fmon-article',
      '/contrib/widget?from=%2Fblog%2Fmon-article',
    ])
    expect(hydrationWarnings()).toEqual([])
  })

  it('loses from on the async child when the state is written at suspense resolve (GOU-3785)', async () => {
    // Former client plugin: nothing on the server, state written on app:suspense:resolve.
    const hrefs = await loadArticle({
      server: () => {},
      client: () => {},
      onResolve: () => {
        app.state.value = ARTICLE
      },
    })

    expect(hrefs).toEqual([
      '/contrib/card?from=%2Fblog%2Fmon-article',
      '/contrib/widget',
    ])
    expect(hydrationWarnings()).not.toEqual([])
  })
})
