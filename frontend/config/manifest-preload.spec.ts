import { describe, expect, it } from 'vitest'
import {
  stripUnprefetchedDynamicImports,
  stripHeavyChunkPreloads,
} from './manifest-preload'

describe('stripHeavyChunkPreloads', () => {
  it('disables preload and prefetch of echarts and pdf chunks only', () => {
    const manifest = {
      a: { name: 'vendor-echarts', preload: true, prefetch: true },
      b: { name: 'vendor-pdf-viewer', preload: true, prefetch: true },
      c: { name: 'echarts-loader', preload: true, prefetch: true },
      d: { name: 'ProductPage', preload: true, prefetch: true },
    }
    stripHeavyChunkPreloads(manifest)
    expect(manifest.a).toMatchObject({ preload: false, prefetch: false })
    expect(manifest.b).toMatchObject({ preload: false, prefetch: false })
    expect(manifest.c).toMatchObject({ preload: false, prefetch: false })
    expect(manifest.d).toMatchObject({ preload: true, prefetch: true })
  })
})

describe('stripUnprefetchedDynamicImports', () => {
  it('removes the v1 error page from the dynamic imports and keeps its preload', () => {
    const errorPage = 'components/shared/error/ErrorPageV1.vue'
    const manifest = {
      'node_modules/nuxt/dist/app/entry.js': {
        isEntry: true,
        dynamicImports: ['pages/index.vue', errorPage, 'layouts/default.vue'],
      },
      [errorPage]: { name: 'ErrorPageV1', preload: true, prefetch: true },
      'pages/index.vue': { dynamicImports: [errorPage] },
    }
    stripUnprefetchedDynamicImports(manifest)
    expect(
      manifest['node_modules/nuxt/dist/app/entry.js'].dynamicImports
    ).toEqual(['pages/index.vue', 'layouts/default.vue'])
    expect(manifest['pages/index.vue'].dynamicImports).toEqual([])
    expect(manifest[errorPage]).toMatchObject({ preload: true, prefetch: true })
  })

  it('removes the top rated inset, which most articles do not render (GOU-4645)', () => {
    const grid = 'components/product/GuideProductGrid.vue'
    const manifest = {
      'pages/blog/[slug].vue': {
        dynamicImports: [grid, 'components/product/TopRatedInset.vue'],
      },
    }
    stripUnprefetchedDynamicImports(manifest)
    expect(manifest['pages/blog/[slug].vue'].dynamicImports).toEqual([grid])
  })
})
