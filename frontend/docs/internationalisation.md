# Frontend internationalisation

## Overview

The host of a request gives its **edition** ([ADR 0025](../../docs/adr/0025-market-and-edition.md)): one market and one
language, named by a BCP 47 tag (`fr-FR`, `de-AT`). [`shared/utils/editions.ts`](../shared/utils/editions.ts) holds the
closed list of the editions, the same as `Edition` in front-api. The hosts are not in the code: they are configuration.

| Need                                   | Function                           |
| -------------------------------------- | ---------------------------------- |
| Edition of a request in a server route | `resolveEdition(rawHost)`          |
| Edition in a page or a sitemap, no log | `getEditionFromHostname(hostname)` |
| Language of the texts (`fr`, `de`)     | `getEditionLanguage(edition)`      |
| Public origin (`https://nudger.fr`)    | `getEditionOrigin(edition)`        |
| Currency of the market, on the server  | `getEditionCurrency(edition)`      |
| Currency of the market, in a component | `useMarketCurrency()`              |
| Day in the language of a locale        | `formatLocalizedDay(date, locale)` |

The services of `shared/api-client/services` take the edition and send it to front-api as is. The routing strategy is
`no_prefix`: the path never carries the edition. The browser cannot choose it either: only the host does.

## Localised route slugs

Top-level routes now expose translated slugs per locale through [`shared/utils/localized-routes.ts`](../shared/utils/localized-routes.ts). The helper centralises the mapping between route names and locale-specific paths so that:

- Navigation components (`The-hero-menu.vue`, `The-mobile-menu.vue`, etc.) can render the correct links for the active host.
- Programmatic navigations (for instance, blog article cards) reuse the same mapping to avoid hard-coded `/blog/...` URLs.
- `nuxt.config.ts` derives the `@nuxtjs/i18n` `pages` configuration from the shared table, ensuring that `/notre-blog` resolves to the blog index on the French hostname while `/our-blog` serves the English version. Because the module runs with `customRoutes: 'config'`, those slugs are now registered as real route aliases so visiting the translated path no longer results in a 404.

### Defining new localized routes

1. Pick a stable route name for the page (e.g. the `team` page). Nuxt will use the file-based name (`pages/team.vue` → `team`).
2. Update `LOCALIZED_ROUTE_PATHS` so each locale maps to the desired slug. Slugs must start with `/` and may include dynamic parameters using the Nuxt syntax (`/blog/[slug]`).
3. Consume `resolveLocalizedRoutePath(routeName, locale, params?)` wherever a link is generated. The helper accepts optional params for dynamic segments-`resolveLocalizedRoutePath('blog-slug', 'fr-FR', { slug })` renders `/blog/${slug}` with URL encoding applied automatically.
4. Import `normalizeLocale(locale)` when dealing with untrusted input. It coerces unknown locales back to the default (`fr-FR`) so navigation never breaks.

### Sharing the configuration with Nuxt i18n

`buildI18nPagesConfig()` exports the same mapping as a structure that Nuxt i18n understands. `nuxt.config.ts` feeds this output to the `pages` option, ensuring the module registers translated route aliases. Keeping the data in one place guarantees SSR, CSR, and server routes all agree on which slug belongs to which locale.

## Editions (ADR 0025, GOU-4363)

SEO decision D4 (GOU-2696), which retired the English locale, is **abolished** (decision of 2026-12-17): English is
a public target again, on its own national domain. The target model is [ADR 0025](../../docs/adr/0025-market-and-edition.md):
an **edition** is a market plus a language (`fr-FR`, `de-AT`, later `en-IE`), one national domain per edition, one
language per domain. Only `fr-FR` is open today.

- D4 removed the `en-US` locale, the English domains in `site.config.ts`, the `default/*.xml` local sitemaps and
  every `hreflang` alternate. That hreflang was wrong (alternates built on the request origin, pointing at French
  pages or 404s): it is redone as ADR 0025 section 7 says, not restored.
- A page emits an `hreflang` alternate only if the page exists and is indexable in the other edition; alternates
  are reciprocal, `x-default` points to `fr-FR`. Pages emit none until a second edition is live.
- No silent fallback to another language: a page untranslated in an edition is `noindex`, out of the sitemap and
  without hreflang; a key-parity test of the catalogues blocks the merge (see [Catalogues](#catalogues)).
- `i18n/locales/en-US.*` is kept for the English edition. nudger.com is not owned: it is not an edition.

## Indexing rules (GOU-2696)

- Internal tools and developer docs (`NOINDEX_PATH_PREFIXES` in `shared/utils/sitemap-config.ts`) and `/rechercher` with any query carry `noindex, follow` (plugin `app/plugins/noindex-routes.ts`) and are filtered out of `main-pages.xml`.
- Product pages: invalid GTIN (all zeros, wrong check digit) answers 404; no vertical, or neither active offer nor current ImpactScore (`base.indexable` false, GOU-2705), means `noindex, follow`.
- A backend failure during SSR (product, category, vertical detail) answers 503 with `Retry-After`, never a 200 banner nor a noindex.
- A client-side failure never replaces a server-rendered page by `error.vue`: a toast is shown (`app/plugins/client-error-toast.client.ts`).
- `/api/*` answers `X-Robots-Tag: noindex`.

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

Only `fr-FR` has its catalogue and its routes registered in `nuxt.config.ts` (`i18n.locales`) today: do not map a public
host to `de-AT` before they are.

## Catalogues

`fr-FR.json` is the reference. Two checks block the merge:

- the parity check of [`scripts/translation`](../../scripts/translation/README.md): every catalogue that the app can load
  (it has a `<code>.ts` wrapper) is listed in `managed-locales.yml` and has the keys and the placeholders of `fr-FR`;
- [`called-keys.spec.ts`](../i18n/locales/called-keys.spec.ts): the code calls no literal key (`t('a.b')`, `tm('a.b')`,
  `keypath="a.b"`) that `fr-FR` does not have.

So a text never has a default in the code, and a new key is written in every loadable catalogue in the same PR. The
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
3. List it in `scripts/translation/managed-locales.yml`: its parity with `fr-FR` then blocks the merge.
4. Register the locale in `nuxt.config.ts` (file points to the `.ts` wrapper) and
   extend `i18n.config.ts` if the locale should be available at runtime.

Each host automatically loads the bundle of its edition; there is no
need for query parameters or path prefixes. Manual language switching widgets
should respect the hostname contract-if a different behaviour is needed, adjust
the shared helper first so SSR, CSR, and server-to-server calls remain aligned.
