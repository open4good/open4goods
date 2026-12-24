import { describe, expect, it } from 'vitest'
import { disablePrefetch, stripHeavyChunkPreloads } from './manifest-preload'

describe('stripHeavyChunkPreloads', () => {
  it('disables the preload of echarts and pdf chunks only', () => {
    const manifest = {
      a: { name: 'vendor-echarts', preload: true },
      b: { name: 'vendor-pdf-viewer', preload: true },
      c: { name: 'echarts-loader', preload: true },
      d: { name: 'ProductPage', preload: true },
    }
    stripHeavyChunkPreloads(manifest)
    expect(manifest.a.preload).toBe(false)
    expect(manifest.b.preload).toBe(false)
    expect(manifest.c.preload).toBe(false)
    expect(manifest.d.preload).toBe(true)
  })
})

describe('disablePrefetch', () => {
  it('disables the prefetch of every entry and keeps the preloads (GOU-5142)', () => {
    const manifest = {
      'entry.js': { name: 'entry', preload: true, prefetch: true },
      'menu.vue': { name: 'menu', preload: true, prefetch: true },
      'menu.css': { preload: false },
    }
    disablePrefetch(manifest)
    expect(manifest).toEqual({
      'entry.js': { name: 'entry', preload: true, prefetch: false },
      'menu.vue': { name: 'menu', preload: true, prefetch: false },
      'menu.css': { preload: false, prefetch: false },
    })
  })
})
