---
title: "ADR 0025: Market and edition"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0025: Market and edition

## Context

Nudger serves one site, nudger.fr, and the code only knows a **language**: `DomainLanguage = fr | en`
(`frontend/shared/utils/domain-language.ts`, `model/.../localization/DomainLanguage.java`). There is no country,
no market currency and no merchant scope anywhere:

- offers (`AggregatedPrice`) and price history (`PriceHistory`) carry no country; the best price is computed over
  every offer, whatever its currency or the country it ships to;
- sources have a language (`DataSourceProperties.language`, `"FR"` by default) that also drives number parsing,
  and a `defaultCurrency` that is never read; Awin programme regions are read but only to pick a language;
- merchant counting, the CSS eligibility, the Amazon referrer and the kWh cost are fixed on France;
- attribute values are stored in French (`POSE LIBRE`, `NOIR`, `OUI`), governed matrices included;
- localisation falls back silently: `fr ? ... : en` branches, SEO titles that drop to English, and resolvers that
  return "the first non-null value" when the asked language is missing (`CategoryMappingService`,
  `ProductMappingService`);
- the hreflang removed by SEO decision D4 (GOU-2696) was wrong: it built alternates on the request origin, so it
  pointed at French paths or 404s. It has to be redone, not restored.

The owner decided on 2026-12-17 (GOU-4363, decisions D1 to D20) to open other countries, Austria first on
nudger.at in `de-AT`, then English on nudger.ie in `en-IE`. SEO decision D4 is abolished: English is a public
target again. This ADR turns those decisions into the rules the code follows. Legal and tax questions are out of
scope (`AGENTS.md`, section 6.3).

## Decision

### 1. Market

A **market** is a country where Nudger lists offers. It is identified by its ISO 3166-1 alpha-2 code (`FR`, `AT`,
`BE`, later `IE`) and fixes:

| Field | Meaning |
|---|---|
| `country` | ISO 3166-1 alpha-2 code, the market id |
| `currency` | the one ISO 4217 currency of the market's prices (`EUR` for FR, AT, BE, IE) |
| `languages` | the languages of the country that Nudger reads or serves, main one first: `fr` for FR, `de` for AT, `fr` then `nl` for BE |
| merchant scope | the sources that sell to this country (see 4) |
| `amazonMarketplace` | the Amazon store and tracking id used for the market (amazon.fr for FR, amazon.de for AT) |
| `kwhCost` | the usage-cost electricity price, with its public source (`averageKwhCostByMarket` in `_default.yml`; a market without one shows no usage cost) |
| CSS | the Google CSS property of the country, when one exists (D11) |

The list of markets is closed and lives in code (an enum in `model`, `org.open4goods.model.localization`), because
opening a market needs code and translations anyway, and every `switch` on it stays exhaustive. The values that
change per environment (tracking ids, hosts, switches) live in `open4goods-config`, never in the repository.

The languages of a market select its feeds (section 4). The main one also gives `Market.locale()`, the form that the
affiliation networks expect (`fr_BE`), and nothing else. **What a visitor reads never comes from the market's
language**: texts, formats, `html lang` and URLs come from the edition.

### 2. Edition

An **edition** is one market plus one language (D7), written as a BCP 47 tag: `fr-FR`, `de-AT`, `fr-BE`, `en-IE`. It
is the unit of everything a visitor sees:

- **One national domain per country** (D8), whose main language has the paths without prefix: nudger.fr is `fr-FR`,
  nudger.at is `de-AT`, nudger.be is `fr-BE`, nudger.ie will be `en-IE`. Another country never gets a folder nor a
  sub-domain of nudger.fr, English included. nudger.com is not owned and plays no part.
