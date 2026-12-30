import { toRaw } from 'vue'

/**
 * HTML of a server-rendered fragment kept in the memory of the worker and written again by the next renders
 * with the same key (GOU-5559). The fragment is rendered once; a later render with the same key pushes the
 * stored string, then replays what the render left in the page besides its HTML: the component modules (styles
 * and preloads of the page), the payload entries (icon paths of `vuetify-icons.ts`) and the counter of `useId`.
 *
 * Only a fragment rendered synchronously is kept: then no other part of the page renders meanwhile, and what
 * changes around it belongs to it. A fragment with an async child, or one that writes a teleport, is not kept.
 * Nothing is kept from a render that failed, ended on an error page or was marked degraded.
 *
 * The caller builds the key from everything the HTML depends on and passes `null` for a visitor whose HTML may
 * hold personal data (signed in, typed text): it then renders as if there were no cache.
 */

/** As `maxAge` of the navigation route (`server/api/categories/navigation.get.ts`): no menu outlives its data. */
export const SSR_HTML_CACHE_TTL_MS = 300_000
/** Fragments per worker: two menus, by edition, theme, device and active entry. */
export const SSR_HTML_CACHE_MAX_ENTRIES = 48
/** A larger fragment is rendered each time. */
export const SSR_HTML_CACHE_MAX_HTML_LENGTH = 262_144

/** An entry of the payload state written by the fragment: a new key, or a new field of an object. */
export interface SsrStateWrite {
  key: string
  field?: string
  value: unknown
}

export interface SsrHtmlCacheEntry {
  html: string
  modules: string[]
  state: SsrStateWrite[]
  data: SsrStateWrite[]
  /** `useId` counter and async boundary counter after the fragment. */
  ids: [number, number]
  expiresAt: number
}

/** What Vue's server renderer accepts in a buffer. */
export type SsrBufferItem = string | SsrBufferItem[] | Promise<unknown>
export type SsrPush = (item: SsrBufferItem) => void

/** `instance.ids` of Vue 3.5: id prefix, `useId` counter, async boundary counter. Shared by a sync subtree. */
export type SsrIds = [string, number, number]

export interface SsrHtmlCacheContext {
  key: string
  now: number
  payload: {
    state: Record<string, unknown>
    data: Record<string, unknown>
  }
  ssrContext: {
    modules?: Set<string>
    __teleportBuffers?: Record<string, unknown[]>
  }
  /** Runs `keep` once the whole page has rendered, only if the render may be kept. */
  whenRendered: (keep: () => void) => void
}

/** What tells a visitor whose page may hold personal data: signed in, or holding a session cookie. */
export interface SsrRequestIdentity {
  isLoggedIn: boolean
  username: string | null | undefined
  roles: readonly string[]
  /** `Cookie` header of the request. */
  cookie: string | undefined
  /** Names of the session cookies (access and refresh tokens). */
  sessionCookieNames: readonly unknown[]
}

const hasCookie = (header: string | undefined, name: string) =>
  Boolean(header) &&
  header!.split(';').some(part => part.trim().startsWith(`${name}=`))

export const isPersonalRequest = (identity: SsrRequestIdentity) =>
  identity.isLoggedIn ||
  Boolean(identity.username) ||
  identity.roles.length > 0 ||
  identity.sessionCookieNames.some(
    name =>
      typeof name === 'string' &&
      name !== '' &&
      hasCookie(identity.cookie, name)
  )

/**
 * Key of a fragment in memory: the caller's key and what the page adds (host, locale, theme, ids), or `null` when
 * the fragment renders without the cache (no caller key, or a personal request).
 */
export const ssrHtmlCacheKey = (
  cacheKey: string | null,
  identity: SsrRequestIdentity,
  pageKey: () => string
): string | null =>
  cacheKey === null || isPersonalRequest(identity)
    ? null
    : `${cacheKey}\u0000${pageKey()}`

const entries = new Map<string, SsrHtmlCacheEntry>()

export const readSsrHtmlCache = (
  key: string,
  now: number
): SsrHtmlCacheEntry | undefined => {
  const entry = entries.get(key)
  if (!entry) {
    return undefined
  }
  if (entry.expiresAt <= now) {
    entries.delete(key)
    return undefined
  }
  // Least recently used first in the map.
  entries.delete(key)
  entries.set(key, entry)
  return entry
}

export const writeSsrHtmlCache = (key: string, entry: SsrHtmlCacheEntry) => {
  entries.delete(key)
  entries.set(key, entry)
  while (entries.size > SSR_HTML_CACHE_MAX_ENTRIES) {
    const oldest = entries.keys().next().value
    if (oldest === undefined) {
      break
    }
    entries.delete(oldest)
  }
}

