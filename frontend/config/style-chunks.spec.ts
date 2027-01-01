import { describe, expect, it } from 'vitest'
import {
  createStyleChunkResolver,
  type ChunkingContextLike,
} from './style-chunks'

const APP = '/repo/frontend/app'
const VUETIFY = '/repo/frontend/node_modules/vuetify/lib/components'
const style = (component: string) =>
  `${component}?vue&type=style&index=0&scoped=1&lang.scss`

const ERROR_SCRIPT = `${APP}/error.vue?vue&type=script&setup=true&lang.ts`

// id -> [static imports, dynamic imports]
const GRAPH: Record<string, [string[], string[]]> = {
  '/repo/frontend/node_modules/nuxt/dist/app/entry.js': [
    [`${APP}/assets/sass/main.sass`, `${VUETIFY}/VBtn/VBtn.js`],
    [
      `${APP}/layouts/default.vue`,
      `${APP}/pages/[...slug].vue`,
      `${APP}/pages/index.vue`,
      `${APP}/pages/blog/index.vue`,
      `${APP}/pages/blog/[slug].vue`,
      `${APP}/pages/guides/[...slug].vue`,
      `${APP}/pages/search/index.vue`,
      `${APP}/pages/metriks/index.vue`,
      `${APP}/pages/compare/index.vue`,
    ],
  ],
  [`${APP}/assets/sass/main.sass`]: [[], []],
  [`${VUETIFY}/VBtn/VBtn.js`]: [
    ['vuetify-styles/lib/components/VBtn/VBtn.sass'],
    [],
  ],
  'vuetify-styles/lib/components/VBtn/VBtn.sass': [[], []],
  [`${APP}/layouts/default.vue`]: [
    [`${APP}/components/shared/TheHeader.vue`],
    [],
  ],
  [`${APP}/components/shared/TheHeader.vue`]: [
    [style(`${APP}/components/shared/TheHeader.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/TheHeader.vue`)]: [[], []],
  [`${APP}/pages/[...slug].vue`]: [
    [],
    [
      `${APP}/components/pages/ProductPage.vue`,
      `${APP}/components/pages/CategoryPage.vue`,
    ],
  ],
  [`${APP}/components/pages/ProductPage.vue`]: [
    [
      `${APP}/components/product/ProductHero.vue`,
      `${APP}/components/product/ProductCard.vue`,
      `${APP}/components/shared/ImpactScore.vue`,
    ],
    [],
  ],
  [`${APP}/components/pages/CategoryPage.vue`]: [
    [
      `${APP}/components/product/ProductCard.vue`,
      `${APP}/components/category/CategoryFilters.vue`,
      `${APP}/components/category/CategoryResultsList.vue`,
      `${APP}/components/product/ListProductGrid.vue`,
    ],
    [],
  ],
  [`${APP}/pages/search/index.vue`]: [
    [
      `${APP}/components/category/CategoryResultsList.vue`,
      `${VUETIFY}/VCheckbox/VCheckbox.js`,
      `${APP}/components/product/ListProductGrid.vue`,
      `${APP}/components/shared/CategoryIllustratedGrid.vue`,
    ],
    [],
  ],
  [`${APP}/components/category/CategoryResultsList.vue`]: [
    [
      style(`${APP}/components/category/CategoryResultsList.vue`),
      `${VUETIFY}/VCheckbox/VCheckbox.js`,
    ],
    [],
  ],
  [style(`${APP}/components/category/CategoryResultsList.vue`)]: [[], []],
  [`${VUETIFY}/VCheckbox/VCheckbox.js`]: [
    ['vuetify-styles/lib/components/VCheckbox/VCheckbox.sass'],
    [],
  ],
  'vuetify-styles/lib/components/VCheckbox/VCheckbox.sass': [[], []],
  [`${APP}/components/product/ProductHero.vue`]: [
    [style(`${APP}/components/product/ProductHero.vue`)],
    [],
  ],
  [style(`${APP}/components/product/ProductHero.vue`)]: [[], []],
  [`${APP}/components/product/ProductCard.vue`]: [
    [style(`${APP}/components/product/ProductCard.vue`)],
    [],
  ],
  [style(`${APP}/components/product/ProductCard.vue`)]: [[], []],
  [`${APP}/components/category/CategoryFilters.vue`]: [
    [style(`${APP}/components/category/CategoryFilters.vue`)],
    [`${VUETIFY}/VSlider/VSlider.js`],
  ],
  [style(`${APP}/components/category/CategoryFilters.vue`)]: [[], []],
  [`${VUETIFY}/VSlider/VSlider.js`]: [
    ['vuetify-styles/lib/components/VSlider/VSlider.sass'],
    [],
  ],
  'vuetify-styles/lib/components/VSlider/VSlider.sass': [[], []],
  [`${APP}/components/shared/ImpactScore.vue`]: [
    [style(`${APP}/components/shared/ImpactScore.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/ImpactScore.vue`)]: [[], []],
  // /metriks (GOU-4792): its own styles, a Vuetify style only it uses, and one it shares with the search page.
  [`${APP}/pages/metriks/index.vue`]: [
    [
      `${APP}/components/metriks/MetriksShell.vue`,
      `${VUETIFY}/VDataTable/VDataTable.js`,
      `${VUETIFY}/VCheckbox/VCheckbox.js`,
    ],
    [],
  ],
  [`${APP}/components/metriks/MetriksShell.vue`]: [
    [style(`${APP}/components/metriks/MetriksShell.vue`)],
    [],
  ],
  [style(`${APP}/components/metriks/MetriksShell.vue`)]: [[], []],
  [`${VUETIFY}/VDataTable/VDataTable.js`]: [
    ['vuetify-styles/lib/components/VDataTable/VDataTable.sass'],
    [],
  ],
  'vuetify-styles/lib/components/VDataTable/VDataTable.sass': [[], []],
  // Comparator (GOU-4981): its own styles, and one it shares with the blog index.
  [`${APP}/pages/compare/index.vue`]: [
    [
      style(`${APP}/pages/compare/index.vue`),
      `${APP}/components/compare/CompareProductsHeader.vue`,
      `${APP}/components/shared/BlogAndCompare.vue`,
    ],
    [],
  ],
  [style(`${APP}/pages/compare/index.vue`)]: [[], []],
  [`${APP}/components/compare/CompareProductsHeader.vue`]: [
    [style(`${APP}/components/compare/CompareProductsHeader.vue`)],
    [],
  ],
  [style(`${APP}/components/compare/CompareProductsHeader.vue`)]: [[], []],
  [`${APP}/components/shared/BlogAndCompare.vue`]: [
    [style(`${APP}/components/shared/BlogAndCompare.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/BlogAndCompare.vue`)]: [[], []],
  [`${APP}/pages/index.vue`]: [
    [],
    [
      `${APP}/components/home/HomeFormer.vue`,
      `${APP}/components/home/vitrine/HomeVitrine.vue`,
    ],
  ],
  [`${APP}/components/home/HomeFormer.vue`]: [
    [
      style(`${APP}/components/home/HomeFormer.vue`),
      `${APP}/components/shared/ImpactScore.vue`,
      `${APP}/components/home/HomeSection.vue`,
      `${APP}/components/shared/CategoryIllustratedGrid.vue`,
    ],
    [],
  ],
  [style(`${APP}/components/home/HomeFormer.vue`)]: [[], []],
  // Shared by the former home page and the search page, then by the home page and the blog index (GOU-5948).
  [`${APP}/components/shared/CategoryIllustratedGrid.vue`]: [
    [style(`${APP}/components/shared/CategoryIllustratedGrid.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/CategoryIllustratedGrid.vue`)]: [[], []],
  [`${APP}/components/shared/BlogCover.vue`]: [
    [style(`${APP}/components/shared/BlogCover.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/BlogCover.vue`)]: [[], []],
  [`${APP}/components/home/vitrine/HomeVitrine.vue`]: [
    [
      style(`${APP}/components/home/vitrine/HomeVitrine.vue`),
      `${APP}/components/home/vitrine/HomeVitrineBanner.vue`,
      `${APP}/components/home/HomeSection.vue`,
      `${APP}/components/shared/BlogCover.vue`,
    ],
    [],
  ],
  [style(`${APP}/components/home/vitrine/HomeVitrine.vue`)]: [[], []],
  [`${APP}/components/home/vitrine/HomeVitrineBanner.vue`]: [
    [style(`${APP}/components/home/vitrine/HomeVitrineBanner.vue`)],
    [],
  ],
  [style(`${APP}/components/home/vitrine/HomeVitrineBanner.vue`)]: [[], []],
  [`${APP}/components/home/HomeSection.vue`]: [
    [style(`${APP}/components/home/HomeSection.vue`)],
    [],
  ],
  [style(`${APP}/components/home/HomeSection.vue`)]: [[], []],
  [`${APP}/pages/blog/index.vue`]: [
    [
      style(`${APP}/pages/blog/index.vue`),
      `${APP}/components/shared/BlogAndCompare.vue`,
      `${APP}/components/shared/BlogCover.vue`,
      `${APP}/components/shared/hero/PageBanner.vue`,
    ],
    [`${APP}/utils/highlight-loader.ts`],
  ],
  [style(`${APP}/pages/blog/index.vue`)]: [[], []],
  [`${APP}/pages/blog/[slug].vue`]: [
    [
      `${APP}/components/domains/blog/TheArticle.vue`,
      `${APP}/components/shared/hero/PageBanner.vue`,
    ],
    [],
  ],
  [`${APP}/pages/guides/[...slug].vue`]: [
    [`${APP}/components/domains/blog/TheArticle.vue`],
    [],
  ],
  [`${APP}/components/domains/blog/TheArticle.vue`]: [
    [
      style(`${APP}/components/domains/blog/TheArticle.vue`),
      `${APP}/components/product/GuideProductGrid.vue`,
    ],
    [],
  ],
  // List card B (GOU-4357), imported by the category page, the search page and the widgets of the reading pages.
  [`${APP}/components/product/GuideProductGrid.vue`]: [
    [`${APP}/components/product/ListProductGrid.vue`],
    [],
  ],
  [`${APP}/components/product/ListProductGrid.vue`]: [
    [
      style(`${APP}/components/product/ListProductGrid.vue`),
      `${APP}/components/product/ListProductCard.vue`,
    ],
    [],
  ],
  [style(`${APP}/components/product/ListProductGrid.vue`)]: [[], []],
  [`${APP}/components/product/ListProductCard.vue`]: [
    [style(`${APP}/components/product/ListProductCard.vue`)],
    [],
  ],
  [style(`${APP}/components/product/ListProductCard.vue`)]: [[], []],
  [style(`${APP}/components/domains/blog/TheArticle.vue`)]: [[], []],
  [`${APP}/utils/highlight-loader.ts`]: [
    [],
    ['/repo/frontend/node_modules/highlight.js/styles/github-dark.css'],
  ],
  '/repo/frontend/node_modules/highlight.js/styles/github-dark.css': [[], []],
  // As built by Vite: the script block of error.vue loads the v1 page on demand.
  [`${APP}/error.vue`]: [[style(`${APP}/error.vue`), ERROR_SCRIPT], []],
  [ERROR_SCRIPT]: [[], [`${APP}/components/shared/error/ErrorPageV1.vue`]],
  [style(`${APP}/error.vue`)]: [[], []],
  [`${APP}/components/shared/error/ErrorPageV1.vue`]: [
    [
      style(`${APP}/components/shared/error/ErrorPageV1.vue`),
      `${APP}/components/shared/hero/PageBanner.vue`,
    ],
    [],
  ],
  [style(`${APP}/components/shared/error/ErrorPageV1.vue`)]: [[], []],
  [`${APP}/components/shared/hero/PageBanner.vue`]: [
    [style(`${APP}/components/shared/hero/PageBanner.vue`)],
    [],
  ],
  [style(`${APP}/components/shared/hero/PageBanner.vue`)]: [[], []],
}

const createMeta = (): ChunkingContextLike => {
  const importers = new Map<string, string[]>()
  const dynamicImporters = new Map<string, string[]>()
  for (const [id, [imports, dynamicImports]] of Object.entries(GRAPH)) {
    imports.forEach(dep =>
      importers.set(dep, [...(importers.get(dep) ?? []), id])
    )
    dynamicImports.forEach(dep =>
      dynamicImporters.set(dep, [...(dynamicImporters.get(dep) ?? []), id])
    )
  }
  return {
    getModuleInfo: id =>
      GRAPH[id]
        ? {
            isEntry: id.endsWith('/nuxt/dist/app/entry.js'),
            importedIds: GRAPH[id][0],
            importers: importers.get(id) ?? [],
            dynamicImporters: dynamicImporters.get(id) ?? [],
          }
        : null,
  }
}

describe('createStyleChunkResolver', () => {
  const meta = createMeta()
  const { chunkName, plugin } = createStyleChunkResolver()
  plugin.buildEnd.call({ getModuleIds: () => Object.keys(GRAPH) })
  const chunkOf = (id: string) => chunkName(id, meta)

  it('puts the styles of the entry and the layouts in the core sheet', () => {
    expect(chunkOf(`${APP}/assets/sass/main.sass`)).toBe('styles-core')
    expect(chunkOf('vuetify-styles/lib/components/VBtn/VBtn.sass')).toBe(
      'styles-core'
    )
    expect(chunkOf(style(`${APP}/components/shared/TheHeader.vue`))).toBe(
      'styles-core'
    )
  })

  it('groups the other styles by the pages that render them', () => {
    expect(chunkOf(style(`${APP}/components/product/ProductHero.vue`))).toBe(
      'styles-product'
    )
    expect(
      chunkOf(style(`${APP}/components/category/CategoryFilters.vue`))
    ).toBe('styles-category')
    expect(chunkOf('vuetify-styles/lib/components/VSlider/VSlider.sass')).toBe(
      'styles-category'
    )
    expect(chunkOf(style(`${APP}/components/product/ProductCard.vue`))).toBe(
      'styles-catalog'
    )
    expect(chunkOf(style(`${APP}/pages/blog/index.vue`))).toBe('styles-content')
    expect(chunkOf(style(`${APP}/components/shared/ImpactScore.vue`))).toBe(
      'styles-core'
    )
  })

  it('keeps the styles only /metriks renders off the content sheet (GOU-4792)', () => {
    expect(chunkOf(style(`${APP}/components/metriks/MetriksShell.vue`))).toBe(
      'styles-admin'
    )
    expect(
      chunkOf('vuetify-styles/lib/components/VDataTable/VDataTable.sass')
    ).toBe('styles-admin')
    // Shared with another page: that page's rule applies.
    expect(
      chunkOf('vuetify-styles/lib/components/VCheckbox/VCheckbox.sass')
    ).toBe('styles-core')
  })

  it('keeps the styles only the comparator renders off the content sheet (GOU-4981)', () => {
    expect(chunkOf(style(`${APP}/pages/compare/index.vue`))).toBe(
      'styles-compare'
    )
    expect(
      chunkOf(style(`${APP}/components/compare/CompareProductsHeader.vue`))
    ).toBe('styles-compare')
    // Shared with another content page: it stays in the content sheet.
    expect(chunkOf(style(`${APP}/components/shared/BlogAndCompare.vue`))).toBe(
      'styles-content'
    )
  })

  it('gives each home page its own sheet: none links that of the other (GOU-5949)', () => {
    for (const component of ['HomeVitrine', 'HomeVitrineBanner']) {
      expect(
        chunkOf(style(`${APP}/components/home/vitrine/${component}.vue`))
      ).toBe('styles-home-vitrine')
    }
    expect(chunkOf(style(`${APP}/components/home/HomeFormer.vue`))).toBe(
      'styles-home'
    )
    expect(chunkOf(style(`${APP}/components/home/HomeSection.vue`))).toBe(
      'styles-core'
    )
  })

  it('keeps the home page off the content sheet (GOU-5948)', () => {
    // Shared with the search page or the blog index: in core.
    for (const component of ['CategoryIllustratedGrid', 'BlogCover']) {
      expect(chunkOf(style(`${APP}/components/shared/${component}.vue`))).toBe(
        'styles-core'
      )
    }
  })

  it('keeps app styles shared by content pages and the category page off the core sheet', () => {
    expect(
      chunkOf(style(`${APP}/components/category/CategoryResultsList.vue`))
    ).toBe('styles-listing')
    // A library style can be rendered by any content page: it stays in core.
    expect(
      chunkOf('vuetify-styles/lib/components/VCheckbox/VCheckbox.sass')
    ).toBe('styles-core')
  })

  it('keeps what the error page loads on demand off the core sheet (GOU-4007)', () => {
    expect(chunkOf(style(`${APP}/error.vue`))).toBe('styles-core')
    expect(
      chunkOf(style(`${APP}/components/shared/error/ErrorPageV1.vue`))
    ).toBe('styles-on-demand')
    expect(chunkOf(style(`${APP}/components/shared/hero/PageBanner.vue`))).toBe(
      'styles-core'
    )
  })

  it('puts the list card B in core: the reading pages render it too, with one blocking sheet (GOU-4362)', () => {
    expect(
      chunkOf(style(`${APP}/components/product/ListProductCard.vue`))
    ).toBe('styles-core')
    expect(
      chunkOf(style(`${APP}/components/product/ListProductGrid.vue`))
    ).toBe('styles-core')
  })

  it('keeps the reading pages on the core and reading sheets (GOU-4320)', () => {
    // Rendered by the blog article and the guides only.
    expect(
      chunkOf(style(`${APP}/components/domains/blog/TheArticle.vue`))
    ).toBe('styles-reading')
    // Shared by the article and the blog index: in core, not in a third sheet of the article.
    expect(chunkOf(style(`${APP}/components/shared/hero/PageBanner.vue`))).toBe(
      'styles-core'
    )
  })

  it('keeps the code highlighting theme apart and leaves scripts and inline CSS alone', () => {
    expect(
      chunkOf('/repo/frontend/node_modules/highlight.js/styles/github-dark.css')
    ).toBe('styles-code-highlight')
    expect(chunkOf(`${APP}/components/product/ProductHero.vue`)).toBeUndefined()
    expect(
      chunkOf(
        '/repo/frontend/node_modules/vue-pdf-embed/dist/styles/index.css?inline'
      )
    ).toBeUndefined()
  })
})
