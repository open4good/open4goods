interface ModuleInfoLike {
  isEntry: boolean
  importedIds: readonly string[]
  importers: readonly string[]
  dynamicImporters: readonly string[]
}

/** Context of a `codeSplitting` group of Rolldown: unlike Rollup's, it does not list the modules. */
export interface ChunkingContextLike {
  getModuleInfo: (id: string) => ModuleInfoLike | null
}

export const STYLE_CHUNKS = {
  core: 'styles-core',
  catalog: 'styles-catalog',
  product: 'styles-product',
  category: 'styles-category',
  listing: 'styles-listing',
  content: 'styles-content',
  reading: 'styles-reading',
  admin: 'styles-admin',
  compare: 'styles-compare',
  home: 'styles-home',
  homeVitrine: 'styles-home-vitrine',
  codeHighlight: 'styles-code-highlight',
  onDemand: 'styles-on-demand',
} as const

type Area =
  | 'core'
  | 'product'
  | 'category'
  | 'content'
  | 'reading'
  | 'admin'
  | 'compare'
  | 'home'
  | 'homeVitrine'

const STYLE_MODULE = /\.(css|sass|scss)(\?|$)|[?&]type=style/
// `?inline` imports return the CSS as a string (PDF reader): not a stylesheet.
const INLINE_STYLE = /[?&]inline\b/
const CODE_HIGHLIGHT_STYLE = /[\\/]node_modules[\\/]highlight\.js[\\/]/
const LIBRARY_MODULE = /[\\/]node_modules[\\/]|^vuetify-styles\//
// Modules rendered on every page besides the entry: Nuxt loads layouts on demand.
const SHELL_MODULE = /[\\/]app[\\/](layouts[\\/][^\\/]+|app|error)\.vue$/
const PAGE_MODULE = /[\\/]app[\\/]pages[\\/].+\.vue$/
// Reading pages: their body is an article, a guide, a docs or CMS page, rendered from Markdown or the CMS (GOU-4320).
const READING_PAGE_MODULE =
  /[\\/]app[\\/]pages[\\/](blog[\\/]\[slug\]|guides[\\/]\[\.\.\.slug\]|docs[\\/]\[\.\.\.slug\]|docs-browser|legal-notice|data-privacy|\[\.\.\.slug\]|\[categorySlug\][\\/]\[\.\.\.guideSlug\])\.vue$/
// Internal dashboard pages (/metriks): no visitor needs their styles, and they have no sheet budget (GOU-4792).
const ADMIN_PAGE_MODULE = /[\\/]app[\\/]pages[\\/]metriks[\\/].+\.vue$/
// Comparator (/comparer): its styles stay off the content sheet the blog links (GOU-4981).
const COMPARE_PAGE_MODULE = /[\\/]app[\\/]pages[\\/]compare[\\/].+\.vue$/
// Home page: it does not link the styles of the other content pages (GOU-5948).
const HOME_PAGE_MODULE = /[\\/]app[\\/]pages[\\/]index\.vue$/
const AREA_ROOTS: ReadonlyArray<{ pattern: RegExp; area: Area }> = [
  {
    pattern: /[\\/]app[\\/]components[\\/]pages[\\/]ProductPage\.vue$/,
    area: 'product',
  },
  {
    pattern: /[\\/]app[\\/]components[\\/]pages[\\/]CategoryPage\.vue$/,
    area: 'category',
  },
  // Behind a flag: the current home page does not link its styles (GOU-5944).
  {
    pattern:
      /[\\/]app[\\/]components[\\/]home[\\/]vitrine[\\/]HomeVitrine\.vue$/,
    area: 'homeVitrine',
  },
]

/** Modules the entry and the layouts import statically: their styles are on every page. */
const collectShellModules = (
  moduleIds: readonly string[],
  meta: ChunkingContextLike
): Set<string> => {
  const queue = moduleIds.filter(
    id =>
      (meta.getModuleInfo(id)?.isEntry ?? false) ||
      (SHELL_MODULE.test(id) && !LIBRARY_MODULE.test(id))
  )
  const seen = new Set(queue)
  while (queue.length) {
    const id = queue.shift()!
    for (const imported of meta.getModuleInfo(id)?.importedIds ?? []) {
      if (!seen.has(imported)) {
        seen.add(imported)
        queue.push(imported)
      }
    }
  }
  return seen
}

/**
 * Areas that render a style: walks its importers (static and dynamic) up to
 * the shell, the product or category page component, or another page.
 */
const collectAreas = (
  id: string,
  meta: ChunkingContextLike,
  shellModules: Set<string>
): Set<Area | 'onDemand'> => {
  // `onDemand`: reached through what the shell loads on demand (GOU-4007).
  const areas = new Set<Area | 'onDemand'>()
  const queue = [id]
  const seen = new Set(queue)
  while (queue.length) {
    const info = meta.getModuleInfo(queue.shift()!)
    for (const importer of [
      ...(info?.importers ?? []),
      ...(info?.dynamicImporters ?? []),
    ]) {
      if (seen.has(importer)) {
        continue
      }
      seen.add(importer)
      // A layout or the error page that loads a module on demand does not render it on every page:
      // the v1 error page and its banner stay off the core sheet (GOU-4007).
      if (
        SHELL_MODULE.test(importer.split('?')[0]!) &&
        !info?.importers.includes(importer)
      ) {
        areas.add('onDemand')
        continue
      }
      const root = AREA_ROOTS.find(({ pattern }) => pattern.test(importer))
      if (shellModules.has(importer)) {
        areas.add('core')
      } else if (root) {
        areas.add(root.area)
      } else if (PAGE_MODULE.test(importer) && !LIBRARY_MODULE.test(importer)) {
        areas.add(
          ADMIN_PAGE_MODULE.test(importer)
            ? 'admin'
            : READING_PAGE_MODULE.test(importer)
              ? 'reading'
              : COMPARE_PAGE_MODULE.test(importer)
                ? 'compare'
                : HOME_PAGE_MODULE.test(importer)
                  ? 'home'
                  : 'content'
        )
      } else {
        queue.push(importer)
      }
    }
  }
  return areas
}