export const clearSsrHtmlCache = () => entries.clear()

export const ssrHtmlCacheSize = () => entries.size

/** HTML of a buffer, or `undefined` when part of it is still pending. */
const syncHtml = (items: readonly SsrBufferItem[]): string | undefined => {
  let html = ''
  for (const item of items) {
    if (typeof item === 'string') {
      html += item
    } else if (Array.isArray(item)) {
      const nested = syncHtml(item)
      if (nested === undefined) {
        return undefined
      }
      html += nested
    } else {
      return undefined
    }
  }
  return html
}

const isPlainObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' &&
  value !== null &&
  Object.getPrototypeOf(toRaw(value)) === Object.prototype

const copy = (value: unknown) => structuredClone(toRaw(value))

/** Writes noted by the fragments being rendered: a sync render leaves no room for another page. */
const recorders: SsrStateWrite[][] = []

/**
 * Notes a write into a payload state object that already exists (`useState` filled during the render, such as the
 * icon paths): a fragment served from memory writes it again. A new state key needs no note.
 */
export const noteSsrStateWrite = (
  key: string,
  field: string,
  value: unknown
) => {
  for (const recorder of recorders) {
    recorder.push({ key, field, value })
  }
}

/** New keys of `record` since `before`. */
const newEntries = (
  record: Record<string, unknown>,
  before: ReadonlySet<string>
): SsrStateWrite[] =>
  Object.keys(record)
    .filter(key => !before.has(key))
    .map(key => ({ key, value: copy(record[key]) }))

const replayWrites = (
  record: Record<string, unknown>,
  writes: readonly SsrStateWrite[]
) => {
  for (const { key, field, value } of writes) {
    if (field === undefined) {
      if (!(key in record)) {
        record[key] = structuredClone(value)
      }
      continue
    }
    const target = record[key]
    if (isPlainObject(target) && !(field in target)) {
      target[field] = structuredClone(value)
    }
  }
}

const teleportCount = (ssrContext: SsrHtmlCacheContext['ssrContext']) =>
  Object.values(ssrContext.__teleportBuffers ?? {}).reduce(
    (count, buffers) => count + buffers.length,
    0
  )

/**
 * Renders the fragment through `renderSlot`, or pushes its stored HTML. `ids` is the `instance.ids` array of
 * the wrapper: its prefix and counters are part of `context.key` (the caller's job), its counters are moved as
 * the full render would have moved them.
 */
export const ssrRenderCachedFragment = (
  renderSlot: (push: SsrPush) => void,
  push: SsrPush,
  ids: SsrIds,
  context: SsrHtmlCacheContext
) => {
  const { key, now, payload, ssrContext } = context
  const hit = readSsrHtmlCache(key, now)

  if (hit) {
    const modules = (ssrContext.modules ??= new Set())
    hit.modules.forEach(id => modules.add(id))
    replayWrites(payload.state, hit.state)
    replayWrites(payload.data, hit.data)
    ids[1] = hit.ids[0]
    ids[2] = hit.ids[1]
    push(hit.html)
    return
  }

  const stateBefore = new Set(Object.keys(payload.state))
  const dataBefore = new Set(Object.keys(payload.data))
  const teleportsBefore = teleportCount(ssrContext)
  // The modules registered by the setups of the fragment (`ssrContext.modules`, filled by the Vue plugin of Vite)
  // go to a set of their own while it renders, then join the page's.
  const pageModules = ssrContext.modules
  const modules = new Set<string>()
  const noted: SsrStateWrite[] = []
  const items: SsrBufferItem[] = []
  ssrContext.modules = modules
  recorders.push(noted)
  try {
    renderSlot(item => {
      items.push(item)
    })
  } finally {
    recorders.splice(recorders.indexOf(noted), 1)
    ssrContext.modules = pageModules ?? new Set()
    modules.forEach(id => ssrContext.modules?.add(id))
  }
  items.forEach(push)

  const html = syncHtml(items)
  if (
    html === undefined ||
    html.length > SSR_HTML_CACHE_MAX_HTML_LENGTH ||
    teleportCount(ssrContext) !== teleportsBefore
  ) {
    return
  }

  let entry: SsrHtmlCacheEntry
  try {
    entry = {
      html,
      modules: [...modules],
      state: [
        ...newEntries(payload.state, stateBefore),
        ...noted.map(write => ({ ...write, value: copy(write.value) })),
      ],
      data: newEntries(payload.data, dataBefore),
      ids: [ids[1], ids[2]],
      expiresAt: now + SSR_HTML_CACHE_TTL_MS,
    }
  } catch {
    // A payload value that cannot be copied: the fragment renders each time.
    return
  }

  context.whenRendered(() => writeSsrHtmlCache(key, entry))
}
