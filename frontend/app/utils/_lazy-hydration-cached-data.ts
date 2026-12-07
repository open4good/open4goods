import type { NuxtApp } from '#app'

/**
 * `getCachedData` for a `useAsyncData` inside a component hydrated late
 * (`defineAsyncComponent({ hydrate: hydrateOnVisible() })`, GOU-3778).
 *
 * Nuxt's default only reads the server payload while `nuxtApp.isHydrating`.
 * A component hydrated on scroll runs its setup after the app hydration ended,
 * so the default ignored the server result, refetched, and rendered the
 * loading state over the server HTML: "Hydration completed but contains
 * mismatches". The first fetch of a key now reuses the server payload; the
 * other causes keep Nuxt's default, so an explicit refresh (retry button,
 * `refreshNuxtData`) still fetches.
 */
export const getLazyHydrationCachedData = <T>(
  key: string,
  nuxtApp: NuxtApp,
  context: { cause: string }
): T | undefined => {
  if (context.cause === 'initial') {
    // A server result of `null` (nothing to show) is cached too.
    const serverData = nuxtApp.payload.data[key]
    return (
      serverData !== undefined ? serverData : nuxtApp.static.data[key]
    ) as T | undefined
  }
  return (context.cause === 'watch' ? nuxtApp.static.data[key] : undefined) as
    T | undefined
}
