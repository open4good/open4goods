# Sitemap generation guide

This project uses the `@nuxtjs/sitemap` module to expose domain-aware XML
sitemaps for every hostname defined in
[`shared/utils/editions.ts`](../shared/utils/editions.ts).
This document explains how the sitemap index is produced, how the additional
sitemap files are configured per edition, and what to update when a new
locale or section needs to be published.

## How the sitemap is built

1. `nuxt.config.ts` enables the `@nuxtjs/sitemap` module and registers the main
   routes sitemap under the `main-pages` key. Raw app-source discovery is
   disabled for this sitemap so canonical output does not mix source paths such
   as `/team` with French production paths such as `/equipe`. The Nitro plugin in
   [`server/plugins/sitemap-main-pages.ts`](../server/plugins/sitemap-main-pages.ts)
   ensures the main marketing pages are always emitted for the requested
   domain language. It scans the static pages under `app/pages` (skipping
   auth/contrib flows and other dynamic routes) and merges them with the
   localized wiki routes defined in
   [`shared/utils/localized-routes.ts`](../shared/utils/localized-routes.ts).
   `/questions` and its sub-pages are never listed there: only the
   question-pages sitemap emits them, when `questionsEnabled` is on (GOU-3463).
   The brand pages `/marques/<slug>` are listed by the brand-pages sitemap only
   ([`server/plugins/sitemap-brands.ts`](../server/plugins/sitemap-brands.ts),
   GOU-4663), read from front-api `GET /brands/slugs`. When front-api
   fails it answers 503 rather than an empty sitemap, and the module cache keeps
   the last good version.
   This keeps the list self-updating as new marketing sections are added
   without editing the plugin.
2. The Nitro plugin in
   [`server/plugins/sitemap-index.ts`](../server/plugins/sitemap-index.ts)
   listens to the `sitemap:index-resolved` hook. For each request it
   determines the edition via
   [`getEditionFromHostname`](../shared/utils/editions.ts) and
   appends any configured extra sitemap file paths for that edition to the
   index. The plugin reads a server-only runtime configuration map so the
   additional file list never leaks to the client bundle.
3. Server-side helpers in
   [`server/utils/sitemap-local-files.ts`](../server/utils/sitemap-local-files.ts)
   normalise the runtime configuration and return the deduplicated list of
   local sitemap files to append.

## Hosts and editions

