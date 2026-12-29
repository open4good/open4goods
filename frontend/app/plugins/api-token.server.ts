export default defineNuxtPlugin(() => {
  const globalObj = globalThis as typeof globalThis & {
    __apiTokenInstalled?: boolean
  }
  if (globalObj.__apiTokenInstalled) return
  globalObj.__apiTokenInstalled = true

  const config = useRuntimeConfig()
  const apiUrl = config.apiUrl
  const token = config.machineToken
  const originalFetch = globalObj.fetch
  const toUrl = (input: unknown): string => {
    if (typeof input === 'string') return input
    if (input instanceof URL) return input.toString()
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    return (input as any)?.url ?? ''
  }
  const withToken = (init: RequestInit = {}): RequestInit => {
    const headers = new Headers(init.headers ?? {})
    headers.set('X-Shared-Token', token)
    return { ...init, headers }
  }
  globalObj.fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = toUrl(input)

    if (typeof input === 'string' && url.startsWith('/api/')) {
      return originalFetch(input, init)
    }

    // Allow internal relative URLs to be fetched serverside by resolving them to localhost
    if (url.startsWith('/')) {
      // Outside a request context (a call after an await), fall back to localhost. Asked, not caught: Nuxt logs
      // NUXT_E1001 for each composable called without its context, even when the caller catches the error.
      const port = process.env.PORT || process.env.NITRO_PORT || '3000'
      const host = process.env.HOST || 'localhost'
      const origin = tryUseNuxtApp()
        ? useRequestURL().origin
        : `http://${host}:${port}`
      return originalFetch(`${origin}${url}`, init)
    }

    const opts = token && url.startsWith(apiUrl) ? withToken(init) : init
    return originalFetch(input, opts)
  }
})
