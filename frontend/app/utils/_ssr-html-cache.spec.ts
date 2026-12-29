import {
  Teleport,
  createSSRApp,
  defineComponent,
  h,
  useId,
  useSSRContext,
  type Component,
  type PropType,
  type ComponentInternalInstance,
} from 'vue'
import { renderToString, ssrRenderSlot } from 'vue/server-renderer'
import { afterEach, describe, expect, it } from 'vitest'

import {
  SSR_HTML_CACHE_MAX_ENTRIES,
  SSR_HTML_CACHE_TTL_MS,
  clearSsrHtmlCache,
  isPersonalRequest,
  noteSsrStateWrite,
  ssrHtmlCacheKey,
  ssrHtmlCacheSize,
  ssrRenderCachedFragment,
  type SsrHtmlCacheContext,
  type SsrIds,
  type SsrPush,
  type SsrRequestIdentity,
} from './_ssr-html-cache'
import {
  desktopMenuHtmlCacheKey,
  mobileMenuHtmlCacheKey,
  type DesktopMenuHtmlState,
} from './_menu-html-cache-key'

interface Page {
  state: Record<string, unknown>
  data: Record<string, unknown>
  ssrContext: SsrHtmlCacheContext['ssrContext'] & Record<string, unknown>
  keep: boolean
  now: number
  pending: Array<() => void>
  renders: number
  identity: SsrRequestIdentity
  host: string
}

const ANONYMOUS: SsrRequestIdentity = {
  isLoggedIn: false,
  username: null,
  roles: [],
  cookie: 'open4goods-preferred-theme=dark',
  sessionCookieNames: ['access_token', 'refresh_token'],
}

const SIGNED_IN: SsrRequestIdentity = {
  ...ANONYMOUS,
  isLoggedIn: true,
  username: 'alice',
  roles: ['ROLE_SITEEDITOR'],
  cookie: 'access_token=jwt; refresh_token=jwt',
}

const ICONS = '$sicons'

const newPage = (now = 1_000): Page => ({
  state: { [ICONS]: {} },
  data: {},
  ssrContext: {},
  keep: true,
  now,
  pending: [],
  renders: 0,
  identity: ANONYMOUS,
  host: 'nudger.fr',
})

let page: Page

/** Child with what the menus' children leave in a page: an id, a module, a payload entry and an icon path. */
const Leaf = defineComponent({
  props: { name: { type: String, required: true } },
  setup(props) {
    page.renders++
    const id = useId()
    const ssrContext = useSSRContext() as { modules?: Set<string> }
    ;(ssrContext.modules ??= new Set()).add(`leaf-${props.name}.vue`)
    page.state[`$sleaf-${props.name}`] ??= { name: props.name }
    page.data[`leaf-${props.name}`] ??= [props.name]
    const icons = page.state[ICONS] as Record<string, string>
    if (!(props.name in icons)) {
      icons[props.name] = `M0 ${props.name}`
      noteSsrStateWrite(ICONS, props.name, `M0 ${props.name}`)
    }
    return () => h('span', { id }, props.name)
  },
})

/** What a menu shows of the request: the visitor's name, the edition. */
const Account = defineComponent({
  setup() {
    page.renders++
    return () =>
      h(
        'b',
        page.identity.username
          ? `Bonjour ${page.identity.username}`
          : 'Se connecter'
      )
  },
})

const Edition = defineComponent({
  setup() {
    page.renders++
    return () => h('i', page.host)
  },
})

/** Same wiring as `components/shared/SsrHtmlCache.ts` and `plugins/ssr-html-cache.server.ts`. */
const Cached = defineComponent({
  props: {
    cacheKey: {
      type: [String, null] as PropType<string | null>,
      default: null,
    },
  },
  ssrRender(_ctx: unknown, push: SsrPush, instance: ComponentInternalInstance) {
    const ids = (instance as unknown as { ids: SsrIds }).ids
    const renderSlot = (target: SsrPush) =>
      ssrRenderSlot(
        instance.slots,
        'default',
        {},
        null,
        target as Parameters<typeof ssrRenderSlot>[4],
        instance
      )
    const key = ssrHtmlCacheKey(
      instance.props.cacheKey as string | null,
      page.identity,
      () => JSON.stringify([page.host, ...ids])
    )
    if (key === null) {
      renderSlot(push)
      return
    }
    ssrRenderCachedFragment(renderSlot, push, ids, {
      key,
      now: page.now,
      payload: page,
      ssrContext: page.ssrContext,
      whenRendered: keep => page.pending.push(keep),
    })
  },
  setup:
    (_, { slots }) =>
    () =>
      slots.default?.(),
})