- **A second language of a country is a path prefix on its national domain** (D25), not a sub-domain. The edition of a
  request is given by its host **and** the start of its path:

  | Address | Edition |
  |---|---|
  | `nudger.be/...` | `fr-BE`, the language that opened the domain, for good |
  | `nudger.be/nl/...` | `nl-BE` |
  | `nudger.fr/...` | `fr-FR` |
  | `nudger.fr/br/...` | `br-FR`, a Breton showcase |

  - **The main language keeps its addresses**: none is added, moved or redirected.
  - A prefix exists only on the host that declares it: `/nl/` is a 404 on nudger.fr and on nudger.at. nudger.fr has no
    other prefix than `/br/`.
  - The prefix is a whole path segment, a language code (`/nl`, `/nl/...`), and nothing redirects on the browser language.
  - **Breton is a showcase of about ten pages** (D27), without product nor category page. It comes after Dutch, and is
    not indexed before a Breton speaker has proofread it. It selects no feed: `br` is not in the `languages` of the market
    `FR` (section 1).
  - **Order.** nudger.be opens in French first and waits for none of this. The work on `nl-BE` starts once nudger.be is
    online and a Belgian electronics or appliance merchant accepts the site in Dutch (D26).
  - **How.** The i18n strategy stays `no_prefix`: the prefixed paths are written in the route table
    (`LOCALIZED_ROUTE_PATHS`). `prefix_except_default` with `multiDomainLocales` was tried and rejected: it adds
    duplicate `/fr-FR/...` routes and needs `nl` instead of `nl-BE` as the locale code (GOU-5529).
  - **Stop condition.** If the first pull request changes nudger.fr on beta, the work stops there and `nl-BE` goes to
    the sub-domain nl.nudger.be, the fallback. Until then that sub-domain is not created.
- The market fixes merchants, currency, offers, mentions and the CSS property; the language fixes the texts.
- Each edition has a production host and a beta host (`beta.nudger.at` behind the same SSO as `beta.nudger.fr`).
  The map (host, and prefix when there is one → edition) is configuration, not code. Without a declared prefix, the
  host alone gives the edition. Removing a prefix from the configuration closes its addresses (404) and changes no other.
- `fr-FR` stays the default edition. A host that is not in the map is served as `fr-FR` with a logged warning, as
  today; this is a routing default, not a content fallback.

`DomainLanguage` is replaced by the edition in the frontend and in front-api. The front-api contract takes an
`edition` parameter (enum of edition tags); during the migration `domainLanguage=fr` is still accepted and mapped
to `fr-FR`, then removed once the frontend sends `edition` everywhere. The Spring `Locale` channel of front-api is
derived from the edition only; the cookie, JWT claim and `Accept-Language` resolution
(`UserPreferenceLocaleResolver`) and the `X-Locale` header are deleted (D16).

### 3. Product, texts and prices

- **One product per GTIN**, shared by every edition. Prices and offers are per market, texts are per language, the
  ImpactScore is the same everywhere (see 9).
- **Texts are keyed by language** (`de`, not `de-AT`), so a future `de-DE` edition reuses the Austrian German
  translation (D9). A text that depends on the market is keyed by edition: legal pages, market-adapted guides, price and
  merchant mentions, audit texts of the ImpactScore (`aiResult`, `geo_scope`).
- **A second edition of a language** (`fr-BE` after `fr-FR`) copies no text. It reads the texts of its language, and
  has its own version of the market-dependent ones only:

  | Texts | Rule |
  |---|---|
  | Interface catalogue | `fr-BE` loads the French catalogue, then its own file, which holds the market-dependent keys only. A test fails when a French text names France or a French scheme and is neither overridden in `fr-BE` nor listed as valid there |
  | Server-side texts keyed by language | an edition reads the key of its language. The `default` key is read by every edition in French, not by `fr-FR` alone, so that both read the same value |
  | Market-dependent texts, server side | read under the edition tag only. A missing one is missing: `fr-BE` never shows the `fr-FR` version |
  | Slugs | those of the language: same French paths on both domains |
  | Pages with French-market content (`PAGE_EDITIONS`: blog, guides, brands, questions, release notes, legal pages) | the list says **which editions** have the page, no longer "the default edition". `fr-BE` starts with none of them; the legal pages join when their Belgian text exists |
  | Buying guides of a category | the folder says which edition has the guide: `guides/{vertical}/` for `fr-FR`, `guides/{vertical}/{language}/` for the first edition of that language (`de` is `de-AT`). A guide is adapted to its market, not translated: no hreflang between guides, and `fr-BE` has none |
