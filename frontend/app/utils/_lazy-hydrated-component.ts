import {
  defineAsyncComponent,
  defineComponent,
  h,
  hydrateOnVisible,
  mergeProps,
  ref,
  shallowRef,
  watch,
  type AsyncComponentLoader,
  type Component,
  type HydrationStrategy,
  type Ref,
} from 'vue'
import { useTheme } from 'vuetify'
// What `VThemeProvider` calls, without its fragment: Vuetify does not export it from its entry. Same
// module as the entry's, so same `ThemeSymbol`. Check it again at each Vuetify upgrade (the build and
// the Playwright CI catch a break).
import { provideTheme } from 'vuetify/lib/composables/theme.js'

import {
  RENDERED_THEME_STATE_KEY,
  type VuetifyThemeName,
} from '~~/shared/constants/theme'

// Number of lazy hydrations running: the setup of the components they create runs synchronously inside.
let lazyHydrations = 0

const trackLazyHydration =
  (strategy: HydrationStrategy): HydrationStrategy =>
  (hydrate, forEachElement) =>
    strategy(() => {
      lazyHydrations += 1
      try {
        hydrate()
      } finally {
        lazyHydrations -= 1
      }
    }, forEachElement)

/**
 * The page theme can change before a lazy section hydrates: a dark system without cookie switches it
 * once the app is hydrated (GOU-3961), the visitor can toggle it. Vue does not patch classes at
 * hydration, so the section kept the theme class of the server HTML (`v-theme--nudger-v1` in dark,
 * GOU-4086). It now hydrates in the theme the server rendered, then follows the page theme once
 * mounted, and Vue patches the difference.
 *
 * The section is rendered as the root of the wrapper, not inside a `VThemeProvider` fragment: its root
 * element keeps the scope attribute of the parent, and so the parent's scoped styles (GOU-4087).
 */
const withRenderedTheme = (component: Component, module?: string) =>
  defineComponent({
    name: 'LazyHydratedTheme',
    inheritAttrs: false,
    setup(_, { attrs, slots }) {
      if (import.meta.server && module) {
        // Read by Nuxt's renderer: no `modulepreload` for this chunk, nor for its own dependencies.
        const ssrContext = useNuxtApp().ssrContext
        if (ssrContext) {
          ;(ssrContext['~lazyHydratedModules'] ??= new Set()).add(module)
        }
      }
      const renderedTheme = useState<VuetifyThemeName | undefined>(
        RENDERED_THEME_STATE_KEY
      )
      const pinnedTheme = shallowRef(
        lazyHydrations > 0 ? renderedTheme.value : undefined
      )
      const followPageTheme = () => {
        pinnedTheme.value = undefined
      }

      provideTheme({
        get theme() {
          return pinnedTheme.value
        },
      })

      return () =>
        h(
          component,
          mergeProps(attrs, { onVnodeMounted: followPageTheme }),
          slots
        )
    },
  })

const isModule = (value: unknown): value is { default: Component } =>
  typeof value === 'object' &&
  value !== null &&
  ('__esModule' in value ||
    (value as Record<symbol, unknown>)[Symbol.toStringTag] === 'Module')

const resolveComponent = (loaded: unknown): Component =>
  isModule(loaded) ? loaded.default : (loaded as Component)

/** Options of {@link defineLazyHydratedComponent}. */
export interface LazyHydrationOptions {
  /**
   * Source of the component, relative to `app/`, as the build manifest names it
   * (`components/product/ProductAttributesSection.vue`). With it, its chunk leaves the scripts the page loads
   * before hydration (GOU-5637): the server HTML does not preload it, the page hydrates without waiting for it,
   * and the browser fetches it once the page is hydrated and idle, or when the strategy fires first. Without it,
   * the chunk is preloaded and the app hydration waits for it, even though the section hydrates later. Call
   * `defineLazyHydratedComponent` during setup when you give it.
   */
  module?: string
}