const AsyncLeaf = defineComponent({
  async setup() {
    await Promise.resolve()
    return () => h('em', 'async')
  },
})

const TeleportLeaf = defineComponent({
  setup: () => () => h(Teleport, { to: 'body' }, [h('i', 'teleported')]),
})

const render = async (
  inner: () => ReturnType<typeof h>[],
  key: string | null = 'menu',
  options: Partial<Pick<Page, 'keep' | 'now' | 'identity' | 'host'>> = {}
) => {
  page = { ...newPage(options.now), ...options, keep: options.keep ?? true }
  const app = createSSRApp({
    setup: () => () =>
      h('div', [
        h(Leaf, { name: 'before' }),
        h(Cached, { cacheKey: key }, { default: inner }),
        h(Leaf, { name: 'after' }),
      ]),
  })
  app.config.idPrefix = 'p'
  const html = await renderToString(app, page.ssrContext)
  if (page.keep) {
    page.pending.forEach(keep => keep())
  }
  return {
    html,
    modules: [...(page.ssrContext.modules ?? [])].sort(),
    state: page.state,
    data: page.data,
    renders: page.renders,
  }
}

const leaves = () => [h(Leaf, { name: 'a' }), h(Leaf, { name: 'b' })]

afterEach(() => clearSsrHtmlCache())

describe('ssrRenderCachedFragment', () => {
  it('serves the fragment from memory with the same page as a full render', async () => {
    const full = await render(leaves)
    const cached = await render(leaves)

    expect(full.renders).toBe(4)
    expect(cached.renders).toBe(2)
    expect(cached.html).toBe(full.html)
    expect(cached.html).toContain('<span id="p-3">after</span>')
    expect(cached.modules).toEqual(full.modules)
    expect(cached.modules).toContain('leaf-a.vue')
    expect(cached.state).toEqual(full.state)
    expect(cached.state[ICONS]).toEqual({
      before: 'M0 before',
      a: 'M0 a',
      b: 'M0 b',
      after: 'M0 after',
    })
    expect(cached.data).toEqual(full.data)
  })

  it('keeps one fragment per key', async () => {
    await render(leaves, 'blog')
    const other = await render(() => [h(Leaf, { name: 'c' })], 'product')

    expect(other.html).toContain('>c</span>')
    expect(ssrHtmlCacheSize()).toBe(2)
    expect((await render(leaves, 'blog')).renders).toBe(2)
  })

  it('keeps nothing when the page may not be kept', async () => {
    await render(leaves, 'menu', { keep: false })

    expect(ssrHtmlCacheSize()).toBe(0)
    expect((await render(leaves)).renders).toBe(4)
  })

  it('renders again once the entry has expired', async () => {
    await render(leaves, 'menu', { now: 1_000 })

    expect(
      (await render(leaves, 'menu', { now: 1_000 + SSR_HTML_CACHE_TTL_MS - 1 }))
        .renders
    ).toBe(2)
    expect(
      (await render(leaves, 'menu', { now: 1_000 + SSR_HTML_CACHE_TTL_MS }))
        .renders
    ).toBe(4)
  })

  it('drops the least recently used entry beyond the bound', async () => {
    for (let index = 0; index <= SSR_HTML_CACHE_MAX_ENTRIES; index++) {
      await render(leaves, `menu-${index}`)
    }

    expect(ssrHtmlCacheSize()).toBe(SSR_HTML_CACHE_MAX_ENTRIES)
    expect((await render(leaves, 'menu-0')).renders).toBe(4)
    expect(
      (await render(leaves, `menu-${SSR_HTML_CACHE_MAX_ENTRIES}`)).renders
    ).toBe(2)
  })

  it.each<[string, Component]>([
    ['an async child', AsyncLeaf],
    ['a teleport', TeleportLeaf],
  ])('does not keep a fragment with %s', async (_, child) => {
    const inner = () => [h(Leaf, { name: 'a' }), h(child)]
    const full = await render(inner)

    expect(ssrHtmlCacheSize()).toBe(0)
    expect((await render(inner)).html).toBe(full.html)
  })

  it('does not register a hit when the key changes with the id counters', async () => {
    await render(leaves)
    page = newPage()
    const shifted = createSSRApp({
      setup: () => () =>
        h('div', [
          h(Leaf, { name: 'extra' }),
          h(Leaf, { name: 'before' }),
          h(Cached, { cacheKey: 'menu' }, { default: leaves }),
        ]),
    })
    shifted.config.idPrefix = 'p'
    const html = await renderToString(shifted, page.ssrContext)

    expect(page.renders).toBe(4)
    expect(html).toContain('<span id="p-2">a</span>')
  })
})