- **Slugs are translated** per language (D16). French slugs and URLs do not change (SEO decision D3 stays in force).

### 4. Offers belong to a market

- Every source declares its **home market**. A merchant with a programme or a feed per country has one source per
  market. For Awin the home market comes from the programme region, for TradeTracker from the affiliate site of the
  account that the merchant accepted (its API gives no country), for Kwanko from the campaign country, for the other
  connectors from the source configuration. All current sources are `FR`. A source can also be declared for a second
  market (below).
- **Awin**: a feed is kept when its programme region is an active market and its language is one of the languages of
  that market: `FR` + `fr`, `AT` + `de`, `BE` + `fr` or `nl`. The pairs come from `Market`; the configuration only lists
  the active markets (`FR` alone by default).
- **One feed per language.** A merchant of a two-language market keeps one offer per market and condition, as today.
  The offer carries the language of its feed. When several feeds hold it, the feed in the market's main language wins,
  whatever the price; another language is used only when it is the only one. An offer name in another language than the
  edition's is not shown (section 5). `nl-BE` will need the page of each language on the offer: decided when it opens.
- The source's language (texts, number parsing) is separate from its market and set explicitly.
- Every `AggregatedPrice` carries one market. It comes from the source, never from guessing on the offer. An offer
  that serves two markets is two `AggregatedPrice`, one per market: no code has to read a list of markets on an offer.
- A price in another currency than its market's is rejected and logged. There is **no conversion between
  markets** (D16): each edition shows its market's currency only. A converted value, if ever added, sits beside the
  original and never replaces it.
- Best price, offer counts, new and used offers, freshness and price history are **computed per market**. A best
  price never mixes two markets or two currencies. The product indexes have per-market price fields (below); sorts
  and filters read the edition's market. Price alerts, once they exist, are tied to the subscriber's market.
- Existing data is market `FR` by definition, without a rewrite (below).

**A source declared for a second market** (D23, GOU-5233). A French merchant that delivers to Belgium also gives offers
of the market `BE`:

- **Declaration.** Explicit, in the configuration of the source, and empty by default. It names the market, the feeds,
  the verticals, and the public evidence with its date. Without one of them it is ignored and logged. Only Awin has
  this configuration (`feed.providers.awin.awin.second-markets`): the known candidates are all Awin programmes. Nothing is deduced from the feed content. The feed is read
  once: a second source on the same feed would double the reading time of the largest merchants.
- **Feeds and verticals are allow-lists.** A feed does not say what the merchant refuses to deliver abroad. What is not
  listed gives no offer: a missing line hides an offer, it never shows one that cannot be delivered. The verticals are
  checked at each price computation, since a product can change vertical; a product without vertical gives none.
- **Marketplace sellers** are recognised by feed only, when the merchant publishes one with its own stock: no column
  read today names the seller. A merchant without such a feed is not declared if its evidence excludes its sellers.
- **Bulky items** have no column either: the vertical list leaves them out. Large appliances and televisions are out
  until a public page of the merchant says that they are delivered.
- **First case, Cdiscount** (evidence: GOU-5235): feed 44863 only (its own offers), vertical `smartphones` only. Another
  vertical is added with its evidence, by configuration.
- **What the second offer keeps**: merchant, URL, price, condition, feed key and reading date. It has **no delivery
  cost and no delivery time**, since those of the feed are French, and its stock state is unknown. It is dropped when
  the feed says out of stock. It carries the home market of its source, up to front-api: when that differs from the
  market of the edition, the page says that the merchant is in another country. The wording is a market-dependent text. It
  also carries the declared verticals, since sweeps and batch merge compute prices without the configuration.
