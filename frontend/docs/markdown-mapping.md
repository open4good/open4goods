# Markdown document mapping (frontend)

## Usage

The frontend reads generic Markdown documents from the repository root `/docs`
folder and category buying guides from `verticals/src/main/resources/guides`
through the Nuxt Content `docs` source defined in `frontend/content.config.ts`.

Generic documentation routes stay under `/docs/<locale>/<slug>` and are rendered by:

- `app/pages/docs/[...slug].vue` (catch-all page)
- `app/components/docs/DocsPageRenderer.vue` (full page renderer)
- `app/components/docs/DocsInlineRenderer.vue` (embedded renderer)

Buying guides are category-owned content:

- source path: `verticals/src/main/resources/guides/<vertical-id>/<guideSlug>.md`
- public route: `/<verticalHomeUrl>/<guideSlug>`
- renderer: `app/components/docs/BuyingGuideRenderer.vue`
- discovery: `VerticalsConfigService` scans `guides/<vertical-id>/*.md` and
  exposes the guide slugs through the category API.

Example:

- source: `verticals/src/main/resources/guides/tv/meilleur-televiseur-caravane-camping-car.md`
- public URL: `/televiseurs/meilleur-televiseur-caravane-camping-car`

Legacy moved guides under `/docs/fr/guides/<slug>` can redirect to the matching
category URL when a moved Markdown file exists, but new buying guides belong
under `verticals/src/main/resources/guides/<vertical-id>/`.

## Frontmatter contract

Generic docs can expose:

```yaml
---
title: 'Page title'
description: 'SEO summary'
type: 'guide'
tags: ['language:en', 'sample']
updatedAt: '2026-04-12'
draft: false
published: true
navigation: true
requiresAuth: false
layout: 'default'
ogImage: '/images/og/docs.png'
noindex: false
---
```

Buying guides should keep only authored SEO content in frontmatter:

```yaml
---
title: 'Page title'
description: 'SEO summary'
type: 'guide'
tags: ['language:fr', 'guide-achat', '<vertical-id-or-topic>']
updatedAt: '2026-04-12'
---
```

