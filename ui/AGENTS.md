# UI Module - Legacy, resource server only

> **Status**: the server-rendered UI is gone; the site is the [frontend](../frontend) (Nuxt).
> **Action**: do not add pages or features here. For UI work, see
> [frontend/AGENTS.md](../frontend/AGENTS.md).

This module is part of the open4goods multi-module Maven project. It is still
built and deployed (`ui-latest.jar`, port 8082) because it does three jobs:

1. **static.nudger.fr resources.** `ResourceController` serves the cached
   product images, PDFs and videos from `/opt/open4goods/.cached`, plus the
   legacy `/images/marques` shape. `ImageResizeInterceptor` produces the resized `.webp` variants.
   With `web-config.web-authentication: true` (beta), `GET /images/**`,
   `/videos/**` and `/pdfs/**` stay anonymous for the front's IPX; every other
   route needs authentication (`WebSecurityConfig`, GOU-4034).
   `robots.txt` opens `/images/` to the Google crawlers only, everything else
   is closed: Google refuses the product pages of the CSS API when it cannot
   read their images (GOU-4536).
2. **Sitemaps.** `SitemapGenerationService` writes
   `/opt/open4goods/sitemap/{lang}/*.xml` daily; the Nuxt containers mount and
   serve that folder. One folder per key of `namings.base-urls` (ADR 0025): the language of an edition (`fr`, `de`), or its tag for
   a second edition of a language (`fr-BE`). The names are those of `EDITION_SITEMAP_FOLDERS` in the frontend;
   a key without edition fails the run. `de` lists only the pages written in German, and its products by the rule of
   the edition: `sitemap-index-rules.de-AT` (`offer-or-score` or `offer-and-score`, the default), which must equal
   `front.editions.de-AT.index-rule` of front-api. The guides of a category are in the sitemap of their own edition
   (`VerticalConfig.guides(edition)`), so `fr-BE` has none.
   `fr-BE` follows the same rules as `de`.
   `impactscore.brand-reliability-verticals` must equal the value of the api, profile by profile
   (`BrandCriteriaVerticalsParityTest` of front-api): it changes the `methodologyRevision` that decides which pages
   without offer are listed, before version 3 (GOU-5922, GOU-5967).
   A product page's `lastmod` is its last visible change, from the state of the previous generation in
   `sitemap-state/{lang}.tsv` (GOU-5590, `frontend/docs/sitemap-generation.md`).
   `IndexNowService` sends the changed, entered and exited pages of `https://nudger.fr` to IndexNow after a generation,
   when `indexnow.enabled` is true (default false; GOU-5591, `docs/operations/indexnow-product-pages.md`).
3. **Open data redirect.** `OpenDataController` answers
   `/opendata/{gtin,isbn}-open-data.zip` (301 to
   `open-data-config.redirect-base-url` when set).

There are no templates, views or i18n bundles any more: a controller returns
data, never a view.

## Technology

- Java 21
- Spring Boot 4

## Directory structure

- `src/main/java` - resource controllers, sitemap job, configuration
- `src/main/resources` - configuration and the few static files
  (`favicon.ico`, `robots.txt`, `icons/no-image.png`)
- `src/test/java` - unit tests

## Open data

`ui` neither generates nor serves an open data file and does not depend on `services/opendata` (GOU-2290).
`OpenDataController` only answers `GET`/`HEAD` on `/opendata/{gtin,isbn}-open-data.zip` with a 301 to
`{open-data-config.redirect-base-url}/{name}` (`OpenDataRedirectProperties`), or 404 when that property is empty.
Do not add a file stream back: see [docs/architecture/opendata.md](../docs/architecture/opendata.md).

## Build and test this module only

From this directory:

```bash
mvn --offline clean install
```

Run only the tests with:

```bash
mvn --offline test
```

From the repository root you can also execute:

```bash
mvn --offline -pl ui -am clean install
```
