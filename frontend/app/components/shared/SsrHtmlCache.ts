import {
  defineComponent,
  getCurrentInstance,
  type ComponentInternalInstance,
  type PropType,
} from 'vue'
import { useDisplay, useTheme } from 'vuetify'

import {
  ssrHtmlCacheKey,
  type SsrHtmlCacheContext,
  type SsrIds,
  type SsrRequestIdentity,
} from '~/utils/_ssr-html-cache'
import { HTML_CACHE_DEGRADED_CONTEXT_KEY } from '~~/shared/utils/html-cache'

/**
 * Keeps the server HTML of its default slot in the memory of the worker (GOU-5559, engine in
 * `utils/_ssr-html-cache.ts`). On the client, and on the server without `plugins/ssr-html-cache.server.ts`, it
 * renders its slot as a fragment, as `<slot />` would: same markers in both cases, so hydration matches.
 *
 * `cacheKey` holds what the slot's HTML depends on beyond what this component adds itself (edition and host,
 * locale, theme, display and device, matched routes, `useId` prefix and counters). `null` renders without the
 * cache: a signed-in visitor, a session cookie or text typed by the visitor always does.
 */
const contexts = new WeakMap<ComponentInternalInstance, SsrHtmlCacheContext>()

export const ssrHtmlCacheContextOf = (instance: ComponentInternalInstance) =>
  contexts.get(instance)

/** `useId` state of the instance (Vue 3.5 internal, shared by the synchronous subtree). */
export const ssrIdsOf = (instance: ComponentInternalInstance) =>
  (instance as unknown as { ids: SsrIds }).ids

const requestIdentity = (): SsrRequestIdentity => {
  const { isLoggedIn, username, roles } = useAuth()
  const { public: config } = useRuntimeConfig()
  return {
    isLoggedIn: isLoggedIn.value,
    username: username.value,
    roles: roles.value,
    cookie: useRequestHeaders(['cookie']).cookie,
    sessionCookieNames: [config.tokenCookieName, config.refreshCookieName],
  }
}

const pageKey = (instance: ComponentInternalInstance) => {
  const nuxtApp = useNuxtApp()
  const headers = useRequestHeaders([
    'host',
    'x-forwarded-host',
    'x-forwarded-proto',
  ])
  const display = useDisplay()
  const device = useDevice()
  const route = useRoute()
  const ids = ssrIdsOf(instance)
  return JSON.stringify([
    useRequestURL().origin,
    headers.host ?? '',
    headers['x-forwarded-host'] ?? '',
    headers['x-forwarded-proto'] ?? '',
    String(nuxtApp.$i18n.locale.value),
    useTheme().name.value,
    display.name.value,
    display.mobile.value,
    device.isMobile,
    device.isTablet,
    device.isDesktop,
    route.matched.map(record => record.path),
    instance.appContext.config.idPrefix ?? '',
    ids[0],
    ids[1],
    ids[2],
  ])
}

const registerContext = (
  instance: ComponentInternalInstance,
  cacheKey: string | null
) => {
  const nuxtApp = useNuxtApp()
  const ssrContext = nuxtApp.ssrContext
  if (!ssrContext) {
    return
  }
  const key = ssrHtmlCacheKey(cacheKey, requestIdentity(), () =>
    pageKey(instance)
  )
  if (key === null) {
    return
  }
  contexts.set(instance, {
    key,
    now: Date.now(),
    payload: nuxtApp.payload as SsrHtmlCacheContext['payload'],
    ssrContext: ssrContext as unknown as SsrHtmlCacheContext['ssrContext'],
    whenRendered: keep => {
      nuxtApp.hooks.hookOnce('app:rendered', ({ ssrContext: rendered }) => {
        if (
          rendered &&
          !rendered.payload?.error &&
          rendered.event?.context?.[HTML_CACHE_DEGRADED_CONTEXT_KEY] !== true
        ) {
          keep()
        }
      })
    },
  })
}

export default defineComponent({
  name: 'SsrHtmlCache',
  props: {
    cacheKey: {
      type: [String, null] as PropType<string | null>,
      default: null,
    },
  },
  setup(props, { slots }) {
    if (import.meta.server) {
      const instance = getCurrentInstance()
      if (instance) {
        registerContext(instance, props.cacheKey)
      }
    }
    return () => slots.default?.()
  },
})