/**
 * Below-the-fold component kept in the server HTML but hydrated late (`hydrateOnVisible` by default,
 * GOU-2724). Use it instead of `defineAsyncComponent({ hydrate })`: the section follows a theme change
 * made before it hydrates.
 */
export const defineLazyHydratedComponent = <T extends Component>(
  loader: AsyncComponentLoader<T>,
  hydrate: HydrationStrategy = hydrateOnVisible({ rootMargin: '200px' }),
  { module }: LazyHydrationOptions = {}
): T => {
  if (!module) {
    return defineAsyncComponent({
      loader: async () => withRenderedTheme(resolveComponent(await loader())),
      hydrate: trackLazyHydration(hydrate),
    }) as unknown as T
  }

  if (import.meta.client) {
    onNuxtReady(() => {
      loader().catch(() => undefined)
    })
  }
  // Inside the app Suspense, an async component that has not loaded holds the hydration of the whole page until
  // its chunk arrives. The outer one resolves at once; the section loads only when the strategy hydrates it, and
  // Vue then hydrates its server HTML as soon as the chunk is there (as Nuxt's `hydrate-on-*` components do).
  const section = withRenderedTheme(
    defineAsyncComponent(async () => resolveComponent(await loader())),
    module
  )
  return defineAsyncComponent({
    loader: () => Promise.resolve(section),
    hydrate: trackLazyHydration(hydrate),
  }) as unknown as T
}

/** Hydrates as soon as `condition` holds. */
export const hydrateWhen =
  (condition: () => boolean): HydrationStrategy =>
  hydrate => {
    if (condition()) {
      hydrate()
      return
    }
    const stop = watch(condition, holds => {
      if (holds) {
        stop()
        hydrate()
      }
    })
    return stop
  }

/**
 * For a component in a layout whose HTML depends on the route (active entry, field shown on some pages only).
 * It outlives the page: hydrated after a navigation, it would meet the HTML of the page the server rendered,
 * which logs a mismatch, or keeps a wrong class in silence since Vue does not patch classes (GOU-5116).
 * Once `condition` holds, it hydrates on the rendered route; on another one, `key` changes: Vue drops the
 * server HTML and mounts the component afresh. Bind `key` on the component. Call it during setup.
 */
export const useHydrateOrRemountWhen = (
  condition: () => boolean
): { key: Ref<number>; strategy: HydrationStrategy } => {
  const route = useRoute()
  const renderedPath = route.path
  const key = ref(0)
  const strategy: HydrationStrategy = (hydrate, forEachElement) =>
    hydrateWhen(condition)(() => {
      if (route.path === renderedPath) {
        hydrate()
      } else {
        key.value += 1
      }
    }, forEachElement)
  return { key, strategy }
}

/** Hydrates at the first of `strategies` that fires, and tears the others down. */
export const hydrateOnFirst =
  (...strategies: HydrationStrategy[]): HydrationStrategy =>
  (hydrate, forEachElement) => {
    let hydrated = false
    const teardowns: Array<() => void> = []
    const teardown = () => teardowns.splice(0).forEach(stop => stop())
    const hydrateOnce = () => {
      if (!hydrated) {
        hydrated = true
        teardown()
        hydrate()
      }
    }
    for (const strategy of strategies) {
      const stop = strategy(hydrateOnce, forEachElement)
      if (stop) {
        teardowns.push(stop)
      }
      if (hydrated) {
        teardown()
        break
      }
    }
    return teardown
  }

/**
 * Whether the page left the theme of the server HTML (dark system without cookie, toggle). A section that
 * is not hydrated yet keeps the theme classes of the server HTML even when hidden: Vue patches them only
 * once hydrated (GOU-4321, GOU-4339). Call it during setup.
 */
export const useLeftRenderedTheme = (): (() => boolean) => {
  const theme = useTheme()
  const renderedTheme = useState<VuetifyThemeName | undefined>(
    RENDERED_THEME_STATE_KEY
  )
  return () => theme.global.name.value !== renderedTheme.value
}
