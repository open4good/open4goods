const HEAVY_CHUNK_NAMES = /^(vendor-echarts|vendor-pdf-viewer|echarts-loader)$/
// Not on every page that can render them: the error page on an error only (GOU-4007), the top rated inset on articles
// with a product widget only, a minority (GOU-4645). The SSR still preloads them when it renders them.
const UNPREFETCHED_DYNAMIC_IMPORTS = new Set([
  'components/shared/error/ErrorPageV1.vue',
  'components/product/TopRatedInset.vue',
])

interface ManifestEntryLike {
  name?: string
  preload?: boolean
  prefetch?: boolean
  dynamicImports?: string[]
}

/**
 * ECharts and the PDF reader are loaded on demand (GOU-2711): their chunks
 * must never be preloaded or prefetched from the SSR head.
 */
export const stripHeavyChunkPreloads = (
  manifest: Record<string, ManifestEntryLike>
): void => {
  for (const entry of Object.values(manifest)) {
    if (entry.name && HEAVY_CHUNK_NAMES.test(entry.name)) {
      entry.preload = false
      entry.prefetch = false
    }
  }
}

/**
 * The entry chunk lists the dynamic imports of `error.vue`, and the SSR prefetches them on every page.
 * The modules of `UNPREFETCHED_DYNAMIC_IMPORTS` leave these lists (GOU-4007).
 */
export const stripUnprefetchedDynamicImports = (
  manifest: Record<string, ManifestEntryLike>
): void => {
  for (const entry of Object.values(manifest)) {
    if (entry.dynamicImports) {
      entry.dynamicImports = entry.dynamicImports.filter(
        id => !UNPREFETCHED_DYNAMIC_IMPORTS.has(id)
      )
    }
  }
}