Canonical URLs, robots directives, published/navigation defaults and the
category association are application-owned. A guide to review on beta before
it goes live adds `draft: true` (see [Guide drafts](#guide-drafts)). The guide
category is inferred from the vertical id directory and resolved to the
localized `verticalHomeUrl` for public routes.

## Language tag behaviour

Language access is enforced through tags and domain language resolution:

- Add one explicit tag: `language:en` or `language:fr`.
- `resolveLocaleFromRequest()` derives `edition` from hostname.
- `useDocsContent` now filters documents with `isDocVisibleForLocale`:
  - hidden when `published: false`
  - hidden when `draft: true` (outside dev mode)
  - hidden when language tag does not match current `edition`

This check applies to direct page rendering and list/search/navigation queries, preventing cross-language leaks.

## Sample pages

Sample mapped pages are available at:

- `/docs/en/guides/markdown-mapping-sample`
- `/docs/fr/guides/markdown-mapping-sample`

They demonstrate the required `language:*` tag contract.

## Block reference (blog and guides)

Single reference of every block a Markdown body can use. The component map is
`createContentComponents()` (`app/components/docs/content-components.ts`); a block absent from
that map, or from the blog widget validators, is not a block. Details, props and examples are in
the section named in the last column.

Guides and blog articles are both rendered by MDC (`<ContentRenderer>`, the component map above;
the blog article page is `TheArticle.vue` + `BlogArticleBody.vue`, GOU-3260).

| Block (syntax)                                                            | Entry in the map                               | Guides | Blog | Section                                                                                                      |
| ------------------------------------------------------------------------- | ---------------------------------------------- | ------ | ---- | ------------------------------------------------------------------------------------------------------------ |
| `::key-takeaways` + list of 3 or 4 points                                 | `KeyTakeaways`                                 | yes    | yes  | [Text blocks](#text-blocks-blog-and-guides)                                                                  |
| `::key-figure{value label source date}`                                   | `KeyFigure`                                    | yes    | yes  | [Text blocks](#text-blocks-blog-and-guides)                                                                  |
| `::our-pick` + text                                                       | `OurPick`                                      | yes    | yes  | [Text blocks](#text-blocks-blog-and-guides)                                                                  |
| `::bar-chart` + YAML                                                      | `bar-chart`                                    | yes    | yes  | [Bar chart](#bar-chart-bar-chart)                                                                            |
| `::figure{src alt caption credit decorative}`                             | `figure`                                       | yes    | yes  | [Images and figures](#images-and-figures-img-figure)                                                         |
| `![alt](src)`, `![](src){decorative}`                                     | `img`                                          | yes    | yes  | [Images and figures](#images-and-figures-img-figure)                                                         |
| `::guide-product-grid{vertical subcategory top}`                          | `GuideProductGrid`                             | yes    | yes  | [GuideProductGrid](#guideproductgrid), [Product widgets in blog articles](#product-widgets-in-blog-articles) |
| `::tv-size-calculator{default-distance default-resolution heading-level}` | none (blog widget, `toBlogTvSizeCalculator`)   | no     | yes  | [TV size calculator](#tv-size-calculator-blog)                                                               |
| `::nudger-assistant`                                                      | none (blog marker, `nudger-assistant` element) | no     | yes  | [Assistant in blog articles](#assistant-in-blog-articles)                                                    |
| `<ProductEmbed gtin />`, `<ProductEmbed brand model />`                   | `ProductEmbed`                                 | yes    | yes  | [ProductEmbed](#productembed)                                                                                |
| `<ProductCardEmbed gtin size />`                                          | `ProductCardEmbed`                             | yes    | yes  | [ProductCardEmbed](#productcardembed)                                                                        |
| `<BrandShareChart vertical type top metric title />`                      | `BrandShareChart`                              | yes    | yes  | [BrandShareChart](#brandsharechart)                                                                          |
| `[text](url)`                                                             | `a` (`SafeDocsContentLink`)                    | yes    | yes  | external links open in a new tab                                                                             |
| `# Title`                                                                 | `h1`                                           | yes    | yes  | the leading `<h1>` is dropped (the page renders the title), any later one becomes `<h2>`                     |

Rules that apply to every block:

- Close a block with `::`. Props are scalar (string or number), the only kind MDC passes through
  attributes; structured data (the bar chart) goes in a YAML block.
- Fixed labels ("À retenir", "Notre choix", "Source : ...") are i18n keys (`docs.blocks.*`): do
  not write them in the body.
- A block with missing required data renders nothing (key figure without `value`, grid without
  products, bar chart without a valid entry): it never prints a zero or a placeholder.
- No raw HTML, `script`, `iframe`, `object`, `embed`, `on*=` attribute or external image in a blog
  article (`pnpm content:html`).
- Images: `public/images/blog/<slug>/` for the blog (filename only), path from `public/` for
  guides; alt text required (empty only with `decorative`); at most 1 200 px wide and 300 KB;
  local PNG, JPEG, WebP or AVIF are served as WebP variants by IPX (`pnpm content:images`).
- `vertical` and `subcategory` must exist (`pnpm content:widgets`); `top` is 1 to 12 in the blog.
- Three H2 or more produce a table of contents (blog): write `##`
  titles, no front matter.
- A new block is registered in `createContentComponents()`, gets its entry in this table and its
  section below, and the `redaction-nudger` skill text is updated with it.

## Embedded product widgets

Markdown pages can directly use a small set of Vue components. They are
**auto-imported** (Nuxt `components` config uses `pathPrefix: false`, so the
component file name is the MDC tag name) and every prop is **scalar**
(string/number) - the only kind of value MDC can pass through markdown
attributes. No change to the catch-all page or `DocsPageRenderer` is required.

All of them follow the `ProductEmbed` fetch pattern (`useAsyncData`, SSR-friendly,
pending / empty fallbacks).

### `ProductEmbed`

Inline text link to an internal product page.

Supported identifiers:

- `gtin`
- `brand` + `model`

Default rendering is a text link (`style="text"`) with `size="m"`.
If `brand` + `model` resolves to multiple products, no link is rendered (conservative fallback).

```vue
<ProductEmbed gtin="8806092074061" />
<ProductEmbed brand="Samsung" model="QE55QN90A" size="s" />
```

### `ProductCardEmbed`

Full product card (image, impact score, price rows) - wraps `ProductCard`.

| Prop              | Type                         | Default  | Notes                                                |
| ----------------- | ---------------------------- | -------- | ---------------------------------------------------- |
| `gtin`            | string \| number             | -        | Resolves via `GET /api/products/{gtin}`.             |
| `brand` + `model` | string                       | -        | Fallback resolution via `GET /api/products/resolve`. |
| `size`            | `small` \| `medium` \| `big` | `medium` | Card size.                                           |

```vue
<ProductCardEmbed gtin="8806092074061" size="medium" />
<ProductCardEmbed brand="Roborock" model="S8" size="small" />
```

### `BrandShareChart`

Market-share chart (products per brand) for a vertical - wraps `DatavizChart`
(ECharts). Built from a `terms` aggregation on
`attributes.referentielAttributes.BRAND` via `POST /api/products/search`. Fetched
client-side so the ECharts canvas renders once data resolves.

| Prop       | Type                | Default           | Notes                                          |
| ---------- | ------------------- | ----------------- | ---------------------------------------------- |
| `vertical` | string              | guide context     | `verticalId` to aggregate.                     |
| `type`     | `pie` \| `bar`      | `pie`             | `pie` renders a donut, `bar` a bar chart.      |
| `top`      | number              | `8`               | Max number of brands.                          |
| `metric`   | `count` \| `offers` | `count`           | Bucket counts = number of referenced products. |
| `title`    | string              | localized default | Chart title.                                   |

```vue
<BrandShareChart vertical="aspirateurs-robots" type="pie" top="8" />
<BrandShareChart type="pie" top="8" />
```

### `GuideProductGrid`

Grid of the top N products of a vertical, sorted by impact score by default -
wraps `CategoryProductCardGrid`. Rendered server-side (good for guide SEO).

| Prop             | Type    | Default       | Notes                                                                                                                                                                    |
| ---------------- | ------- | ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `vertical`       | string  | guide context | `verticalId` to query.                                                                                                                                                   |
| `top`            | number  | `3`           | Number of products.                                                                                                                                                      |
| `sort`           | string  | `ecoscore`    | `ecoscore`/`impact` → `scores.ECOSCORE.value` desc. A raw field mapping with optional `:asc`/`:desc` suffix is also accepted.                                            |
| `subcategory`    | string  | -             | Sub-category id (see below). Lists the same products as the sub-category page.                                                                                           |
| `seeAllCategory` | boolean | `false`       | Without `subcategory`, renders a "Voir tout" link to the vertical category page.                                                                                         |
| `distinctModels` | boolean | `false`       | One card per brand and model (`identity.brand` + `identity.model`): storage or colour variants are grouped, the best ranked kept. In Markdown: `distinct-models="true"`. |
| `excludeGtins`   | string  | -             | Comma-separated GTINs never shown, e.g. a colour variant filed under another model reference. In Markdown: `exclude-gtins="840023295812"`.                               |

With `subcategory`, the grid reads the sub-category from the category served by
front-api (`subCategories`, same source as `CategoryPage.vue`) and applies its
`activatedFilters` (same conversion as the category page), so it lists the same
products as the sub-category page. Active offers are always required
(`offersCount >= 1`), the default sort is the impact score (`sort` can still be
overridden), and a "Voir tout" link to the sub-category page is rendered. An
unknown sub-category (or one missing from the vertical) renders nothing and logs
a `console.warn` server-side. Without `subcategory` nothing changes.

With `distinctModels`, the grid reads up to `top x 5` products (50 at most), keeps
the first one of each brand and model, then the first `top` of them (GOU-4299).
A product without brand or model counts as its own model.

With `excludeGtins`, the listed products are dropped from the search results
before grouping, and the grid reads as many more products (GOU-4299: the Moto
g05 is filed under two `MODEL` references, one per colour).

Columns follow the width of the grid, not of the window (`CategoryProductCardGrid`
`layout="container"`, GOU-3627): one card per row below 504px, two from 504px,
three from 900px, so a card stays at least 240px wide in an article column.

When no sub-category has that id, `subcategory` may also be the id of a vertical
subset (`subsets` of the category, e.g. `capacity_small`): the grid applies the
subset `criterias` and "Voir tout" opens the category page with that subset
activated (`#state-...` hash, as the nudge tool does).

Sub-category ids: `id` field of
`verticals/src/main/resources/categories/{vertical}/*.yml` (e.g. `dishwasher_45`,
`tv_55_inches`). Subset ids: top-level `subsets[].id` of
`verticals/src/main/resources/verticals/{vertical}.yml`. The frontend PR check
(`pnpm content:widgets`, `scripts/check-guide-widgets.mjs`) fails when a blog
widget, draft included, names an unknown vertical or subcategory.

Plausible: a click on a product or on "Voir tout" sends `product-widget-click`
with props `page` (path of the page), `vertical`, `subcategory` (empty without
sub-category), `target` (`product` or `see-all`) and, for a grid that is not a
widget of the body, `placement` (`top-rated-inset`, GOU-4641). These custom
properties must be declared in the Plausible site settings. The product cards also send
`list-product-click` (`pageType` `guide`, or `article` in a blog article; see
`docs/analytics-events.md`).

```vue
<GuideProductGrid vertical="aspirateurs-robots" top="3" sort="ecoscore" />
<GuideProductGrid top="3" sort="ecoscore" />
```

### TV size calculator (blog)

`::tv-size-calculator{default-distance="3" default-resolution="4k"}` (followed by `::`) in a
blog article renders `TvSizeCalculator.vue` (SSR, same marker mechanism as `guide-product-grid`,
see `shared/utils/blog-product-widget.ts`). All attributes are optional: distance 1 to 6 m
(default 3), resolution `4k` (default) or `full-hd`, `heading-level` `3` (default) or `2`; an invalid
value falls back to the default. Set `heading-level="2"` when the calculator comes before the first H2
of the article (outline h1 → h2, GOU-4617): the title looks the same, and stays out of the table of
contents, which lists the `##` titles of the Markdown only.
The size → sub-category link table is `TV_SIZE_SUBCATEGORY` in `app/utils/tv-size.ts`; a size without an
exposed sub-category (40 and 85 inches) links to the TV category page.
Plausible event: `calculateur_tv` (see `docs/analytics-events.md`).

In a guide Markdown file:

```md
::guide-product-grid{subcategory="dishwasher_45" top="3"}
::
```

### Bar chart (`::bar-chart`)

`ContentBarChart.vue` (GOU-3264), registered in `createContentComponents()`
(`app/components/docs/content-components.ts`) for the guides and the blog articles: bars drawn in SVG during SSR, readable without JavaScript, and the same data
in a table for screen readers (the SVG is `aria-hidden`). No image. The data goes in the YAML
block of the component:

```md
::bar-chart
---

title: Part des fours par volume
unit: '%'
label-header: Volume
source: Catalogue Nudger, 3 068 fours dont le volume est connu
date: '2026-11-30'
data:

- label: 60 à 70 L
  value: 16
- label: 70 à 80 L
  value: 59

---

::
```

| Field          | Notes                                                                                                         |
| -------------- | ------------------------------------------------------------------------------------------------------------- |
| `data`         | Required. `label` and `value` (number, 0 or more) per bar, in display order. Bars scale on the largest value. |
| `title`        | Caption above the chart and of the table.                                                                     |
| `unit`         | Appended to each value (`59 %`) and to the value column header.                                               |
| `source`       | Shown under the chart: `Source : ...`.                                                                        |
| `date`         | `YYYY-MM-DD` (quoted) is shown as `30/11/2026`; any other text as written.                                    |
| `label-header` | Header of the label column of the table (default `Libellé`).                                                  |

An entry without a label or with a missing, negative or non-numeric value is dropped (a missing
value is not drawn as zero); without any valid entry, nothing is rendered. Example: draft
`content/blog/fr/demonstration-blocs-mdc.md` (beta only).

### Images and figures (`img`, `::figure`)

`ContentProseImg.vue` (`img` entry) and `ContentFigure.vue` (`figure` entry, GOU-3379), registered
in `createContentComponents()` for the guides and the blog articles. The `content:file:afterParse` hook of `nuxt.config.ts`
(`config/content-image-dimensions.ts`) reads the size of every local body image with sharp at
build time and writes `width` and `height` into the parsed body: the space is reserved before the
image loads (no layout shift). Local PNG, JPEG, WebP and AVIF images go through IPX in WebP only
(AVIF took 2 to 4 s of CPU per variant on the SSR server, GOU-3395), with 320w, 640w, 768w and
1536w variants and `loading="lazy"`; IPX outputs are sent with `Cache-Control: public,
max-age=604800` (`image.ipx.maxAge`). Other images (SVG, GIF) are rendered as written.

```md
![Un four encastré sous un plan de travail](four.jpg)

![](separateur.png){decorative}

::figure{src="four.jpg" alt="Un four encastré" caption="Un four de 71 L" credit="Nudger, CC BY-SA 4.0"}
::
```

| Field        | Notes                                                                                  |
| ------------ | -------------------------------------------------------------------------------------- |
| `src`        | Required. Blog: filename in `public/images/blog/<slug>/`; guides: path from `public/`. |
| `alt`        | Required, describes the image. Empty only with `decorative`.                           |
| `caption`    | Shown under the image.                                                                 |
| `credit`     | Author and licence, shown as `Crédit : ...`.                                           |
| `decorative` | Bare attribute: empty alt, the image adds nothing to the text.                         |

In dev, IPX only reads `app/public/`, so blog images (`public/`) do not load through it;
production reads `.output/public`, which merges both. Example: draft
`content/blog/fr/demonstration-blocs-mdc.md` (beta only).

Inside `BuyingGuideRenderer`, `BrandShareChart` and `GuideProductGrid` can omit
`vertical`; they receive the category `verticalId` from guide context. Keep
passing `vertical` for standalone docs pages where no guide context exists.

> Buying guides live in `verticals/src/main/resources/guides/{vertical}/`
> (and `guides/default/` for `/guides/{slug}`).

## Text blocks (blog and guides)

Three MDC blocks from the editorial line (`docs/business/editorial-line.md` §9, GOU-3263), in
`app/components/content/`, registered in the content component map shared by the guides and the
blog (`createContentComponents()`). Server-rendered, no JavaScript needed; fixed labels in
`docs.blocks.*` (i18n). Always close the block with `::`.

| Block       | Syntax                                                               | Rendering                                                                     |
| ----------- | -------------------------------------------------------------------- | ----------------------------------------------------------------------------- |
| À retenir   | `::key-takeaways` + a list of 3 or 4 points                          | `KeyTakeaways.vue`: framed list titled "À retenir"                            |
| Chiffre clé | `::key-figure{value="78 kWh" label="..." source="ADEME" date="..."}` | `KeyFigure.vue`: big value, label, "Source : ..."; no value, nothing rendered |
| Notre choix | `::our-pick` + text                                                  | `OurPick.vue`: framed text titled "Notre choix", affiliation disclosure added |

<!-- prettier-ignore -->
```md
::key-takeaways
- 60 à 70 L conviennent à la plupart des foyers.
- Mesurez la niche avant d'acheter.
::
```

## Blog drafts

A blog post with `draft: true` is reviewed on beta before it is published:

| Where                                      | prod (default) | beta (`NUXT_BLOG_SHOW_DRAFTS=true`)                         |
| ------------------------------------------ | -------------- | ----------------------------------------------------------- |
| `/blog/<slug>`                             | 404            | rendered, with a "Brouillon" banner and `noindex, nofollow` |
| `/api/blog/articles/<slug>`                | 404            | `draft: true`, `Cache-Control: private, no-store`           |
| `/blog`, tags, home carousel, RSS, sitemap | not listed     | not listed                                                  |

The flag is the server-only runtime config `blogShowDrafts`, set by
`NUXT_BLOG_SHOW_DRAFTS=true` in open4goods-config's
`configs/beta/frontend/.env` only (beta is reserved to signed-in team accounts). A post with
`published: false` is never served. Publishing a reviewed draft is a one-line
change: `draft: false`, with `date` and `updatedAt` set to the publication day
for a new post; a rewrite of a post already published keeps its `date` and
moves only `updatedAt` (see [Blog dates](#blog-dates)).
The same flag serves the guide drafts, see [Guide drafts](#guide-drafts).

## Blog dates

- `date` is the first publication and never changes.
- `updatedAt` is the last significant change of the article: body text
  (sentences, headings, tables, figures), `title` or `description`. Publishing
  a rewrite reviewed as a draft counts: the new text goes public that day. A
  post never changed since its publication has `updatedAt` equal to `date`.
- `updatedAt` does not move for the author, tags, cover, image alt text or
  file moves, a directive or widget syntax migration (`::key-takeaways`,
  `::nudger-assistant`), or any tool that rewrites many posts at once.
- It feeds the sitemap `lastmod`, the JSON-LD `dateModified`, `og`
  `article:modified_time` and the "Mis à jour le" line, shown when it differs
  from `date`. The RSS feed only uses `date`. Google trusts `lastmod` only
  when it is consistently accurate: in January 2026, one bulk stamp on 58 of
  76 posts made it meaningless (fixed in December 2026).
- `server/utils/blog-updated-at.content.spec.ts` fails when `updatedAt` is
  before `date` or when more than 15 posts share an `updatedAt` day (posts
  with `updatedAt` equal to `date` excluded).

## Guide drafts

A guide (`verticals/src/main/resources/guides/<vertical-id>/<slug>.md`) with
`draft: true` in its front-matter is reviewed on beta before it is published,
with the same flag as the blog drafts, `NUXT_BLOG_SHOW_DRAFTS=true` (content
drafts: blog and guides):

| Where                                              | prod (default) | beta (`NUXT_BLOG_SHOW_DRAFTS=true`)                                                          |
| -------------------------------------------------- | -------------- | -------------------------------------------------------------------------------------------- |
| `/<category>/<slug>`, `/guides/<slug>`             | 404            | rendered, with a "Brouillon" banner, `noindex, nofollow`, `Cache-Control: private, no-store` |
| `/api/docs/content?path=/guides/<vertical>/<slug>` | 404            | the document, `Cache-Control: private, no-store`                                             |
| Category guide lists, `/categories`, sitemap       | not listed     | not listed                                                                                   |

The listings come from `VerticalConfig.guides` and the default guides of the
`verticals` module: `VerticalsConfigService` reads the front-matter and skips a
guide with `draft: true` or `published: false`, so the sitemap and the category
pages never link to it. The page itself resolves the document by its path, so
the draft is reachable at its URL only. The dev server (`pnpm dev`) always
serves drafts. A guide with `published: false` is never served. Publishing a
reviewed guide: remove `draft: true` (or set `draft: false`) and set `updatedAt`
to the publication day; the guide then appears in the listings with the next
release of the `verticals` module.

## Table of contents in blog articles

`server/utils/blog-content.ts` gives every H2/H3 a stable `id`: slug of its text without accents,
apostrophes or emoji, `-2`, `-3`... on duplicates (`slugifyHeading`,
`shared/utils/blog-heading-anchors.ts`). These ids are public URLs (`/blog/<slug>#<id>`), indexed
and shared: do not change the slug. When a post has at least 3 H2 (`BLOG_TOC_MIN_HEADINGS`),
`TheArticle.vue` renders a table of contents built from the `toc` of the parsed body
(`blogDocumentToc`, `shared/utils/blog-document.ts`), server-side: a sticky rail on the left from `md` up, a collapsed
"Sommaire" panel on mobile. A reading progress bar sits on top of every post. No front matter is
needed: write `##` titles.

## Product widgets in blog articles

Blog posts live in `content/blog/fr/*.md`. Their body is parsed by MDC and rendered by
`<ContentRenderer>` (`BlogArticleBody.vue`); the product widget, `guide-product-grid`, has the same
syntax as the guides. Write it on its own line, where the text deals with the products it shows:

```md
::guide-product-grid{vertical="tv" subcategory="tv_55_inches" top="3"}
::
```

| Attribute     | Required | Notes                                                                                  |
| ------------- | -------- | -------------------------------------------------------------------------------------- |
| `vertical`    | yes      | `verticalId` (no guide context in the blog). `[a-z0-9_-]`, else the widget is dropped. |
| `subcategory` | no       | Sub-category id (see `GuideProductGrid`). `[a-z0-9_-]`, else the widget is dropped.    |
| `top`         | no       | 1 to 12, default `3` (an invalid value falls back to `3`).                             |

Other attributes are ignored. The closing `::` line is optional.

In an article the widget always lists products with an active offer, sorted by
Impact Score, renders nothing when empty, and links "Voir tout" to the
sub-category page, or to the category page without `subcategory`
(`seeAllCategory`). The products are fetched during SSR, so the widget HTML is
in the page source. Clicks send `product-widget-click` (see `GuideProductGrid`).

How it works: `BlogArticleBody.vue` maps the directive to `GuideProductGrid` with the values
validated by `toBlogProductWidget` (`shared/utils/blog-product-widget.ts`); an invalid vertical or
sub-category drops the widget.

## Assistant in blog articles

`::nudger-assistant` (alone on its line, closing `::` optional) places the
nudge assistant of the article's category at that point. The former bare
`[assistant]` paragraph is no longer supported (GOU-3266).

## Raw HTML and images in blog articles

MDC renders raw HTML (the former markdown-it renderer, `html: false`, printed it as text). The
frontend PR check (`pnpm content:html`, `scripts/check-blog-html.mjs`) fails
when an article of `content/blog/**`, draft included, holds outside code: an
HTML tag or comment, a `script`, `iframe`, `object` or `embed` component, an
`on*=` attribute in an MDC attribute block, or an external image
(`![](https://...)`). Body images live in `public/images/blog/<slug>/` and are
referenced by filename (`![](photo.jpg)`). Autolinks (`<https://...>`) are
allowed.

`pnpm content:images` (`scripts/check-content-images.mjs`, frontend PR check,
GOU-3379) covers `content/blog/**` and the guides. It fails on a body image or
`::figure` without alt (unless `{decorative}`), an external image, a missing
file, an image wider than 1 200 px or heavier than 300 KB, and a `::bar-chart`
without a valid entry, `source` or `date`.

## Data files to download

A CSV or ZIP offered by an article goes to `public/data/<study>/` and is linked as `[text](/data/<study>/<file>.csv)`.
`DocsContentLink` renders an internal link ending in `.csv` or `.zip` as a plain `<a download>`, not as a router link,
which would look for a page and show a 404 (GOU-5654).

## Blog body rendered by MDC

The article body is rendered from its `blog` collection document (GOU-3373, flag removed in GOU-3266):

- `useBlog.fetchArticle` reads `/api/blog/articles/<slug>`: the metadata and `document` (parsed
  body, minimark), no HTML string (`BlogArticleDto`, `shared/utils/blog-post.ts`). The list
  `/api/blog/articles` carries no body either.
- `BlogArticleBody.vue` renders it with `<ContentRenderer>` and the component map of the guides
  (`createContentComponents()`). `::guide-product-grid`, `::tv-size-calculator` and
  `::nudger-assistant` go through the validation and options of `toBlogProductWidget`,
  `toBlogTvSizeCalculator`.
- Reading time, table of contents and fallback description come from the document
  (`blogDocumentText`, `blogDocumentToc` in `shared/utils/blog-document.ts`).
- Heading ids and `toc` links (GOU-3388): the `content:file:afterParse` hook of `nuxt.config.ts`
  replaces MDC's slugs (accents kept, `_` before a leading digit) with `applyBlogHeadingAnchors`:
  accent-free slug of the text, `-2`, `-3` on duplicates. H4 and below get no id. These ids are
  public URLs, indexed and shared. `server/utils/blog-content.spec.ts` parses every published post
  with the MDC parser of the build and checks each `toc` entry points to a heading.
- `tests/ci/blog-mdc-render.spec.ts` checks the `<head>`, the JSON-LD, the hydration, the widgets
  and the anchors on 5 articles.

## Blog cover

A post's `image` (shown on its card, at the top of the article and as its
og:image) is generated from a `cover:` block in its frontmatter, with the
"data cover" template: a 1600x900 PNG in the Nudger colours, written to
`public/images/blog/<slug>/cover.png`.

```yaml
image: /images/blog/<slug>/cover.png
cover:
  kicker: 'Black Friday 2026'
  title: "Avant d'acheter : réparer, reconditionné ou comparer"
  figure: '31 %'
  caption: 'des téléviseurs ont une note de réparabilité sous 7/10'
  source: 'Données Nudger, 270 modèles, relevé du 15/11/2026'
  icon: tv
  ratio: 0.31
  ratioLabel: 'près de 1 téléviseur sur 3'
```

| Field        | Required      | Notes                                                                                                                                                 |
| ------------ | ------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------- |
| `title`      | yes           | Short title, at most 2 lines with a `figure`, 4 without.                                                                                              |
| `kicker`     | no            | Pill above the title, upper-cased. Defaults to the post's first tag.                                                                                  |
| `figure`     | no            | Key figure taken from the article (and its `sources`), drawn large.                                                                                   |
| `caption`    | with `figure` | What the figure measures, at most 2 lines (3 without a figure, as a subtitle).                                                                        |
| `source`     | no            | One line: source and date of the figure.                                                                                                              |
| `icon`       | no            | `tv`, `washing-machine`, `dishwasher`, `fridge`, `oven`, `dryer`, `air-conditioner`, `smartphone`, `laptop`, `repair`, `recycle` or `leaf` (default). |
| `ratio`      | no            | 0 to 1: draws 10 icons with `round(ratio x 10)` highlighted instead of one large icon.                                                                |
| `ratioLabel` | no            | One line under the icons, only with `ratio`.                                                                                                          |

Generate it from `frontend/`:

```bash
pnpm blog:cover <slug>                    # writes public/images/blog/<slug>/cover.png
pnpm blog:cover <slug> --out /tmp/c.png   # preview elsewhere
```

The script (`scripts/blog-cover/`) uses only `sharp`, the repository's Hanken
Grotesk font and `@mdi/js` icons, so it renders the same everywhere. Text and
icons stay inside a safe area (150 px on the sides, 80 px at the top, 100 px at
the bottom), because the blog cards and social previews crop the cover. It never
truncates: a text that does not fit its zone stops it with an error naming the
field to shorten. Commit the PNG with the post.
`scripts/blog-cover/blog-cover.spec.ts` checks that every post with a `cover:`
block has a valid spec and its generated file as `image`.