const chunkForAreas = (areas: Set<Area>, library: boolean): string => {
  // Shared by /metriks and another page: that page's rule applies, /metriks links one more sheet.
  if (areas.size > 1) {
    areas.delete('admin')
  }
  // The comparator is a content page like the others for what it shares.
  if (areas.size > 1 && areas.delete('compare')) {
    areas.add('content')
  }
  // `pages/index.vue` renders both home pages: the "Vitrine" one links the sheet of the home page too.
  if (areas.size > 1 && areas.delete('homeVitrine')) {
    areas.add('home')
  }
  if (areas.has('core')) {
    return STYLE_CHUNKS.core
  }
  if (areas.size <= 1) {
    return STYLE_CHUNKS[[...areas][0] ?? 'content']
  }
  // Shared by a reading page and another one (page banner): a reading page links core and reading only. Same rule for the
  // home page, core and home only (GOU-5948).
  if (areas.has('reading') || areas.has('home')) {
    return STYLE_CHUNKS.core
  }
  if (!areas.has('content')) {
    return STYLE_CHUNKS.catalog
  }
  // A library style (VSlider) can be rendered by any content page: only the
  // app components shared by content pages and the category page are listing.
  return areas.has('product') || library
    ? STYLE_CHUNKS.core
    : STYLE_CHUNKS.listing
}

/**
 * Groups every style module into CSS-only chunks by the pages that render it
 * (GOU-2934):
 * - `styles-core`: styles of the entry, the layouts and the error page, and
 *   styles shared by content pages and the product page, or by content pages
 *   and the category page when they come from a library (Vuetify);
 * - `styles-catalog`: styles shared by the product and category pages only;
 * - `styles-product`, `styles-category`: styles of one of them only;
 * - `styles-listing`: styles of app components shared by content pages and
 *   the category page only (results list, filters, category hero), kept off
 *   the product page and the pages that list no products (GOU-3589);
 * - `styles-reading`: styles of the reading pages only (blog article, guide,
 *   docs and CMS pages); a style they share with another page is in core, so
 *   that they link two sheets (GOU-4320);
 * - `styles-admin`: styles of the /metriks pages only; a style they share with
 *   another page follows that page's rule (GOU-4792);
 * - `styles-compare`: styles of the comparator only; a style it shares with
 *   another page stays where a content page puts it (GOU-4981);
 * - `styles-home`: styles of the home page only; a style it shares with
 *   another page is in core, so that it does not link the sheet of the other
 *   content pages (GOU-5948);
 * - `styles-home-vitrine`: styles of the "Vitrine" home page only, loaded only
 *   when its flag is on (GOU-5944);
 * - `styles-content`: styles of the other pages only.
 * A product page links core, catalog and product; a category page core,
 * catalog, category and listing; a reading page core and reading; the home
 * page core and home, plus home-vitrine with its flag; any other page core and
 * content, plus listing when it lists products (search) or compare on the
 * comparator. Vite drops a chunk holding only styles and links its sheet from
 * the chunks that import it, so JavaScript chunks are unchanged. The
 * highlight.js theme stays a separate sheet, loaded with the code viewer. What
 * a layout or the error page loads on
 * demand (the v1 error page, GOU-4007) is not on every page: the styles it
 * alone renders go to `styles-on-demand`, loaded with it, the others keep
 * their usual sheet.
 *
 * Rolldown gives a chunk group no list of the modules (Vite 8, GOU-4843): `plugin`, to add to the
 * Vite plugins, reads it at the end of each build (client, then server), before the chunks are made.
 */
export const createStyleChunkResolver = () => {
  let moduleIds: string[] = []
  let shellModules: Set<string> | undefined

  const plugin = {
    name: 'nudger:style-chunks',
    apply: 'build' as const,
    buildEnd(this: { getModuleIds: () => Iterable<string> }) {
      moduleIds = [...this.getModuleIds()]
      shellModules = undefined
    },
  }

  const chunkName = (
    id: string,
    meta: ChunkingContextLike
  ): string | undefined => {
    if (!STYLE_MODULE.test(id) || INLINE_STYLE.test(id)) {
      return undefined
    }
    if (CODE_HIGHLIGHT_STYLE.test(id)) {
      return STYLE_CHUNKS.codeHighlight
    }
    shellModules ??= collectShellModules(moduleIds, meta)
    if (shellModules.has(id)) {
      return STYLE_CHUNKS.core
    }
    const areas = collectAreas(id, meta, shellModules)
    // Rendered only by what the shell loads on demand: its sheet loads with that chunk.
    if (areas.delete('onDemand') && !areas.size) {
      return STYLE_CHUNKS.onDemand
    }
    return chunkForAreas(areas as Set<Area>, LIBRARY_MODULE.test(id))
  }

  return { chunkName, plugin }
}
