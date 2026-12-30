# SEO metadata generation

This document describes how the Nuxt frontend consumes SEO metadata and where
fallbacks are still generated locally.

## Product pages

Product pages use backend data as the source of truth for user-facing SEO
metadata. The `ProductNamesDto` contract exposes:

- `metaTitle`: backend-computed SERP title.
- `metaDescription`: backend-computed meta description.
- `ogTitle`: stored Open Graph title (still in the contract, not read by the
  product page).
- `ogDescription`: stored Open Graph description (still in the contract, not
  read by the product page).

The product page does not read `ogTitle` or `ogDescription`: `og:title` and
`og:description` repeat the served `<title>` and meta description, fallbacks
included (GOU-4818). Stored Open Graph texts were stale and sometimes corrupted.

The frontend keeps local product templates only as resilience fallbacks when a
legacy API response or partially populated product does not contain `metaTitle`
or `metaDescription`. New product title improvements should be implemented in
`front-api`, not in `ProductPage.vue`.

### Title, description and H1 (GOU-1181)

`front-api` `ProductSeoMetaService` is the single source of truth for the
product `<title>` and meta description; the page renders them as-is.

- **Title**, at most 60 characters, never cut by an ellipsis:
  `<Brand> <Model> : <type> <key features> - avis, prix et impact` (the dash
  before the suffix is an en dash, U+2013). The type is
  `i18n.{language}.productType` of the vertical (`lave-vaisselle`; `Kühlschrank`,
  whose URL says `kuehlschrank`, GOU-5356), the
  features come from the vertical `popularAttributes` that carry a unit or a
  suffix (`8 kg`, `44 dB`). The manufacturer reference number some sources
  append to the model (`E62LB200S 911572124`) is removed, and brands written in
  capitals are title-cased (`ELECTROLUX` → `Electrolux`, acronyms such as `LG`
  are kept). A feature the label already shows is not repeated: `Samsung Galaxy
A57 128 Go : smartphone`, never `smartphone 128 Go`. Drop order when too long
  (GOU-4775): colour of the label, features from the last, long suffix for the
  short one (`- prix et impact`, EN `- prices and impact`), suffix last. Without
  suffix the colour comes back when it fits, to tell the variants apart
  (`Xiaomi Redmi Note 15 Pro 5G 256 Go Noir : smartphone`). The type is only
  left out when even `<label> : <type>` is too long. Examples:
  `Electrolux E62LB200S : lave-vaisselle - avis, prix et impact`,
  `Thomson CTH337NFWH : réfrigérateur - avis, prix et impact`,
  `Motorola Edge 50 Neo 5G 256 Go : smartphone - prix et impact`.
- **Description**, at most 160 characters: impact score out of 20 (`13,8/20`
  in French, `13.8/20` in English), key features and the price range of the
  offers summarised by the JSON-LD `AggregateOffer`: the offers of the headline
  offer's condition bucket (`OfferFreshnessService.priceRangeOffers`, mirror of
  `selectAggregatedOffers` in `app/utils/product-jsonld.ts`, GOU-4562 and GOU-4775), so
  the meta and `lowPrice`/`highPrice` agree
  (`prix de 412,99 à 479 €`). A missing score, feature or offer is omitted,
  never invented; facts are dropped from the end when too long. It closes on
  `Comparez les offres sur Nudger.` only with a fresh offer; without offer, on
  `Historique de prix et Impact Score sur Nudger.` when the product has a
  current ImpactScore, and on nothing otherwise (GOU-2705).