- **Partners page** (GOU-5367). A site lists the merchants of its market only, home market or second market. The
  affiliation link of the merchant belongs to its home market: on a second market the card has none.
- **Each market chooses on its own.** The offers of a market are separated **before** the choice of one offer per
  merchant and condition. Otherwise a cheaper marketplace offer, which wins in France, would erase the merchant's own
  offer in Belgium. Outliers, best price, counts and history are then computed on the offers of the market alone.
- **Sweeps and purges.** Both offers have the same feed key and datasource, already in `price.offerFeedKeys` and
  `price.datasources`: an expiry or a purge removes them together, in every market. `BatchOfferMerger` merges and
  copies each market. A withdrawn declaration stops new offers; those in place leave with the 48 h rule.

**Where the prices of a market live** (amended 2026-12-24 for ADR 0026, GOU-5066):

| Field | Content |
|---|---|
| `offersCount`, `price.*` (today's paths) | market `FR` only: offers, best price, conditions, history, trends |
| `price.markets.<MARKET>` (`price.markets.AT`) | the same content for each other market, its `offersCount` included; absent when the product never had an offer there. `FR` is never a key |
| `price.offerFeedKeys`, `price.datasources` | every market: they serve operations (sweeps, purges), never a page |

- **Same fields in both kinds of index.** They belong to the base mapping (`product-mappings.json`), shared by the
  global index and the vertical indexes, and `ProductIndexWriter` writes them to both. `price.markets` is
  `dynamic: false`; only what a query reads is mapped, per market: `offersCount`, `conditions`, `minPrice.price`,
  `minPrice.timeStamp` and `minPrice.productState`. The rest (offers, history) stays in `_source`. The market is part
  of the path, which ADR 0026 rejects for open key lists; here the list is the closed `Market` enum, at about 8 fields
  per market. A test fails when a market of the enum other than `FR` has no mapping.
- **Reads.** The target index follows ADR 0026, section 5; the market only changes the path. One resolver gives the
  path of a price field for a market; no query writes it by hand.

  | Read | Index |
  |---|---|
  | Category pages: price sort, filters and aggregations, statistics, medians, MCP category search | `products-v-<verticalId>`, or `products-verticals` |
  | Global search: offer filters, freshness | `products` |
  | Expired price sweep, feed sweep, datasource purge: every market | `products`, writes to both |
  | Product page, completions, batch load, open data main pass | `products`, from `_source` |

  A missing `price.markets.<MARKET>` means no offer: a query on "no offer" or "at most one" must match it too.
- **Partial updates** need no new field: `price.markets` is inside `price`, which the sweeps and the purge already
  replace whole.
- **No data migration.** On 2026-12-24 the production index holds 135.3 M products, 82.7 M of them with
  `offersCount > 0`. Every source was French until lot 1.1, so today's fields already are the prices of `FR`; moving
  them under `price.markets.FR` would rewrite them all for the same content. The cost is an asymmetry between `FR` and
  the other markets, held by the resolver and the model. A reader that ignores markets sees French offers only.
- **Order.** The mapping is additive (`PUT _mapping` at api startup, vertical indexes included). `price.markets` is
  written only when it is not empty, so a refused mapping does not reject the French products. No source of another
  market is active before this lot is in production.

### 5. No silent fallback to another language

The rule is absolute (D13): **a text in one language is never served in another edition.**

- A localised value is resolved in the edition's language (then, for edition-keyed texts, in the edition), and
  nowhere else. The "first non-null value", the `fr` → `en` branches, an English SEO title for any non-French
  language and a `lang → en → fr` chain are all forbidden. A missing text is returned as missing.
- **A page that is not translated in an edition is not published there**: it is served with `noindex`, it is out
  of the sitemap, and it emits no hreflang and is the target of none. A page is translated when its title,
  description and main content exist in the edition's language.
- **Interface catalogues have a key-parity test that blocks the merge**: every key of `fr-FR` exists in every
  edition's catalogue. For a second edition of a language, the test reads the catalogue as the site loads it (French,
  then the `fr-BE` file), not the file alone, which holds the market-dependent keys only (section 3). The `en-US` catalogue is kept for the English edition.
