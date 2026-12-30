# Frontend internationalisation

## Overview

The host of a request gives its **edition** ([ADR 0025](../../docs/adr/0025-market-and-edition.md)): one market and one
language, named by a BCP 47 tag (`fr-FR`, `de-AT`, `fr-BE`). [`shared/utils/editions.ts`](../shared/utils/editions.ts) holds the
closed list of the editions, the same as `Edition` in front-api. The hosts are not in the code: they are configuration.

| Need                                   | Function                           |
| -------------------------------------- | ---------------------------------- |
| Edition of a request in a server route | `resolveEdition(rawHost)`          |
| Edition in a page or a sitemap, no log | `getEditionFromHostname(hostname)` |
| Language of the texts (`fr`, `de`)     | `getEditionLanguage(edition)`      |
| Public origin (`https://nudger.fr`)    | `getEditionOrigin(edition)`        |
| Amazon store of the market             | `AMAZON_MARKETPLACES[edition]`     |
| Currency of the market, on the server  | `getEditionCurrency(edition)`      |
| Currency of the market, in a component | `useMarketCurrency()`              |
| Day in the language of a locale        | `formatLocalizedDay(date, locale)` |

The services of `shared/api-client/services` take the edition and send it to front-api as is. The routing strategy is
`no_prefix`: the path does not carry the edition today, and the browser cannot choose it: only the host does. The second
language of a domain will be a path prefix (`nudger.be/nl/`), [decided but not coded](#second-language-of-a-domain).

## Localised route slugs

The slugs of the pages are translated (ADR 0025, D16). `LOCALIZED_ROUTE_PATHS` in
[`shared/utils/localized-routes.ts`](../shared/utils/localized-routes.ts) gives the path of each such page per edition;
everything else is derived from it:

- `nuxt.config.ts` gives the table to `@nuxtjs/i18n` (`buildI18nPagesConfig()`, `customRoutes: 'config'`), which
  registers one route per page and locale (`search___fr-FR`, `search___de-AT`, `search___fr-BE`).
- `app/router.options.ts` keeps the routes of the edition of the host. So `/suche` is a 404 on nudger.fr and
  `/rechercher` is a 404 on nudger.at: no page has two addresses.
- The links, the canonical URLs, the `noindex` prefixes, `robots.txt`, the redirects of the trailing slash, the
  sitemaps and the page types of the analytics read the same table.

Rules:

- **A French path never changes**: it is indexed (D15).
- Two editions of a language have the same paths: `/rechercher` on nudger.fr and on nudger.be.
- A page that is not in the table (`/blog`, `/guides`, `/opendata`, `/impact-score`) has the same path in every edition.
- Never write a path of the table in a component. Use `resolveLocalizedRoutePath(routeName, locale, params?)`; it encodes
  the parameters. The ecoscore page of a category has its own helper, `resolveEcoscorePath(verticalHomeUrl, locale)`,
  and the questions have `buildQuestionPagePath` and `buildQuestionHubPath`.
- The slug of a category can hold any letter (`/kühlschränke`): use `CATEGORY_SLUG_PATTERN` of
  [`shared/utils/slug-patterns.ts`](../shared/utils/slug-patterns.ts), not `[a-z-]+`.

To translate the slug of a page, add its route name (`pages/team.vue` → `team`) to `LOCALIZED_ROUTE_PATHS` with one path
per edition; TypeScript refuses a missing one.

## Editions (ADR 0025, GOU-4363)

SEO decision D4 (GOU-2696), which retired the English locale, is **abolished** (decision of 2026-12-17): English is
a public target again, on its own national domain. The target model is [ADR 0025](../../docs/adr/0025-market-and-edition.md):
an **edition** is a market plus a language (`fr-FR`, `de-AT`, `fr-BE`, later `en-IE`), one national domain per country.
Only `fr-FR` is open today.

- D4 removed the `en-US` locale, the English domains in `site.config.ts`, the `default/*.xml` local sitemaps and
  every `hreflang` alternate. That hreflang was wrong (alternates built on the request origin, pointing at French
  pages or 404s): it is redone as ADR 0025 section 7 says, not restored.
- A page emits an `hreflang` alternate only if the page exists and is indexable in the other edition; alternates
  are reciprocal, `x-default` points to `fr-FR`. Pages emit none until a second edition is live: see
  [hreflang](#hreflang).
- No silent fallback to another language: a page untranslated in an edition is `noindex`, out of the sitemap and
  without hreflang; a key-parity test of the catalogues blocks the merge (see [Catalogues](#catalogues)).
- `i18n/locales/en-US.*` is kept for the English edition. nudger.com is not owned: it is not an edition.

## Indexing rules (GOU-2696)

- Internal tools and developer docs (`NOINDEX_PATH_PREFIXES` in `shared/utils/sitemap-config.ts`) and the search page (`/rechercher`, `/suche`) with any query carry `noindex, follow` (plugin `app/plugins/noindex-routes.ts`) and are filtered out of `main-pages.xml`.
- Product pages: invalid GTIN (all zeros, wrong check digit) answers 404; no vertical, or `base.indexable` false, means
  `noindex, follow`. The rule depends on the edition (GOU-2705, GOU-4382): `fr-FR` needs an active offer **or** a current
  ImpactScore, another edition an active offer **in its market and** a current ImpactScore.
- A page written for some editions only (`PAGE_EDITIONS` in `shared/utils/edition-indexing.ts`: blog, guides, brands,
  questions, legal texts, releases) is `noindex, follow` in the others, out of the sitemap and without hreflang. The list
  names the editions of each page: a page about the French market is not for `fr-BE`, although it is in French. To give
  one of them to an edition, write its version, then add the edition to the list.
- The editorial texts of a category (hub intro, sub-category texts) are shared by the editions of a language: a link to
  a page that the edition does not have is shown as plain text (`shared/utils/editorial-links.ts`, GOU-5368).
- A category or sub-category without its texts in the language of the edition follows the same rule.
- A backend failure during SSR (product, category, vertical detail) answers 503 with `Retry-After`, never a 200 banner nor a noindex.
- A failure during the hydration never replaces a page rendered in 200 by `error.vue`: a static copy of the server HTML
  stays and a toast is shown (`app/plugins/client-error-toast.client.ts`, GOU-5437). A later in-app navigation to an
  unknown page shows `error.vue`.
- `/api/*` answers `X-Robots-Tag: noindex`.

## hreflang

`buildHreflangLinks` ([`shared/utils/hreflang.ts`](../shared/utils/hreflang.ts)) is the only place that builds the links.
It takes the path of the page in each edition and leaves out an edition that is closed or has no host; the domains come
from the [host map](#host-map). Each edition computes the same list, so the links are reciprocal.

| Page                                        | Source of the paths                                                           |
| ------------------------------------------- | ----------------------------------------------------------------------------- |
| Static page                                 | the table of the slugs, by `app/plugins/hreflang.server.ts`: nothing to write |
| Product, category, methodology page         | `alternates` of front-api, by `useHreflang` in the page                       |
| Sub-category, `?page=N`, other dynamic page | none                                                                          |

`tests/ci/edition-indexing.spec.ts` renders the pages of the three editions on the production build and gives them to
`tests/ci/hreflang-validator.ts`: links in return, codes of the editions, absolute URLs, canonical, `x-default`. Add there
a page whose links come from a new source.

## Open or close an edition

Every edition but `fr-FR` is **closed** until its environment opens it. A closed edition is served, but:

- every answer has `X-Robots-Tag: noindex, follow` and every page the same robots meta;
- its sitemaps answer 404 and `robots.txt` announces none, but does not forbid the crawl: a crawler must read the
  `noindex`;
- no other edition links to it.

Three switches, read at start, without a new build. As long as one of the first two is closed, no link of the site goes
to a product or a category of the edition; the third is the only one the MCP server reads:

| Module     | Setting                                                                                          |
| ---------- | ------------------------------------------------------------------------------------------------ |
| front-api  | `front.editions.<edition>.*` ([README](../../front-api/README.md))                               |
| Nuxt       | `NUXT_PUBLIC_EDITION_STATUSES=de-AT=live,fr-BE=noindex` (`noindex` closes; pairs, comma between) |
| mcp-server | `mcp.edition-base-urls.<edition>`: public address ([README](../../mcp-server/README.md#editions)) |

To open: front-api, then the sitemap files of `ui` (`namings.base-urls.<folder>`: `de`, `fr-BE`,
[Sitemap generation](./sitemap-generation.md)), then Nuxt, then mcp-server once the pages are indexed (ADR 0022, amendment
of 2026-12-30). To close: mcp-server, then Nuxt. A wrong value stops the start. An edition in a new language also needs
the texts of mcp-server: without them, its address leaves it closed there.

## Host map

`NUXT_PUBLIC_EDITION_HOSTS` lists `host=edition` pairs separated by commas, without protocol nor port:

```
NUXT_PUBLIC_EDITION_HOSTS=beta.nudger.fr=fr-FR,localhost=fr-FR,127.0.0.1=fr-FR
```

- It is read **when the server starts** (plugins `server/plugins/edition-hosts.ts` and `app/plugins/edition-hosts.ts`):
  one build serves every environment. Without it, the map of `nuxt.config.ts` applies: `nudger.fr` and the local hosts.
- It replaces the whole default map. The **first host of an edition is its main domain**: `getEditionOrigin` gives it to
  the JSON-LD of the product pages.
- A wrong pair (unknown edition, missing `=`) stops the start with an error.
- An unknown host is served as `fr-FR`, with one warning per host in the server log. This is a routing default: a text
  missing in the language of an edition is returned as missing, never replaced by the French one.
- To try another edition on your computer: `NUXT_PUBLIC_EDITION_HOSTS=nudger.fr=fr-FR,localhost=de-AT pnpm dev`.

The locale of a page comes from the same map. `@nuxtjs/i18n` only knows neutral domains from the build
(`fr-fr.edition.invalid`); for each request, `server/plugins/edition-hosts.ts` writes the edition of the host in the
runtime config of the module, which the browser then reads in the page.

`de-AT` has its routes and its catalogue is at parity, but its content (step 6 of [Add an edition](#add-an-edition)) is
not ready: do not map a public host to it yet. A missing text shows its key, never French nor English.

`fr-BE` has its routes and its texts, but neither its offers (GOU-5237) nor its legal pages (GOU-5240): do not map a
public host to it either.

## Per-host settings

Everything below follows the host of the request; nothing depends on the build. A setting with texts is typed
`Record<Edition, ...>`: TypeScript refuses an edition without its texts.

| Setting                                          | Source                                                                  |
| ------------------------------------------------ | ----------------------------------------------------------------------- |
| `<html lang>` (`fr-FR`), `og:locale` (`fr_FR`)   | `app/plugins/edition-head.server.ts`, error pages too                   |
| `inLanguage` of the JSON-LD                      | the locale of the page                                                  |
| `robots.txt`: closed paths, `Sitemap:`           | `server/routes/robots.txt.get.ts`                                       |
| Sitemaps: origin, pages, local files             | [Sitemap generation](./sitemap-generation.md#hosts-and-editions)        |
| `llms.txt`                                       | `server/routes/llms.txt.ts`: French file, 404 outside `fr-FR`           |
| PWA manifest                                     | `app/public/site*.webmanifest`, `getEditionManifestPath`                |
| Offline page                                     | `shared/utils/offline-page.ts`                                          |
| `/search`, former English address                | `server/routes/search.ts`: 301 to the search page of the edition        |
| Plausible site                                   | `applyEditionToPlausibleConfig`, see below                              |
| Bot guard of Plausible: language of a visitor    | `app/plugins/plausible-guard.client.ts`                                 |
| Return-visit date in the browser: off on `de-AT` | `app/plugins/plausible-return-visit.client.ts`                          |
| Amazon store: referrer policy, recorded merchant | `shared/utils/amazon-marketplaces.ts`                                   |
| Refusal and gateway page of `/contrib/`          | `server/utils/affiliation-redirect.ts`, `contrib-navigation-gateway.ts` |
| Tax and delivery line near the prices: `de-AT`   | `app/components/shared/ui/PriceTaxNotice.vue`                           |
| Blog posts: pages, tags, RSS, sitemap            | `language` of the post (`server/utils/blog-content.ts`)                 |

**Plausible**: one site per domain. `fr-FR` keeps the site of the configuration, on beta too; another edition is counted
under its main domain, so its site must exist in Plausible before the opening.

`tests/ci/edition-hosts.spec.ts` checks these settings on the production build, with `nudger.at` mapped to `de-AT` and
`nudger.be` to `fr-BE`.

## Add an edition

Example: `de-AT` on nudger.at. The order matters: the public host comes last. For a second edition of a language
(`fr-BE`), three steps differ: see [below](#second-edition-of-a-language).

1. **Edition**: add it to `Edition` in front-api and to `EDITIONS` in `shared/utils/editions.ts` (language,
   currency).
2. **Texts typed per edition**: `pnpm typecheck` then lists what is missing: slugs (`LOCALIZED_ROUTE_PATHS`), offline
   page, `/contrib/` refusal and gateway, Amazon store, folder of the sitemap files (`EDITION_SITEMAP_FOLDERS`). The refusal is a status message: ASCII only.
3. **Catalogue**: follow [Relationship with content bundles](#relationship-with-content-bundles), with the locale under
   `frontend_in_translation`.
4. **Manifest**: add `app/public/site.<edition>.webmanifest`, in the language of the edition only, and its cache rule in
   `app/public/_headers`.
5. **Test edition**: start it on a local host, `NUXT_PUBLIC_EDITION_HOSTS=nudger.fr=fr-FR,localhost=de-AT pnpm dev`, and
   add its host to `playwright.ci.config.ts` and its settings to `tests/ci/edition-hosts.spec.ts`. A key shown in place
   of a text is normal at this step; a French or English text is a defect.
6. **Content**: blog posts, guides, category hubs and legal texts in the language of the edition. What does not exist
   stays absent.
7. **Parity**: translate the catalogue, then move the locale to `frontend` in `managed-locales.yml`: its parity blocks
   the merge from then on.
8. **Outside the code**: Plausible site, Amazon account of the store, DNS, TLS certificate, reverse proxy, Search
   Console.
9. **Opening**: map the beta host, check it, then map the public host in `NUXT_PUBLIC_EDITION_HOSTS` of the environment,
   main domain first, and restart. The edition is online, `noindex`. To go back, remove the pair: the host is served as
   `fr-FR` again.
10. **Indexing**: [open the edition](#open-or-close-an-edition).

### Second edition of a language

`fr-BE` copies no French text (ADR 0025, section 3). What changes in the steps above:

- **Texts typed per edition** (step 2): same slugs as `fr-FR`. The sitemap folder is the tag of the edition (`fr-BE`),
  since `fr` belongs to `fr-FR`.
- **Catalogue** (steps 3 and 7): `fr-BE.json` holds only the texts that depend on the market. `nuxt.config.ts` loads both
  (`files: ['fr-FR.ts', 'fr-BE.ts']`): the second one wins. It is listed under `overlays` in `managed-locales.yml`.
- **Content** (step 6): a page about the French market stays out of the edition (`PAGE_EDITIONS`) until it has its own
  version.

### Second language of a domain

Target of ADR 0025, section 2 (decision of 2026-12-29), **not in the code**: today the host alone gives the edition.

- The edition comes from the host and the start of the path: `nudger.be/nl/` for `nl-BE`, `nudger.fr/br/` for `br-FR` (about
  ten pages, no product nor category page). The main language keeps its addresses, without prefix.
- `no_prefix` stays: the prefixed paths go in `LOCALIZED_ROUTE_PATHS`, and the prefixes are declared in the
  configuration, none by default.
- If the first pull request changes nudger.fr on beta, the work stops and `nl-BE` takes the sub-domain nl.nudger.be. Do not
  create that sub-domain before.

## Catalogues

`fr-FR.json` is the reference. Two checks block the merge:

- the parity check of [`scripts/translation`](../../scripts/translation/README.md): every catalogue that the app can load
  (it has a `<code>.ts` wrapper) is listed in `managed-locales.yml` and has the keys and the placeholders of `fr-FR`. A
  catalogue in translation is under `frontend_in_translation`: it is counted but does not block;
- the same check for a catalogue loaded after another one (`fr-BE.json`): it holds only keys of `fr-FR`, and a French text
  that names France or a French scheme needs a Belgian version, or a line with its reason under `exceptions`;
- [`called-keys.spec.ts`](../i18n/locales/called-keys.spec.ts): the code calls no literal key (`t('a.b')`, `tm('a.b')`,
  `keypath="a.b"`) that `fr-FR` does not have.

So a text never has a default in the code, and a new key is written in every blocking catalogue in the same PR. The
currency fallback is the currency of the market; `/metriks` stays in euros, the currency of Nudger's own accounts.

## Relationship with content bundles

Locale codes correspond to JSON translation bundles stored under
`frontend/i18n/locales/*.json`. Nuxt i18n lazy-loads thin TypeScript wrappers
(`frontend/i18n/locales/*.ts`) that re-export those JSON messages alongside the
Vuetify locale pack for the same language. This allows the project to keep JSON
as the authoring format while Vuetify components receive translated UI strings
through `$vuetify`.

When adding or updating a locale:

1. Modify the JSON file to adjust application messages.
2. Ensure a sibling `.ts` wrapper imports both the JSON bundle and the relevant
   Vuetify pack from `vuetify/locale`, then spreads them into the default export.
3. List it in `scripts/translation/managed-locales.yml`: its parity with `fr-FR` then blocks the merge
   (`frontend_in_translation` while it is being translated).
4. Register the locale in `nuxt.config.ts` (file points to the `.ts` wrapper) and
   give its slugs in `LOCALIZED_ROUTE_PATHS`.

The wrapper of a catalogue loaded after another one (`fr-BE.ts`) only re-exports its JSON: the Vuetify pack comes with
the first file.

Each host automatically loads the bundle of its edition, without query
parameter. No path prefix exists today; the second language of a domain will
have one ([target](#second-language-of-a-domain)). Manual language switching widgets
should respect the hostname contract-if a different behaviour is needed, adjust
the shared helper first so SSR, CSR, and server-to-server calls remain aligned.