describe('what the cache may hold', () => {
  const menu = () => [h(Leaf, { name: 'a' }), h(Account), h(Edition)]

  it('never keeps nor serves the menu of a signed-in visitor, before an anonymous one', async () => {
    const signedIn = await render(menu, 'menu', { identity: SIGNED_IN })
    expect(signedIn.html).toContain('Bonjour alice')
    expect(ssrHtmlCacheSize()).toBe(0)

    const anonymous = await render(menu, 'menu', { identity: ANONYMOUS })
    expect(anonymous.html).toContain('Se connecter')
    expect(anonymous.html).not.toContain('alice')
    expect(anonymous.renders).toBe(5)
    expect(ssrHtmlCacheSize()).toBe(1)
  })

  it('never serves the anonymous menu to a signed-in visitor, after an anonymous one', async () => {
    await render(menu, 'menu', { identity: ANONYMOUS })
    expect((await render(menu, 'menu', { identity: ANONYMOUS })).renders).toBe(
      2
    )

    const signedIn = await render(menu, 'menu', { identity: SIGNED_IN })
    expect(signedIn.renders).toBe(5)
    expect(signedIn.html).toContain('Bonjour alice')
    expect(signedIn.html).not.toContain('Se connecter')
    expect(ssrHtmlCacheSize()).toBe(1)
  })

  it('treats a session cookie alone as a signed-in visitor', () => {
    expect(isPersonalRequest(ANONYMOUS)).toBe(false)
    expect(
      isPersonalRequest({ ...ANONYMOUS, cookie: 'a=1; refresh_token=jwt' })
    ).toBe(true)
    expect(isPersonalRequest({ ...ANONYMOUS, roles: ['ROLE_USER'] })).toBe(true)
    expect(isPersonalRequest({ ...ANONYMOUS, username: 'bob' })).toBe(true)
    expect(isPersonalRequest({ ...ANONYMOUS, cookie: 'xaccess_token=1' })).toBe(
      false
    )
  })

  it('keeps one menu per edition', async () => {
    const fr = await render(menu, 'menu', { host: 'nudger.fr' })
    const at = await render(menu, 'menu', { host: 'nudger.at' })

    expect(at.renders).toBe(5)
    expect(at.html).toContain('<i>nudger.at</i>')
    expect(at.html).not.toContain('nudger.fr')
    expect((await render(menu, 'menu', { host: 'nudger.fr' })).html).toBe(
      fr.html
    )
    expect((await render(menu, 'menu', { host: 'nudger.at' })).html).toBe(
      at.html
    )
    expect(ssrHtmlCacheSize()).toBe(2)
  })

  const desktop: DesktopMenuHtmlState = {
    hasNavigation: true,
    navigationFailed: false,
    searchQuery: '',
    entries: [
      ['products', true],
      ['blog', false],
    ],
    showMenuSearch: true,
    isSearchOpen: false,
  }

  it('keeps one menu per active entry', async () => {
    const productsKey = desktopMenuHtmlCacheKey(desktop)
    const blogKey = desktopMenuHtmlCacheKey({
      ...desktop,
      entries: [
        ['products', false],
        ['blog', true],
      ],
    })
    expect(productsKey).not.toBeNull()
    expect(blogKey).not.toBe(productsKey)

    const active = (name: string) => () => [h(Leaf, { name })]
    await render(active('products'), productsKey)
    const blog = await render(active('blog'), blogKey)

    expect(blog.html).toContain('>blog</span>')
    expect(blog.html).not.toContain('>products</span>')
    expect(ssrHtmlCacheSize()).toBe(2)
  })

  it.each<[string, Partial<DesktopMenuHtmlState>]>([
    ['the navigation failed', { navigationFailed: true }],
    ['the navigation is empty', { hasNavigation: false }],
    ['the visitor typed a search', { searchQuery: 'lave-linge' }],
  ])('keeps no desktop menu when %s', async (_, change) => {
    const key = desktopMenuHtmlCacheKey({ ...desktop, ...change })
    expect(key).toBeNull()

    await render(menu, key)
    expect(ssrHtmlCacheSize()).toBe(0)
    expect((await render(menu, key)).renders).toBe(5)
  })

  it('keeps no mobile menu with a typed search', () => {
    const state = {
      searchQuery: '',
      entries: [['/blog', true, true] as const],
      isCommunityActive: false,
      isCommunityExpanded: false,
      showMenuSearch: true,
      showInstallMenuItem: false,
    }
    expect(mobileMenuHtmlCacheKey(state)).not.toBeNull()
    expect(mobileMenuHtmlCacheKey({ ...state, searchQuery: 'tv' })).toBeNull()
  })
})