- Generated product texts are produced directly in the target language (D4 of 2026-12-17); a product without its
  text in the edition's language shows no text block rather than another language's.

### 6. Indexability per edition

- `indexable` is computed per edition, not once per product.
- `fr-FR` keeps SEO decision D2 unchanged: `noindex,follow` and out of the sitemap for a product with neither an
  active offer nor a current ImpactScore.
- A second edition of a language follows the rule of the other editions, not that of `fr-FR`: `fr-BE` starts in
  `noindex`, then `offer-and-score` (D24). An offer of a source declared for its market counts as a local offer.
- Other editions start stricter, so that translated pages without local offers are not replicated across domains:
  a product page is indexable only with **at least one active offer in the edition's market and** an ImpactScore v2.
  The rule is an edition setting, so it can be relaxed later per edition without code.
- A page untranslated in the edition is never indexable (see 5).

### 7. hreflang

- One generator produces the alternates of a page, for the `<link>` tags and the sitemaps alike. Static pages use
  the i18n route table; product and category pages use the `alternates` of the front-api DTOs (edition tag →
  absolute URL).
- **An alternate is emitted only if the page exists and is indexable in the other edition.** The same function
  computes the cluster for every edition from the same data, so alternates are reciprocal by construction; a
  cluster of one page emits nothing.
- Codes are language-region tags (`fr-FR`, `de-AT`); URLs are absolute, on the other edition's domain and with its
  prefix when it has one. Each page keeps a self canonical in its own edition (`nudger.be/nl/...` for `nl-BE`), never a
  canonical to another edition.
- Two editions of the same language are two members of the cluster (`fr-FR`, `fr-BE`), each with its self canonical:
  the region tells them apart. No bare `fr` is emitted.
- The sitemap files are chosen by edition, not by language: two French editions never share a file. Those of `fr-FR`
  keep their URLs. Two editions on one host (`fr-BE`, `nl-BE`) each have their own files, listed in the index of the host.
- `x-default` points to the page in `fr-FR`, then to the page in the English edition once it opens (D10). It is
  emitted only when that page is in the cluster.
- A CI validator checks reciprocity, codes and absolute URLs on a rendered `fr-FR` + `fr-BE` +
  `de-AT` sample.

### 8. Per-edition `noindex` switch

Each edition has a status in the environment configuration, changed without a code deployment:

- `noindex`: the edition is served, every page carries `noindex,follow` (meta and `X-Robots-Tag`), no sitemap is
  announced, and no other edition points to it in hreflang. `robots.txt` does not disallow crawling, otherwise the
  `noindex` would not be seen. On a host with two editions, the status is the one of the edition of the path: `/nl/` can
  be `noindex` while the French pages of nudger.be are `live`.
- `live`: the rules of sections 5 to 7 apply.

nudger.at goes online in `noindex` with the catalogue and the ImpactScore in German, before its first offers (D19).
Indexing opens as soon as one merchant that delivers to Austria has an active feed in the edition, with no other
threshold (D2 of 2026-12-17).

### 9. ImpactScore: one European cohort

- **One cohort per vertical for all markets**: the products of the vertical with an active offer in a market
  included in the cohort. The note, the "better than X %" position and the position labels are computed once on
  that cohort and are **the same in every edition**. There is no per-market weighting and no per-market cohort.
