# mcp-server

Public MCP server of Nudger: eco product tools for AI assistants. Read-only, anonymous,
French content; tools and arguments described in French and in English. Design and rules: [ADR 0022](../docs/adr/0022-public-mcp-server.md).

## Tools

| Tool | What it answers |
|---|---|
| `list_categories` | Categories that carry an ImpactScore (id, name, page), with their sub-categories. Call it first. |
| `search_products` | Products of a category ranked by ImpactScore (or price), or a site-wide text search. The search expects French words: "quiet washing machine 8 kg" finds nothing, "lave-linge silencieux 8 kg" does. Site-wide, the products without category are in `notCovered` (see "Products without category"). Each product gives its `capacity` (place settings, kg, litres, inches, GB), one line per model (`variantGtins`). Optional `subcategoryId`, technical `filters`, `minImpactScore`, `activeOffersOnly`, `includeLinks`. `maxPrice`, `condition` and the active offer are checked on the offer shown (see "Search filters and price order") |
| `get_category_stats` | Counts, new price quartiles and ImpactScore histogram of a category or sub-category |
| `list_category_filters` | Technical filters of a category (key, name, type, unit, observed bounds or values; energy classes from A+++ to G) |
| `get_product` | ImpactScore and the criteria of its category's matrix with their score and applied weight (a brand criterion as an entry of `type: brand`), energy label, technical attributes, new and used offers, price history. For a score of methodology 3: status and points of each criterion, known criteria and possible score |
| `compare_products` | 2 or 3 products side by side with the criteria of `get_product`, best rated when same category |
| `find_used_alternatives` | Used and refurbished offers of a product, saving against new |
| `find_better_alternatives` | For a rated product (GTIN): products of its category with a strictly higher ImpactScore, comparable in use (capacity band, best new offer up to 120 % of the product's or `maxPrice`), in ImpactScore order, one line per model (`variantGtins`), with their gain in points, capacity and best new offer. `appliedFilters` echoes the comparison. No alternative for a product without ImpactScore. Optional `maxPrice`, `limit`, `includeLinks` |
| `price_advice` | Current price against history (lowest, median, trend, first record), new and used. No commercial calendar |
| `explain_impact_score` | Methodology, criteria of the matrix with their name and weight (same ids as `get_product`), position levels of a category (`positionLevels`, the thresholds of `impactScore.positionLevel`); an active brand criterion is an entry of `type: brand` with its source and edition. In methodology 3: the reason of each weight with its sources, the frozen scale and the low value of each criterion, no position level |

Every merchant link is a `/contrib/` link of the public site with
`from=/mcp/<client>`, so the click is tracked by front-api like any site click.
`search_products` and `find_better_alternatives` with `includeLinks=false` return no link at all (offers keep
merchant and price).

### One line per model

front-api has one product per GTIN, so a phone sold in three colours is three products with the same score.
`search_products` (category and site-wide) and `find_better_alternatives` give one line per model
(`ModelVariants`), once the list is ordered and checked, before `limit`: `limit` counts models, and the pages are read
until that many models are kept.

| Rule | Detail |
|---|---|
| Same model | Same category, same brand and model once normalized (case, accents, spaces and punctuation ignored: `CORE-X5` and `CORE X5 ` match) |
| Capacity | In a category with a capacity, the same value too: `ProductViewMapper.CAPACITIES` (place settings, kg, litres, inches) and the smartphone storage (`STORAGE_CAPACITY`, GB). A 128 GB and a 256 GB phone stay two lines. The storage is shown as `capacity` in GB, and `find_better_alternatives` keeps the same storage only |
| No brand or model | Never grouped |
| No capacity | In a category that has one, the product joins its model when the list holds that model in one capacity only (on beta, a CORE-X5 whose storage no source gives was listed next to the 128 GB one, GOU-3207). When the list holds the model in several capacities, or in none, it stays alone: on beta, Apple's model `A3094` is every iPhone 15 Plus, whatever its storage. A second capacity read later can split it from its model, so `limit` is applied again to the grouped list |
| Line shown | The first of the group in the list order (ImpactScore order, the cheapest for a price order, relevance site-wide); `variantGtins` lists the GTINs of the others, in the same order |
| Scope | The products of the list only: a variant the checks left out, or that was not read, is not listed |

### Products without category

A site-wide search sets apart, in `notCovered`, the products without category (not classified yet, or accessories).
The products of a category that is not enabled are not in the search: front-api hides them. Each gives `gtin`,
`name`, `offersCount` and `bestOffer` (`merchant`, `condition`, `price`), so that an agent needs no `get_product`
call per product to compare prices.

| Rule | Detail |
|---|---|
| Source | The same `POST /products/search` call: front-api returns each hit with its offers, mapped as on the product sheet (offers of the last two days, French market) |
| Same as `get_product` | `offersCount` and `bestOffer` are those of `product` in `get_product`, without `link`. With `condition`, `bestOffer` is the best offer of that condition, while `offersCount` still counts every condition. The two tools may differ for a while: front-api caches a search one hour |
| No price | `bestOffer` is absent when no offer has both a price and a tracked link; `offersCount` still counts the offers |
| Never given | No ImpactScore, no `link` whatever `includeLinks`, no `productUrl`: `get_product` has the links, with the affiliation disclosure |

### Search filters and price order

front-api filters and sorts a category search on the index: `maxPrice` on `price.minPrice.price`, the cheapest offer
of any condition when the product was last aggregated; `condition` on `price.conditions`; the active offer on the
indexed `offersCount`; the price order on `price.minPrice.price`, then the GTIN. The index keeps offers older than two
days, which front-api no longer shows (`front.offers.max-age`, `OfferFreshnessService`). So `search_products` checks
every product read again on the offer it shows: its best offer of `condition`, of any condition without one
(`OFFER_ORDER`, offers with a tracked link).

| Rule | Check |
|---|---|
| `maxPrice` | The offer shown costs at most `maxPrice` |
| `condition` | The product shows an offer of that condition |
| Active offer | The product shows `offersCount` above 0, whatever `activeOffersOnly`: `false` adds no product without offer |
| ImpactScore order | front-api's order; unrated products and the products the checks leave out are removed, nothing is reordered |
| Price order | Price of the offer shown, ascending, then the GTIN; given up to a price that no product left unread undercuts (below) |
| Pages | Up to three pages of twice the limit (40 at most), read until the limit is met or a page comes back short; one more call, a count, for a price order whose last page was full |
| Partial list | When the pages run out full, or the price bound stops the order, before the limit: the note says the list is partial and, for a price order, gives the bound; never that nothing else exists |
| Site-wide search | The same checks on the category products and on `notCovered`, relevance order kept. front-api pages the long tail only: the category groups come whole |
| Left out | The note counts the products the checks left out, with the criteria |

The first cut on the index never drops a product that passes the checks. The indexed price is the minimum over every
offer of the product at aggregation time (`PriceAggregationService.computeMinPrice`; the purge and the partial updates
recompute it from the offers they store). front-api shows a subset of those offers, the ones seen in the last two days
(`OfferFreshnessService.freshPrices`), and the offer shown is one of them. So the price shown is at least the indexed
price, and an offer of one condition costs at least the cheapest offer of any condition.

Price order: the products read are the first of front-api's order. When the last page read came back short, every
matching product was read. Otherwise one `POST /products`, with the same query and filters restricted to an indexed
price below the price of the `limit`-th product kept, counts the products under it, with a histogram of that price in
100 buckets. If they were all read, the order holds up to that price; else up to the highest bucket start below which
the products read are all, down to the cent. A product left unread shows no offer below its indexed price, hence none
below that bound. front-api caches a search one hour, so the pages and the count may read the index at two moments.

### Better rated alternatives

`find_better_alternatives` makes four front-api calls at most: the product, then up to three pages of
`POST /products/cards` of its category (the search of `POST /products` with the card facets, whose indexed attributes
carry the capacity). Candidates are checked again after front-api's filters, so a page may yield fewer alternatives
than it holds: pages are read until the limit is met or a page comes back short. When three full pages leave the
limit unmet, the note says the list is partial. The covered categories come from the cached category list.

| Comparison | Rule |
|---|---|
| Category | The product's own; none for a product without ImpactScore (`UNCLASSIFIED`, `CATEGORY_NOT_COVERED`, not rated), which gets no alternative and a note |
| ImpactScore | Strictly above the product's: front-api filters `scores.ECOSCORE.value` with `minExclusive`, then the scores out of 20 as shown must differ by 0.1 at least |
| Capacity | Band around the product's value (`ProductViewMapper.CAPACITIES`): dishwasher ±1 place setting, washing machine ±1 kg, refrigerator and oven ±15 % of the litres, TV ±10 % of the diagonal, smartphone the same storage (GB). A product that does not fill in the capacity is left out |
| No capacity | The whole category, and the note says the capacity was not compared. A value of 0 or less, or above ten times the category's typical maximum (16 place settings, 13 kg, 900 L, 125 L, 115 inches, 1024 GB), counts as no capacity |
| Price | Best new offer (`OFFER_ORDER`, tracked link) at most 120 % of the product's best new offer, or at most `maxPrice`. front-api filters products with a new offer (`price.conditions`) whose cheapest offer of any condition (`price.minPrice.price`) is under the ceiling, as a first cut. A product without new offer gets no ceiling, and the note says so |
| Active offer | The alternative shows `offersCount` above 0, with or without ceiling: the index keeps offers older than two days that front-api no longer shows. Same check as `search_products` (`EcoProductService.OfferCriteria`) |
| Order | front-api's ImpactScore order, highest first; the filters never reorder |

Bands read on beta on 2026-11-29: place settings and kilograms are whole numbers; refrigerator and oven volumes are
spread litre by litre (251, 253, 255, 262, 269 L...); TV diagonals come in steps (50, 55, 58, 65 inches).

### Where the figures come from

| Tool, field | front-api source | Exact? |
|---|---|---|
| `get_category_stats.productsCount` | `GET /stats/categories`, `totalProducts - excludedProducts` (category only) | yes |
| `withActiveOffersCount`, `newPrice.newOfferProductsCount` | total and `price.conditions` aggregation of `POST /products` (front-api lists the products with an indexed offer, not excluded) | no: an indexed offer may be older than two days (see below) |
| `ratedCount`, `impactScore` (category) | `GET /category/{id}/impact-score-stats` (ratedCount, 10 bands of 2, median) | yes, front-api's median |
| `ratedCount`, `impactScore` (sub-category) | `POST /products` with `impactScoreMeta.status=RATED` and a range filter on `scores.ECOSCORE.value` from 0, to which front-api adds its own rule of the scores a page shows (`ImpactScoreConfig.isCurrentMethodology`; GOU-5825): the tool compares no methodology version, so a score front-api still shows between the deployment of a version and its batch counts; histogram aggregation; median read at its rank | yes |
| `newPrice.min` / `max` | bounds of a range aggregation on `price.minPrice.price`, products whose cheapest offer is new | no: a bound may be an offer older than two days that front-api no longer shows (see below) |
| `newPrice.p25` / `median` / `p75` | best active new offer of the product at the nearest rank of a price-sorted `POST /products` | the price is the offer shown; the rank follows the indexed price (see below); interpolated from a histogram (`approximate: true`) beyond 20000 products |
| `list_category_filters` | indexed attributes of `GET /products/fields/filters/{id}`, then the other typed attributes of `GET /category/{id}` `attributesConfig`, plus the brand; bounds and values from aggregations of `POST /products` (filters without any value left out). `search_products.filters` accepts these keys and no other | yes |
| `get_product.attributes` | `attributes.indexedAttributes`, named and ordered by `GET /category/{id}` `attributesConfig` | yes |
| `criteria` (`get_product`, `compare_products`) | keys of `impactScoreConfig.criteriasPonderation` (`GET /category/{id}`) joined to the product's `scores.<key>`: `scoreOn20` is `relativ.value × 4`, `weightPercent` the matrix weight over the weights of the measured (not virtual) criteria the product fills in, in methodology 2 only; in methodology 1 an imputed (virtual) score counts and is flagged `imputed`, and no weight is given (`EcoScoreAggregationService`); a criterion without `relativ` is listed without score; composite scores (`ENERGY_CONSUMPTION`, `DURABILITY`) are left out; a criterion of `impactScoreConfig.brandCriteria` is an entry of `type: brand` with the name, `source`, `edition`, `sourceUrl` and note of `explain_impact_score` (GOU-4451), listed only when the product has its value: without it, its weight is spread and it is never a missing criterion. A score of methodology 3 (GOU-5825) is not computed here: the criteria are front-api's `scores.impactScore.criteria[]` (`GET /products/{gtin}` only), with `status` (`known`, `unknown`, `notApplicable`), `scoreOn20` = `relativeValue × 4` (the low value of the category for an unknown criterion), `weightPercent` = `maxPoints × 5` (the weight over the criteria that count), `points` and `maxPoints`, and `valueLabel` for a criterion read in a value table (front-api's `valueLabel`: the value read for the product, `R32` or `OLED`, where the stored number alone would read `0`); the criteria that do not apply come last, without score. A category in version 3 without that detail (a score of the version before still shown until the batch, or a score front-api does not explain) gives no criteria: the score alone, with its own `methodologyVersion` | methodology 2: Σ `weightPercent × scoreOn20` / 100 is the ImpactScore within 0.01. Methodology 1 has no weight: the api gives a missing criterion its missing-value fallback, not exposed, and the matrix weights gave 11.67 or 12.71 for an air conditioner shown at 12.5 |
| `explain_impact_score.criteria` | the same matrix, names from the attribute's `scoreTitle` (else `name`); `weightPercent` from methodology 2. In methodology 3 (GOU-5825), from `impactScoreConfig.criteria[]`: `reason` and `reasonSources` (why the weight), the frozen scale of the criterion (`scaleType`, `worstValue` and `bestValue` with the `unit` of the attribute, or `grades`: the score of each class, or of each value of a value table of codes such as the display technologies of a TV) and `lowScoreOn20`, the score counted for an unknown value; front-api's scores out of 5 are given out of 20 (`× 4`) | yes |
| `explain_impact_score` `scaleRevision`, `scaleDate`, `lowValueRule` | methodology 3: `impactScoreConfig.scaleRevision`, `scaleDate`, and `lowValueRule` as a French sentence (`EcoProductService.LOW_VALUE_RULES`); `positionLevels` is absent in methodology 3, and `principles` gives the rule of version 3 in place of the rule of methodology 2 (`EcoProductService.principles`: three constants, the rule in the middle; the rule of version 3 says that an unknown value counts at the low value, except a brand datum, which does not count without a value). `grades[].value` of front-api, the number a class is worth, is not served: the tools give the scores only | yes |
| `explain_impact_score.criteria` of `type: brand` | front-api `impactScoreConfig.brandCriteria` (GOU-4438): `source`, `edition` in force for the category (absent when none covers it), `sourceUrl` and the note "Donnée de marque, hors couverture"; absent while no brand criterion is active, so the other entries keep only `id`, `name`, `weightPercent` | yes |
| `find_better_alternatives.alternatives` | up to three pages of `POST /products/cards` of the product's category, sorted by `scores.ECOSCORE.value` descending and filtered as in "Better rated alternatives"; kept in that order when rated, strictly better once rounded and under the price ceiling | yes |
| `impactScoreGain` | difference of the two ImpactScores out of 20 as shown, one decimal | yes |
| `appliedFilters` | the filters sent to front-api: `impactScoreAbove` (the product's score), `capacity` (attribute, unit, product's value, bounds), `maxPrice`, `referenceNewPrice` (the product's best new offer) and `priceRule` in words | yes |
| `impactScore.methodologyVersion`, `knownCriteria`, `totalCriteria`, `possibleMin`, `possibleMax` | `scores.impactScore` of the product: `methodologyVersion` is the version of the score (the product's own, else `currentMethodologyVersion`; the category's for a product that is not rated); for a score of methodology 3 (GOU-5825), `realCriteriaCount`, `totalCriteriaCount`, and `possibleMin` / `possibleMax` rounded to one decimal, which only `GET /products/{gtin}` gives (`get_product`, `compare_products`, the reference of `find_better_alternatives`) | yes |
| `impactScore.position`, `rankedAmong`, `betterThanPercent`, `positionLevel` | `scores.impactScore` of the product (`positionLevel` is its `level`: `betterThanPercent` against the category's `positionLevels`, a position, never a grade of the score out of 20): the vertical's last scoring run, so `rankedAmong` may differ from `get_category_stats.ratedCount` (rated with an offer now); none in methodology 1 or for a product that run did not rank (`noPositionReason`: `METHODOLOGY_V1` or `NOT_IN_LAST_RANKING`, explained in the schema). A product without offer is rated and not ranked: it comes out rated with `NOT_IN_LAST_RANKING`, and a position or a count of 0 from front-api is read as none, never "0 out of 0"; no `positionLevel` for a score of methodology 3, whose position is told by `betterThanPercent` alone | yes |
| `capacity` | one indexed attribute per category (`ProductViewMapper.CAPACITIES`: `PLACE_SETTINGS`, `WASHING_CAPACITY`, `TOTAL_VOLUME`, `OVEN_CAPACITY`, `DIAGONALE_POUCES`, `STORAGE_CAPACITY`); a category search reads `POST /products/cards`, whose cards carry them without sourcing | yes |
| `energyClass` | indexed `CLASSE_ENERGY`, the label the site shows; else EPREL `energyClass` with its plus signs restored (`AP` is `A+`) | yes |
| `lowestPrice`, `medianPrice`, `medianMerchant`, `historySince` | `trend.historicalLowestPrice` (else `history.lowest`), any merchant; usual price (`ProductViewMapper.usualPrice`, GOU-3000): the median of the entries of `history.entries` whose `datasourceName` is the merchant of the shown offer of the condition, named in `medianMerchant`, when it has 3 entries, capped by the median of all entries (then no `medianMerchant`); none when that merchant has fewer than 3 entries (GOU-3205; `mcp.usual-price-merchant-only: false`, env `MCP_USUAL_PRICE_MERCHANT_ONLY`, falls back to the median of all entries); date of the first entry. Prices keep their cents | yes; each price change counts once, whatever its duration. Entries recorded before GOU-3000 have no merchant: they only count in the median of all entries |
| `lastVariation`, `lastVariationMerchant` | `trend.variation` and `trend.lastPriceDatasourceName`: front-api compares the best offer with its merchant's previous price when the history has one, else with the previous best price (`PriceTrend.of`) | yes; a `lastVariationMerchant` other than the best offer's merchant is a change of best offer, not a merchant's price change |
| best offer, `newOffers`, `usedOffers` | `offers.offersByCondition`: offers with a `/contrib/` link, cheapest first, equal prices by merchant name then new before used (`ProductViewMapper.OFFER_ORDER`) | yes |
| `list_category_filters` values | the 25 most frequent values, in the order of the attribute's `parser.tokenMatch` when its `attributeValuesOrdering` is `MAPPED` (front-api returns them by count) | yes |
| `list_category_filters` `valueLabels` | the French `label` front-api gives to a bucket, from the `values` block of `attributes/<KEY>.yml` (ADR 0025, section 10); only the values that have one, absent otherwise. A filter takes the value, never the label | yes |

`newPrice` leaves out the products whose cheapest offer is used: the index keeps the cheapest offer of
any condition only. A sub-category applies its `activatedFilters` exactly as its page does.

`get_category_stats` reads the index, which keeps offers older than two days until the product is aggregated again,
while front-api shows the offers of the last two days only. `newPrice.min` or `max` may be such an offer, below or above
every offer shown; `withActiveOffersCount` and `newPrice.newOfferProductsCount` count the products with such an offer
only; the quartiles take the offer shown of the product at their rank in the indexed order. These figures stay as they
are until the index holds the offers front-api shows: computing them on the offers shown would read every product of the
category.

A rank at or beyond 10 000 (front-api's result window, `CategoryStatsService.RESULT_WINDOW`) is read from the end of
the descending order (`atRank`). front-api sorts the stale ImpactScores (those it does not show) last in both
directions, so the mirror holds only if the filters leave none: the range filter on `scores.ECOSCORE.value` does, in
every methodology, since front-api adds to it its own rule of the scores shown (GOU-4666, GOU-5825).

### Tool results

Every tool publishes the JSON Schema of its result (`outputSchema`) and returns it as
`structuredContent`; the SDK copies the same JSON into the text content for clients that do not read
it, so an answer travels twice. The schema is generated from `ToolResults`: a component is required
unless it is `@Nullable`, and absent values are left out.

- GTINs are strings of 13 digits or more, as in the product URL (`0684910432559`).
- `get_product` and `find_used_alternatives` do not repeat `product.bestOffer` in their offer lists,
  which give the next 3 (5 used) offers after it.
- `list_categories` has no description: front-api only has the SEO text of the category pages.

## Prompts

| Prompt | Arguments | Request |
|---|---|---|
| `choisir-un-appareil-sobre` | `categorie` (required), `budget`, `contraintes` | Appliances of a covered category ranked by ImpactScore, within a budget and constraints |
| `comparer-avant-achat` | `produit1`, `produit2` (required), `produit3` | Comparison of 2 or 3 products, GTIN or name |
| `neuf-ou-reconditionne` | `gtin` (required) | New price against used and refurbished offers of a product |

Each prompt returns one French user message that names the tools in order: `list_categories` first, no ImpactScore
outside the covered categories, used and refurbished offers, affiliate links said. The texts state facts and promote
no product. They are SDK prompt specifications (`NudgerPrompts`, registered by `McpPromptConfig`): an argument that
is missing, longer than 200 characters or, for `gtin`, not 8 to 14 digits is a JSON-RPC `INVALID_PARAMS` error with a
French message only. Arguments are never logged. The `resources` capability stays announced without resources.

## Run locally

front-api must run on `localhost:8082` (see the root README, "Running Locally").

```bash
mvn -pl mcp-server -am -DskipTests package
MCP_SHARED_TOKEN=<frontend shared token> java -jar mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar
```

The server listens on port `8090`, endpoint `http://localhost:8090/mcp`. Without front-api it
still starts and lists its tools; tool calls then answer "Nudger est momentanément
indisponible".

Inspect it with the MCP Inspector:

```bash
npx @modelcontextprotocol/inspector
```

Then choose "Streamable HTTP", the proxy connection and the URL
`http://localhost:8090/mcp?client=claude`. The proxy calls without `Origin`. The direct mode calls
from the browser: its origin is not in `mcp.allowed-origins` and the server has no CORS
configuration.

## Errors and limits

What an agent gets when a call goes wrong (ADR 0022, amendment of 2026-11-28):

| Case | Answer |
|---|---|
| Invalid input, or front-api HTTP 413, 414 (too large) | Tool error, French message saying what to change; not retryable |
| front-api HTTP 400, 422: a request mcp-server built wrong (logged at ERROR) | Tool error "erreur interne" |
| Unknown category id | Tool error (a note for `search_products`) listing the valid ids and the closest one |
| Unknown product, front-api 404 | Tool error "introuvable" |
| front-api down, slow, HTTP 429 or 5xx, or HTTP 401/403 (logged at ERROR) | Tool error "momentanément indisponible" |
| Every front-api permit taken | Tool error "très sollicité, réessaie dans une minute" |
| Tool call budget of the address spent (30 per minute, 300 per day) | Tool error "Limite atteinte" with the limit, when the next call is possible, the open data page and the contact page; front-api is not called |
| Over a limit of HTTP requests | HTTP 429, JSON-RPC error body, `Retry-After` in seconds left |
| Malformed message (bad JSON, batch, no `method`) | HTTP 400, JSON-RPC error object only |
| Browser `Origin` outside `mcp.allowed-origins` | HTTP 403; WARN with the origin, one line per minute at most |

The tool call budget (`ToolCallBudget`, ADR 0022, amendment of 2026-12-28) counts every accepted `tools/call` of the
public port per client address, an IPv6 address for its /64: a fixed minute, and a calendar day in Paris. `initialize`,
`tools/list` and the prompts do not use it, and a refused call uses neither counter. Claude and ChatGPT are exempt,
recognized by the published ranges of their servers only (`ExemptRanges`), never by `User-Agent` or `?client=`. The
counters are in memory: a restart clears them.

Search engines: every response carries `X-Robots-Tag: noindex, nofollow`, and `GET /robots.txt` answers
`User-agent: *` / `Disallow: /` in `text/plain`, outside the rate limit (`CrawlerDirectivesFilter`, GOU-3656).
Caddy must proxy `/robots.txt` as well as `/mcp` for crawlers to read it.

A tool error text is the message followed by one line separator: the SDK appends the root cause
message, empty for these errors.

Bounds checked before any front-api call: `query` 200 characters, `categoryId` and
`subcategoryId` 64, filter key 64, filter value 100, 10 filters, 25 values per filter, 10 GTIN in
a comparison list.

The `inputSchema` publishes these bounds too, so the SDK refuses a value outside them before the tool
runs, with its own message in the JVM's language. The filter bounds come from the annotations of
`ToolInputs.ProductFilter`; the Spring AI 2.1.0 schema generator ignores the annotations of tool
method parameters, so `ToolInputConstraints` adds the bounds of the top-level arguments.
`sortBy` is one of `impact`, `prix`, `price`; `condition` one of `neuf`, `occasion`, `reconditionné`,
`new`, `used`, `refurbished`; `limit` at least 1, and a limit above 20 is brought down to 20 with a
note; `minImpactScore` 0 to 20; `maxPrice` above 0; a GTIN matches `^\s*\d{8,14}\s*$`; `gtins` holds
2 or 3 of them; for `find_better_alternatives`, `maxPrice` above 0 and `limit` at least 1 (brought down to 20 with a
note). Both listeners go through the SDK. The services keep the same checks, with French
messages, for any other caller.

## Configuration

| Property | Environment | Default | Role |
|---|---|---|---|
| `mcp.front-api-url` | `MCP_FRONT_API_URL` | `http://localhost:8082` | front-api base URL |
| `mcp.shared-token` | `MCP_SHARED_TOKEN` | empty | Sent as `X-Shared-Token`; never committed |
| `mcp.site-base-url` | `MCP_SITE_BASE_URL` | `https://nudger.fr` | Base of every link handed to agents |
| `mcp.known-clients` | | `claude, chatgpt, ...`, then directories | Accepted `client` slugs, others become `autre` |
| `mcp.allowed-origins` | | `https://nudger.fr`, `https://beta.nudger.fr`, `https://claude.ai`, `https://claude.com`, `https://chatgpt.com`, `https://chat.openai.com`, `https://chat.mistral.ai` | Browser origins accepted in `Origin`; a request without `Origin` always passes |
| `mcp.rate-limit.requests-per-minute` | | `300` | Requests per minute and per client on the public port, any path but `/actuator` and `/robots.txt`; IPv6 per /64 |
| `mcp.rate-limit.global-requests-per-minute` | | `1200` | Requests per minute for all clients: hard cap that protects front-api |
| `mcp.rate-limit.global-non-exempt-requests-per-minute` | | `900` | Part of the global limit that the clients outside the exempt ranges use together; the rest is kept for the assistants. `0`: all of it |
| `mcp.rate-limit.tool-calls-per-minute` | | `30` | `tools/call` per minute and per address outside the exempt ranges; `0` disables it |
| `mcp.rate-limit.tool-calls-per-day` | | `300` | Same, per calendar day in Paris; `0` disables it |
| `mcp.rate-limit.anthropic-ranges` | | Published ranges of Claude | Exempt from the tool call budget |
| `mcp.rate-limit.openai-ranges-url` | | `https://openai.com/chatgpt-connectors.json` | Published ranges of ChatGPT, exempt too. An invalid or unreachable list keeps the last valid one, at startup the copy of the JAR (`chatgpt-connectors.json`). Empty: that copy only |
| `mcp.rate-limit.openai-ranges-refresh` | | `12h` | Time between two readings of that list; `0`: the copy of the JAR only |
| `mcp.rate-limit.cloudflare-ranges` | | Cloudflare ranges | Edges whose `CF-Connecting-IP` is trusted |
| `mcp.bulkhead.max-concurrent-calls` | | `32` | Concurrent front-api calls, both listeners together |
| `mcp.bulkhead.acquire-timeout` | | `1s` | Longest wait for a front-api permit, then "très sollicité" |
| `mcp.connect-timeout` / `mcp.read-timeout` | | `2s` / `10s` | front-api timeouts; the slowest legitimate call, a site-wide text search, takes up to 7.2 s |
| `mcp.default-results` / `mcp.max-results` | | `5` / `20` | Products per search |
| `mcp.internal-listener.enabled` | | `false` | Starts a second listener, same `/mcp` endpoint and tools, not throttled |
| `mcp.internal-listener.address` | | `127.0.0.1` | IP literal the internal listener binds to |
| `mcp.internal-listener.port` | | `8095` | Fixed port of the internal listener, different from `server.port` |
| `mcp.analytics.plausible.enabled` | | `false` | Sends the `MCP init` and `MCP call` usage events to Plausible; only a JVM with the `prod` profile sends, so beta never does |
| `mcp.analytics.plausible.host` | | `https://plausible.nudger.fr` | Plausible base URL, events go to `<host>/api/event` |
| `mcp.analytics.plausible.domain` | | `mcp.nudger.fr` | Dedicated Plausible site of the MCP server, never `nudger.fr`; host of the event URLs |
| `mcp.analytics.plausible.queue-capacity` | | `1000` | Events waiting to be sent; beyond, an event is dropped, never waited for |
| `mcp.analytics.plausible.timeout` | | `2s` | Timeout of one call to Plausible |
| `spring.boot.admin.client.enabled` | | `false` | Registration with Spring Boot Admin; open4goods-config sets it with `url` and `username` |

The internal listener is for trusted internal agents only (the Question pages agent, ADR 0023).
`RateLimitFilter` skips the requests whose local port is `mcp.internal-listener.port`; the public
port keeps both limits on every path but `/actuator`. The internal listener has no tool call budget either. Both listeners share the front-api bulkhead.

## Install URL per client

Give each client its own URL so its clicks can be told apart:
`https://<host>/mcp?client=claude`, `...?client=chatgpt`, and so on. A missing or unknown
value is recorded as `/mcp/autre`.

A directory that publishes the server gets its own slug instead, so its clicks can be counted:

| Slug | Where the URL is published |
|---|---|
| `registry` | Official MCP Registry `server.json`, hence every catalogue that reads it (GitHub MCP Registry, VS Code, Glama, PulseMCP...) |
| `mcpso`, `mcpservers`, `lobehub` | Submission forms of mcp.so, mcpservers.org, LobeHub |
| `awesome` | GitHub awesome-lists |
| `docker`, `raycast` | Docker MCP Catalog, Raycast MCP Registry |
| `cline` | Cline MCP Marketplace |

Install manifests for directories (`server.json` of the official registry, Cursor, Gemini CLI, Cline) live in
[open4good/nudger-mcp](https://github.com/open4good/nudger-mcp), under the MIT License.

Directory slugs come after the assistants in `mcp.known-clients`: the list is also the client families
matched in `clientInfo.name`, first match wins. Launch posts and articles link to
https://nudger.fr/assistant-ia, whose install URLs carry the assistant slugs.

## Deployment

| | Beta | Prod |
|---|---|---|
| Public URL | `https://beta.mcp.nudger.fr/mcp` | `https://mcp.nudger.fr/mcp` |
| JVM | `127.0.0.1:8090`, unit `nudger-jvm@mcp-server` | same |
| Config | open4goods-config `configs/beta/mcp-server/application-active.yml` | `configs/prod/...` |
| Token | `O4G_MACHINE_TOKEN` of the `beta` environment, tree `mcp.shared-token` | `prod` environment |
| Spring Boot Admin | `O4G_SBA_PASSWORD`, tree `spring.boot.admin.client.password`; `https://beta.sb-admin.nudger.fr` | `https://sb-admin.nudger.fr` |
| Plausible events | never (no `prod` profile) | `mcp.nudger.fr` site, once enabled in open4goods-config |

- The JAR ships with the backend: `testAndPublishBeta.yml` on every merge, `releaseDeployProd.yml` at a release.
  `publish-jars.sh` restarts it after front-api; it skips the service while `latest/mcp-server-latest.jar` is absent.
- `O4G_MACHINE_TOKEN` is a coupled secret: rotate it with `serviceSecrets.yml service=all`.
- Internal listener: off by default, see below. Caddy never proxies it.
- Health: `curl -s http://127.0.0.1:8090/actuator/health` on the host. Logs:
  `/opt/open4goods/logs/nohup-mcp-server.log`.
- Usage: Micrometer metrics (`/actuator/metrics`, loopback only) and Spring Boot Admin for operations,
  Plausible events for the product, Kibana for the clicks. What is measured, what is never collected
  and how to read it: [MCP server usage](../docs/operations/mcp-usage.md).
- Smoke test from anywhere:

```bash
curl -s -X POST 'https://mcp.nudger.fr/mcp?client=autre' -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### Internal listener

Not enabled in beta nor prod yet. To open it to the Question pages agent, enable it in
open4goods-config, bound to the agent runner's Docker network gateway, and allow its port from
that network only in the host firewall (fleet). Never add it to Caddy. The agent then calls
`http://<gateway>:8095/mcp?client=<slug>`.

```yaml
# configs/<env>/mcp-server/application-active.yml (sketch, values to be decided)
# mcp:
#   internal-listener:
#     enabled: true
#     address: "<Docker network gateway of the agent runner>"
#     port: 8095
```