- **Robots**: `noindex, follow` for a product without vertical or whose
  `base.indexable` is `false` (the sitemap rule of the edition: see
  [Indexing rules](./internationalisation.md#indexing-rules-gou-2696)); `noindex, nofollow` for a hidden vertical
  (`app/utils/seo/product-robots.ts`). A page that is not the master of its
  duplicate group (`base.duplicateGroup.master` false) is never `noindex`.
- **Canonical**: `fullSlug`, except for a duplicate page canonicalised to its
  master page: `<link rel="canonical">` and `og:url` then point to
  `base.duplicateGroup.masterFullSlug`, and the master page lists the other
  GTINs under the hero (`ProductAlternativeGtins`). In a vertical whose near
  models are on, front-api only lists the GTINs proven to be the same product,
  maybe none; the canonical does not change (GOU-5754). front-api only sends the
  group in a vertical that enables `masterCanonical` (GOU-2733, see
  `docs/architecture/duplicate-product-pages.md`).
- **H1**: `names.pageTitle` (brand and model, without manufacturer reference),
  rendered once by `ProductHero` (`title-tag="h1"`), without the vertical plural
  prefix, on mobile and desktop. A model that does not name the product gives
  way to `Brand CommercialName Capacity` in the H1, card name and title: an
  Apple regulatory number (`A3094`, always), or a technical reference
  (`SM-A175F/DSB`) in the verticals of `front.commercial-name.enabled-verticals`
  (GOU-3016, `smartphones` since GOU-3793; `4G`/`5G` kept when the offers agree, GOU-3024;
  see front-api `README.md`). For the brands of
  `front.commercial-name.reference-suffix-brands` (`samsung` since
  GOU-3793), the H1 and title end with the reference
  (`Samsung Galaxy A57 128 Go SM-A576B/DS`, GOU-3792); the card name stays short.

### Factual summary (GOU-2802)

`names.factualSummary.paragraphs`, built by front-api from the product data (see
front-api `README.md`, "Factual product summary"), is rendered by
`ProductFactualSummary` in the "Description" card (`h2`) right under the hero, in
the server HTML (no `ClientOnly`, no lazy loading), one `<p>` per paragraph
(GOU-5104). front-api returns no summary
when the vertical flag `factualSummary.enabled` is off, or when fewer than 3
facts are known.

The page has one "Description" block at most (GOU-5105): the Nudger text when
there is one, otherwise the merchant descriptions, one tab per source
(`ProductDescriptionsPanel`), otherwise nothing. Merchants write in French:
front-api sends their descriptions to the French editions only (GOU-5356). The merchant descriptions feed
neither the JSON-LD nor the meta description.

### Alternatives

`ProductAlternatives` fetches its default selection through `useAsyncData`
(key: vertical, GTIN and active filters), so the alternative product cards and
their `<a href>` links are in the SSR HTML and crawlable. Toggling a filter chip
changes the key and refetches on the client.

When the initial search returns fewer than 3 alternatives (current product
excluded), the default filters are relaxed in a fixed order, stopping as soon as
3 are found: (1) all popular-attribute filters, (2) the price, (3) the
ecoscore, i.e. no filter at all. The vertical is never changed and a category
with fewer than 3 other products shows what exists; the "best product" message
only appears when there is none. The chips show the filter set actually
applied. After the first chip click there is no automatic relaxation. All steps
run inside the same `useAsyncData` handler (one SSR payload, no refetch on
hydration), so the links stay in the server HTML (GOU-1215).

## Category pages

Category and sub-category pages resolve SEO metadata from backend category DTOs
with visible content as the fallback chain. The shared resolver is
`app/utils/seo/category-meta.ts`.

Resolution order:

1. sub-category SEO/Open Graph fields;
2. sub-category visible title or description;
3. vertical SEO/Open Graph fields;
4. vertical visible title or description;
5. site name for empty titles.

Markdown is stripped from descriptions before writing meta tags.

## Static and editorial pages

Static pages, documentation pages, blog pages and CMS/XWiki pages still provide
metadata from localized frontend resources or their dedicated content APIs. They
should use shared helpers such as `PageHeader`/`useHeaderSeo` where possible and
avoid duplicating canonical, Open Graph and JSON-LD boilerplate.

`useHeaderSeo` registers its title, description, Open Graph and canonical tags
with `tagPriority: 'low'`: they are fallbacks. A page that declares its own
`useSeoMeta`/`useHead` values keeps them, even though `PageHeader` is a child
component whose head entry would otherwise win the deduplication. An empty
header description is omitted instead of rendering an empty meta tag.

## hreflang

A static page has its links without any code; a page with data calls `useHreflang`. See
[Internationalisation](./internationalisation.md#hreflang).

## Canonical URLs

Shared header SEO canonical URLs use the request origin and pathname only,
without trailing slash (`/opendata/gtin/` declares `/opendata/gtin`). Query
parameters and fragments are intentionally dropped unless a page implements its
own explicit canonical URL for indexable query states.

A page canonical built with `resolveLocalizedRoutePath` must name a route of
`LOCALIZED_ROUTE_PATHS`; for other file-based routes (for example
`opendata-gtin`) use `useLocalePath()`, otherwise the helper falls back to
`/<route-name>`, a 404 path.

Product pages reached through a legacy or stale URL (`/{gtin}-{slug}` without
category, or an outdated slug) answer a 301 to the product `fullSlug`. The
front-api builds `fullSlug` with `ProductCanonicalUrl` (`model` module), the
same method the ui uses for the product sitemap, see
[sitemap-generation.md](sitemap-generation.md).

## Rules for future changes

- Backend metadata wins over frontend-generated strings.
- Frontend fallbacks should be small, explicit and documented near their use.
- Twitter-specific tags are not allowed.
- Open Graph fields should be set together with title, description, URL and
  image when available.