- Weights and criteria do not change per market. A criterion that only exists in one country (a French index for a
  product not sold in France) is simply missing for the other products, and is displayed **"not provided"** in the
  edition's language. It is handled by the vertical's method as any missing criterion is today, without penalty:
  in methodology 2 its weight is redistributed over the real criteria, with no imputation (`v2-design.md`, 2.1);
  in methodology 1 it gets the cohort mean (`missingValuePolicy: NEUTRAL`). The coverage thresholds
  (`minRealWeightCoverage`, `minRealCriteriaCount`) are unchanged. The owner's decision D5 was written as "the
  cohort mean"; this ADR keeps the method in force instead, since the public V2 method page states that a missing
  criterion is never replaced by a mean (GOU-4365, deviation submitted to the owner).
- A market enters the cohort by a setting of the market, switched together with the opening of its indexing. That
  switch moves the ranks of the existing products, so **each entry of a market in the cohort is a new published
  version** on `/impact-score/versions` (`IMPACT_SCORE_VERSIONS`), dated on the batch that first includes the market. A
  country opened without that switch publishes none (Belgium, below). It is not a new `methodologyVersion` unless the method itself changes. The effect on the ranks of the existing
  products is measured before the switch, on the opening issue.
- The explanation texts of the score (`aiResult`, `geo_scope`) are worded per market and translated
  (`auditTextsByEdition` of the ImpactScore YAML, without fallback on `fr-FR`); the method is the same.

- **Belgium** enters by the same setting, off at first. An offer copied from a source of another market never brings a
  product into the cohort: the product is already there through the home market of that source. So opening nudger.be on
  French sources alone moves no rank and publishes no version. The setting is switched, with its measure and its
  version, when the first source whose home market is `BE` is active.

The decision is recorded in [`docs/impactscore/decisions.md`](../impactscore/decisions.md).

### 10. Neutral codes for attribute values

- A canonical attribute value is stored as a **language-neutral code**, not as a French word. Each code has a
  translated label per language in the attribute catalogue (`attributes/<KEY>.yml`, block `values`), French and
  German first; the governed matrix (ADR 0024) references the codes in its `allowedValues` (GOU-4400). The
  migration is done in one go, without a deprecation period (D15).
- front-api gives the label of a code in the requested language, never another one: `label` of the terms buckets
  of an indexed attribute (`AggregationBucketDto`), of `ProductIndexedAttributeDto` and of
  `ProductCardAttributeDto`, absent when the code has none. The page title colour suffix and the meta description
  features read it; the front shows it in the filters, their chips and the attribute lists, and the code otherwise;
  the MCP `list_category_filters` gives it as `valueLabels` (GOU-4416).
- **No French URL changes**: the French slug of every sub-category and filter value is kept as the `fr` slug of its
  code, and a URL non-regression test proves it.

### 11. Delegated technical choices (D16)

The owner delegated these choices with defaults; this ADR keeps every default:

| Topic | Rule |
|---|---|
| Icecat categories | read by id (`icecatCategoryId`), not by French name, in `matchingCategories`; the Icecat language follows the market |
| Search | per-language fields in the base mapping shared by the product indexes (ADR 0026); stemming belongs to the relevance work (ADR 0012) |
| Slugs | translated per language (section 3) |
| Analytics | one Plausible site per domain; an edition with a prefix is counted in the site of its domain and read by its path (`/nl/`) |
| front-api `Locale` | derived from the edition, the other channels deleted (section 2) |
| Prices | the market currency only, no conversion between markets at first (section 4) |
| Amazon | one tracking id per marketplace, under the EU Associates programme; the edition picks the marketplace |
| Networks | TradeTracker and CJ are studied for the target countries |

## Consequences

- The work is split in lots (GOU-4363): sources and offers (1.1), prices and history (1.2), front-api (1.3),
  frontend (1.4), hreflang and sitemaps (1.5), classification and search (1.6), neutral codes (1.7), then the
  translation chain (2.x) and the Austrian edition (3.x).
- Until each lot ships, nudger.fr renders the same pages, titles, sitemaps and URLs: every lot proves French
  non-regression.