The host of the request gives the edition, which selects the files. The host map is configuration
(`NUXT_PUBLIC_EDITION_HOSTS`): see [Internationalisation](./internationalisation.md#host-map).

- `server/plugins/edition-hosts.ts` gives the origin of the edition to `nuxt-site-config`, which writes the URLs.
- `main-pages.xml` lists the slugs of the edition, without the pages written for other editions. The blog, brand and question
  sitemaps are in the index of `fr-FR` only.
- `server/middleware/edition-sitemaps.ts` answers 404 for the files of another edition and for every sitemap of a
  [closed edition](./internationalisation.md#open-or-close-an-edition).

## Additional sitemap files per edition

Additional sitemap entries are declared in the server-only `runtimeConfig`
under the `sitemapLocalFiles` key defined in
[`nuxt.config.ts`](../nuxt.config.ts). Each key is the sitemap folder of an
edition (`EDITION_SITEMAP_FOLDERS` in
[`shared/utils/sitemap-config.ts`](../shared/utils/sitemap-config.ts)): `fr` for `fr-FR`, `de` for `de-AT`, and
the tag of the edition for a second edition of a language (`fr-BE`), so that two
editions never share a file. It maps to an explicit list of XML files on disk. For example, the defaults currently ship with:

```ts
runtimeConfig: {
  // ...
  sitemapLocalFiles: {
    fr: [
      '/opt/open4goods/sitemap/fr/category-pages.xml',
      '/opt/open4goods/sitemap/fr/product-pages.xml',
    ],
    de: [
      '/opt/open4goods/sitemap/de/category-pages.xml',
      '/opt/open4goods/sitemap/de/product-pages.xml',
    ],
    'fr-BE': [
      '/opt/open4goods/sitemap/fr-BE/category-pages.xml',
      '/opt/open4goods/sitemap/fr-BE/product-pages.xml',
    ],
  },
  // ...
}
```

`guides.xml` is not listed: the ui only writes it for non-vertical guides
under `verticals/src/main/resources/guides/default/`, which holds none, so the
entry pointed to a 404 (GOU-1366). Add it back with the first default guide.
A file that does not exist yet is not announced.

To add or override entries for another edition, extend this map with the folder
of the edition and provide the list of file paths. Because the configuration
is server-only, the paths remain private while still being appended to the
rendered sitemap index. Requests for these entries are served through the Nitro
route at `/sitemap/<folder>/<fileName>.xml`, which streams the matching
local file without exposing the underlying filesystem path.

## Product and category files (ui generation)

The XML files listed in `sitemapLocalFiles` are written by
`SitemapGenerationService` in the `ui` module, under
`<rootFolder>/sitemap/<folder>/` (one folder per `namings.base-urls` key;
prod only configures `fr`).

- **Canonical rule.** Each product URL is the language base URL followed by
  `ProductCanonicalUrl.fullSlug(product, vertical, domainLanguage)` from the
  `model` module: `/<verticalHomeUrl>/<names.url>`, or `/<names.url>` for a
  product without vertical. The front-api `ProductDto.fullSlug` calls the same
  method, and `ProductPage.vue` 301-redirects every other path to it and uses
  it as `rel=canonical`, so a listed URL answers 200 without redirect. The
  rule never depends on the request locale.
- **Selection.** Products of enabled verticals only (pages of a disabled
  vertical are `noindex`, products without vertical are not listed), not
  `excluded`, and indexable: an active offer (timestamp no older than 2 days)
  **or** an impact score of the vertical's current methodology (decision D2,
  GOU-2705). Outside `fr-FR`, both are needed, with an offer of the market of
  the edition; `sitemap-index-rules.<edition>` of the ui relaxes it
  (`offer-or-score`), as does its front-api counterpart: change both together.
  `ProductIndexability` (`model` module) is the single rule: the
  sitemap applies it to each exported product, and the front-api exposes it as
  `base.indexable`, which `ProductPage.vue` turns into `noindex, follow` when
  `false`. `ProductRepository.exportVerticalForSitemap` is only a pre-filter.
  Before D2, a duplicate page canonicalised to its master page is left out in
  a vertical whose `masterCanonical.enabled` is `true`
  (`ProductDuplicateGroups`, GOU-2733,
  `docs/architecture/duplicate-product-pages.md`). The ui stats log
  (`logs/stats-sitemap.log`) records the URL count per vertical and the
  duplicate pages left out.
- **`lastmod`** of a product page is the date of its last change a visitor
  sees, omitted when unknown (GOU-5590). It is not the product `lastChange`,
  which moves with every reading of the offers. Each generation computes a
  fingerprint per page (`ProductPageFingerprint`), one digest per group: title,
  shown attributes (not excluded by the vertical), texts, main image, impact
  score as the page shows it (on 20, one decimal, as `ProductPage.vue`) and
  whether an active offer exists on the edition's market. Prices, offer count,
  technical dates, list order, the raw score and hidden attributes do not
  count. The fingerprints are compared with those of the previous generation,
  kept in `{rootFolder}/sitemap-state/{lang}.tsv` (`SitemapLastModState`, not
  served, written atomically after the sitemap, never after a failed export):
  - without a state, or with an unreadable one, the pages are recorded
    without date, so without `lastmod`;
  - a changed group dates the page of the generation; a page new to the
    sitemap is dated of the generation; a page that left is remembered 90
    days and keeps its date when it comes back unchanged;
  - a state of another fingerprint version keeps its dates, the digests are
    recomputed;
  - when more than 20 % of the listed pages of a vertical (10 at least) leave
    at once, the previous state of that vertical is kept, logged at ERROR, for
    3 generations at most.

  `logs/stats-sitemap.log` records, per vertical, the pages changed per group,
  entered and exited. `SitemapGenerationService.getLastGenerationChanges()`
  exposes the changed, entered and exited URLs of the last generation
  (`SitemapGenerationChanges`). `IndexNowService` sends them to IndexNow, off
  by default ([runbook](../../docs/operations/indexnow-product-pages.md)).
  Reverting removes the use of the state file, which can then be deleted.
  In `category-pages.xml`, the vertical home and sub-category
  pages carry the latest visible change of the vertical's products, none
  while no date is known; a guide
  carries the `updatedAt` of its front matter (`date` when absent) and no
  `lastmod` without a date; the `/ecoscore` and editorial pages carry none, as
  their content does not follow the products (GOU-4453).
- **Frequency.** Five minutes after the ui starts, then every 24 hours. An
  admin can also trigger it with `GET /sitemap` on the ui.
- **Atomic write.** Each file is written to `.<name>.tmp` in the same folder,
  then moved over the previous file, so Nitro never streams a partial file. A
  file whose generation fails keeps its previous version.
- **Monitoring.** A failure is logged at ERROR (ui log and
  `logs/stats-sitemap.log`) and counted in the `sitemap.generation` metric with
  `result=failure`. `sitemap.generation.last.success` gives the epoch second of
  the last fully successful run and `sitemap.product.urls{language}` the number
  of product URLs written. Read them on the ui actuator, for example
  `/actuator/metrics/sitemap.generation.last.success`.

## Checking a published sitemap

`scripts/sample_sitemap_urls.py` samples URLs from a sitemap. With `--check`
it requests each sampled URL without following redirects and fails unless it
answers 200 with a `rel=canonical` equal to the URL; `--max-lastmod-age-hours`
also requires a recent `lastmod`. Requests are sequential (`--delay`, 1 s by
default) and a 403 or 429 stops the run.

```bash
python3 scripts/sample_sitemap_urls.py \
  --sitemap https://beta.nudger.fr/sitemap/fr/product-pages.xml \
  --n 200 --check --max-lastmod-age-hours 48
```

Beta is protected: export `BETA_ACCESS_TOKEN` (sent as the
`X-Nudger-Beta-Access` header) and/or
`SITEMAP_SAMPLER_BASIC_AUTH=user:password` before running the script (the
values are sent on every request and never printed). The beta no longer
accepts Basic auth (GOU-3905): use the token there. The CSS search check
`scripts/diagnostics/css_search_check.py` reads `BETA_ACCESS_TOKEN` too. The URLs of a sitemap come
from the ui `namings.base-urls`, so on beta they must start with
`https://beta.nudger.fr/` for the check to test beta.

The exit code is 0 when every URL passes, 1 when one fails (each failure is
printed with its reason), 2 when the site refused the requests. Without
`--check`, `--out <file>` only writes the sample, as before.

## Testing changes

The sitemaps are rendered at request time by the Nitro server: no build step
writes them. After updating the configuration, run the usual quality gates,
then check the built bundle, which must serve the index, `main-pages` and
`blog-posts` without front-api:

```bash
pnpm lint
pnpm test
pnpm build
scripts/check-standalone-output.sh
```

You can also preview the generated XML locally by running `pnpm dev` and
navigating to `http://localhost:3000/sitemap/index.xml` with different `Host`
headers that correspond to the hosts of `NUXT_PUBLIC_EDITION_HOSTS`.

## Troubleshooting

- **Missing domains in the index:** confirm the hostname is declared in
  `NUXT_PUBLIC_EDITION_HOSTS` and that DNS or your local `/etc/hosts` routes it
  to the development server.
- **Unexpected origin in generated URLs:** pass the desired origin through the
  `NUXT_PUBLIC_SITE_URL` environment variable or test with the `Host` header that
  mirrors production. The helper normalises the protocol automatically for
  local (`http`) vs. public (`https`) hosts.
- **Duplicate entries:** the plugin deduplicates sitemap URLs before pushing
  them to the index. If duplicates persist, ensure the strings match exactly
  (including trailing slashes).
