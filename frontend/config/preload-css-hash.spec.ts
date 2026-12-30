import { describe, expect, it } from 'vitest'
import { preloadCssHashPlugin, preloadedCssFiles } from './preload-css-hash'

// page.js loads lazy.js, which imports shared.js and the pure style chunk styles.js; page.js imports shared.js.
const chunks = {
  'page.js': { imports: ['shared.js'], dynamicImports: ['lazy.js'] },
  'lazy.js': { imports: ['shared.js', 'styles.js'], dynamicImports: [] },
  'shared.js': { imports: [], dynamicImports: [] },
  'styles.js': { imports: [], dynamicImports: [] },
}
const css: Record<string, string[]> = {
  'page.js': ['page.css'],
  'lazy.js': ['lazy.css'],
  'shared.js': ['styles-core.b.css'],
  'styles.js': ['styles-core.b.css', 'styles-admin.a.css'],
}

describe('preloadedCssFiles', () => {
  it('lists the style sheets of the chunks its dynamic imports load', () => {
    expect(
      preloadedCssFiles('page.js', chunks, file => css[file] ?? [])
    ).toEqual(['lazy.css', 'styles-admin.a.css', 'styles-core.b.css'])
  })

  it('lists none for a chunk without dynamic imports', () => {
    expect(
      preloadedCssFiles('lazy.js', chunks, file => css[file] ?? [])
    ).toEqual([])
  })
})

describe('preloadCssHashPlugin', () => {
  const render = (sheets: Record<string, string[]>) => {
    const plugin = preloadCssHashPlugin()
    plugin.renderStart()
    for (const [fileName, importedCss] of Object.entries(sheets)) {
      plugin.renderChunk(
        '',
        { fileName, viteMetadata: { importedCss: new Set(importedCss) } },
        {},
        { chunks }
      )
    }
    return plugin
  }

  it('puts the names of the preloaded style sheets in the hash (GOU-5641)', () => {
    const before = render(css).augmentChunkHash({ fileName: 'page.js' })
    const after = render({
      ...css,
      'styles.js': ['styles-core.c.css', 'styles-admin.a.css'],
    }).augmentChunkHash({ fileName: 'page.js' })

    expect(before).toBe('lazy.css,styles-admin.a.css,styles-core.b.css')
    expect(after).not.toBe(before)
  })

  it('leaves the hash of a chunk that preloads no style sheet', () => {
    expect(
      render(css).augmentChunkHash({ fileName: 'shared.js' })
    ).toBeUndefined()
  })

  it('runs in the client build only', () => {
    const plugin = preloadCssHashPlugin()
    expect(plugin.apply).toBe('build')
    expect(plugin.applyToEnvironment({ name: 'client' })).toBe(true)
    expect(plugin.applyToEnvironment({ name: 'ssr' })).toBe(false)
  })
})