- No new hard-coded `nudger.fr`, `fr-FR`, `EUR` or `€` in code: they come from the edition or the market.
- Opening a market is a code change (enum, translations, configuration), plus an ImpactScore version entry when the
  market enters the cohort (section 9); a second edition in an existing language (`fr-BE`, `de-DE`) mostly reuses its texts.
- The UK is not covered: pound sterling, energy label outside EPREL and no CSS would need their own decision.

## Amendments

- 2026-12-24 (GOU-5066): section 4 says where the prices of a market live in the global index and the vertical indexes
  of ADR 0026, which read uses which index, and replaces the migration of existing data to `FR` by a definition.
  Section 11, search: the per-language fields are in the shared base mapping, no longer in a single index.
- 2026-12-25 (GOU-4382): section 7, the cluster of a page is in its `<link>` tags only. The sitemaps list the URLs of
  their own edition, without `xhtml:link`: the two forms are equivalent for a search engine, and a second copy written
  by `ui` could contradict the first.
- 2026-12-25 (GOU-5233, owner's decisions D21 to D24): Belgium. Sections 1 and 2, a market can have two languages, the
  second one on a language sub-domain. Section 3, texts of a second edition of a language. Section 4, Awin pairs, one
  offer per merchant when a programme has a feed per language, and a source declared for a second market. Sections 6, 7
  and 9, indexing, hreflang, sitemaps and cohort of `fr-BE`.
- 2026-12-25 (GOU-5236): `fr-BE` in the code. Section 3, the list of the pages with French-market content is
  `PAGE_EDITIONS`. Section 5, the key parity of a second edition of a language is checked on the loaded catalogue.
  Section 9 and Consequences, a published version comes with the entry of a market in the cohort, not with the opening
  of its site.
- 2026-12-26 (GOU-5255): section 3, the buying guides of a category belong to one edition, given by their folder. Each
  edition lists, serves, indexes and puts in its sitemap its own guides only.
- 2026-12-26 (GOU-4375): lot 1.2 in the code. Section 4, the resolver is `MarketPriceFields.path(Market, field)` and the
  prices of a product on a market are `AggregatedPrices.forMarket(Market)`. The lists and the search of an edition hold
  the products offered in France or on the market of the edition, with the prices, price filters and price sorts of that
  market only: `de-AT` opens with the catalogue before its first offers (section 8). Section 9, the cohort setting is
  `impactScoreCohortMarkets` in `verticals/_default.yml`, `FR` alone. Duplicate groups elect their master page on the
  French offers (GOU-4382).
- 2026-12-26 (GOU-5237): the offers of a second market in the code, no source declared. Section 4, where the declaration
  is and what an incomplete one does, and the declared verticals carried by the offer. The names of a feed in the second
  language of its market do not enter the names of the product, which every edition reads.
- 2026-12-26 (GOU-5367): section 4, the partners page of a site lists the merchants of its market only. The feeds of a
  programme give one partner, with the markets of all of them.
- 2026-12-29 (GOU-5605, owner's decisions D25 to D27): the second language of a country is a path prefix on its national
  domain (`nudger.be/nl/`, `nudger.fr/br/`), no longer a sub-domain (D22, amendment of 2026-12-25). Section 2, the edition
  comes from the host and the start of the path, the limits of the Breton showcase, the stop condition and its fallback.
  Sections 7, 8 and 11, canonical, sitemaps, status and analytics of two editions on one host. Not in the code yet.
- 2026-12-29 (GOU-5615): section 4, the home market of a TradeTracker source comes from the affiliate site of the
  account, declared by host in the configuration (`nudger.fr` alone by default). The feeds of an undeclared site are not
  read, except for the only site of an account.
- 2026-12-30 (GOU-5514): the MCP server takes the edition as an optional argument, `fr-FR` by default, and opens an
  edition once its indexing is open (section 8), with its own switch. Rules: [ADR 0022](0022-public-mcp-server.md),
  amendment of 2026-12-30. In the code since GOU-5699, with `fr-FR` alone open. It was the last client of
  `domainLanguage`: front-api no longer knows the parameter.
