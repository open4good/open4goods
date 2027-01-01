# Nudger Front API

This module provides the REST endpoints used by the Nuxt 3 frontend. It exposes data aggregated by other open4goods modules and is secured with JWT tokens.
The former `/api/v1/search` endpoint was removed from this module.
The main REST endpoints are provided by the `ProductController` class.
Use the main `api` service for search operations.

## Default Port

The application runs on **port 8082** by default (`server.port` in `application.yml`). This keeps it separate from the main API on port 8081.

## Security

Security is enabled by default using JWT authentication. For local testing it can be disabled by setting
`front.security.enabled=false` in `application.yml` or via an environment variable.
To allow the Nuxt frontend running on a different host during development, configure the list of allowed
CORS origins using the `front.security.cors-allowed-hosts` property. You can override the default value
via the `FRONT_SECURITY_CORS_ALLOWED_HOSTS` environment variable. By default it permits requests from
`http://localhost:8082`.

Additional properties configure token generation:

- `front.security.jwt-secret` - secret key used to sign JWT tokens.
- `front.security.access-token-expiry` - duration before an access token expires (default `PT30M`).
- `front.security.refresh-token-expiry` - duration before a refresh token expires (default `P7D`).

Only access tokens carry the claim `token_use=access`, and `POST /auth/refresh` answers 401 to any token that holds it:
a stolen access token cannot become a longer session (GOU-4884). A refresh token never carries it. The token comes in the
cookie `refresh-token`; without it, or empty, the answer is 401 too (GOU-4887). The other way round, a `Bearer` token
without `token_use=access` is refused (401) on every path: a refresh token only renews a session (GOU-4893). The Nuxt
server applies the same rule to its session cookie, so front-api is deployed before the frontend, or with it.

The Metriks workflow reads `/api/metriks/**` with its own key, `front.security.metriks-key` (GOU-4498), sent raw in
the `Authorization` header (`curl -H "Authorization: $KEY" .../api/metriks/<segment>`). The key grants
`ROLE_METRIKS` alone and only on `/api/metriks/<segment>`; anywhere else it authenticates nothing (401). The
`/api/metriks/**` paths require `ROLE_METRIKS`: the shared token does not open them. Spaces, line breaks and
control characters around the header value or the configured key are ignored (`trim()`), and the comparison only
happens when neither is blank once trimmed. Without the property (the default), or with a blank one, no Metriks key
is accepted. On beta and prod the key comes from the GitHub Environment secret `FRONT_API_METRIKS_KEY`, rendered into
the config tree as `front.security.metriks-key` (GOU-4499, see `docs/operations/prod-service-secrets.md`): never set
it in `application-active.yml` nor as `FRONT_SECURITY_METRIKS_KEY` on the hosts. It is a hex value without any
`Bearer` or `Basic` prefix, which the other filters would take and refuse.

QA opens the admin pages of the beta with `POST /auth/service` (GOU-4879): the `X-Service-Token` header is compared, by
its SHA-256 and in constant time, with `front.security.service-login.token-sha256`, and the answer is one access token
(`{"accessToken": ...}`: `amr=service`, `ROLE_ADMIN_READ` alone, 30 minutes at most, refused by `/auth/refresh`). It
answers 404 unless `front.security.service-login.enabled` is on, the fingerprint is valid and the active profiles hold
`beta` without `prod`. Hidden from the OpenAPI contract. Procedure: `docs/operations/beta-service-login.md`.

With this configuration all calls stay on the same origin and the built-in CORS
rules apply correctly.

## Rate limiting

Requests are limited using an in-memory token bucket. Defaults can be changed in
`application.yml`:

- `front.rate-limit.anonymous` - requests per minute allowed for unauthenticated users.
- `front.rate-limit.authenticated` - requests per minute allowed for authenticated users.

When limits are exceeded the API responds with HTTP `429 Too Many Requests`.

Only the visitor questions endpoints enforce `front.rate-limit.anonymous` today (`RateLimitService`, fixed
one-minute window per IP and per endpoint family, in memory, per instance). The other endpoints are not
limited yet: `authenticated` is not applied anywhere.

## Visitor questions (ADR 0023, GOU-2815)

A visitor asks a buying question, answers a short grill, an agent run writes an article, an editor validates it.
This module serves the public and editor endpoints; the `api` module orchestrates the runs (lot 4).

- **Feature flag**: `front.questions.enabled`, `false` by default. Every endpoint answers 404 while it is off.
  Enable it on beta through `open4goods-config`; prod stays off.
- **Store**: Elasticsearch index `questions`, document `QuestionRequest` (module `model`), repository
  `QuestionRepository` (module `product-repository`), shared by front-api and `api`. Writes use optimistic locking
  (`seq_no`/`primary_term`): a concurrent change is a 409.
- **Statuses** (`QuestionStatus`): `submitted`, `grill_ready`, `grill_answered`, `generating`, `awaiting_review`,
  `published`, `rejected`, `expired`. front-api moves `submitted` to nothing, `grill_ready` to `grill_answered`
  (visitor), `awaiting_review` to `published` / `rejected` / `grill_answered` (editor) and `published` to
  `grill_answered` (editor regeneration). The rest belongs to `api`, which polls `grill_answered` for the article run
  (a regeneration is a `grill_answered` request carrying `regenerationNote`, `runId` and lease cleared) and writes
  `runId`, lease, `grill`, `reformulation`, `articleJson`, `articleTitle`, `slug`.
- **Public endpoints** (`QuestionsController`, `ROLE_FRONTEND` or editor):
  `POST /questions` (hCaptcha verified before anything else, 3 questions per IP per rolling day, IP stored as a
  salted SHA-256 only), `GET /questions/suivi/{token}`, `POST /questions/suivi/{token}/grill`,
  `GET /questions/similar?q=`, `GET /questions/pages?vertical=` (list, global without `vertical`),
  `GET /questions/pages/{vertical}/{slug}`.
- **Editor endpoints** (`QuestionsEditorController`, `ROLE_SITEEDITOR`): `GET /questions/editor`,
  `GET /questions/editor/{id}`, `POST .../approve`, `POST .../reject {motif}`, `POST .../regenerate {note}`.
  `regenerate` also works on a published page, which is withdrawn until the new article is approved.
- **Email**: approval and refusal notify the visitor once through `ContactMailService`; the address is deleted from
  the document when the status changes, before the send, whatever the send result. A question that expires or is out of scope is ended by `api`, which deletes
  the address without any send; a `failed` one keeps it until the editor decides.
- **Privacy**: the typed question, the email and the tracking token are never logged (the access log masks
  `/questions/suivi/{token}`; `QuestionsExceptionHandler` logs no message or payload). Public DTOs carry only the
  reformulation and the article.
- **Affiliation**: `/questions/` is an accepted `from=` prefix (`AffiliationService.CONTENT_PATH_PREFIXES`,
  `affiliation-content-path.ts`).

## Search sort tie-break

An explicitly sorted `/products/search` page ends on
`ProductRepository.stableSortTieBreak()`: `gtinInfos.normalizedGtin14`
ascending (the GTIN zero-padded to 14 digits, a keyword with doc values),
missing values last, so ties such as equal ImpactScores keep their position
between requests and pages. Never sort on `id`: it is mapped without doc values
and Elasticsearch rejects the whole search, which made every sorted listing
return a 500 (GOU-1940). `ProductRepositorySortTieBreakIT` checks both against
the production mapping.

The same rule holds for every field `/products/fields/sortable/{verticalId}`
lists: a leaf with doc values. `MODEL` has none, so it is not a sort field
(400), and a shared filter (`globalTechnicalFilters`) on an attribute the
vertical does not configure is listed neither as a sort nor as a filter
(GOU-4871). `SearchServiceAggregationBoundTest` checks every vertical. The
category page falls back on its default sort when a link carries another field.

When the ImpactScore leads the sort, a script key
(`ProductRepository.currentImpactScoreSort`) comes first: products rated with
their vertical's current methodology, then stale scores and unrated products,
in both directions (GOU-4588). A product without offers needs the vertical's
current revision of the matrix too (GOU-4734, `docs/impactscore/v2-design.md`
4.2), unless `impactscore.score-without-offers-verticals` lists the vertical.
The requested score order and the GTIN
tie-break follow.

The category page server-renders its listing with the default sort
(ImpactScore descending) and reuses it after hydration only while that sort is
still applied. A failed search shows an error with a retry action instead of
the previous listing.

## Score filters and aggregations

`POST /products` filters and aggregates a criterion on `scores.<KEY>.value`, the raw value: `relativ.value` is not
indexed (ADR 0026). The published keys are the `availableImpactScoreCriterias` of the vertical, then the keys of its
active matrix that this list does not hold. The product page aggregates every key of the active matrix, and one refused
key makes the whole request a 400 (GOU-3803): keep both lists in `SearchService.impactScoreCriteriaKeys`.

## ImpactScore, methodology version 3 (GOU-5825)

Rules in `docs/impactscore/v3-design.md`. A vertical is in version 3 when `ImpactScoreConfig.isV3Active()` says so.
Before that, nothing below exists: no field, no file, and the JSON of a product and of a category is the same, character
for character, with or without the `v3` block of the vertical (`ProductMappingServiceTest#dormantVersionThreeBlockChangesNoCharacterOfAProductPage`,
`CategoryMappingServiceFullDtoTest#dormantVersionThreeBlockChangesNoCharacterOfACategory`). Every field below is absent, not null, when it
does not apply.

**Category** (`GET /category/{id}`, `impactScoreConfig`):

| Field | Content |
| --- | --- |
| `scaleRevision`, `scaleDate`, `lowValueRule` | The frozen scale of the category: its fingerprint, the day its bounds were read, the rule of the low values |
| `criteria[]` | One entry per criterion weighted above 0, heaviest first: `criterion`, `weight`, then its scale (`scaleType` `bounds` with `worstValue` worth 0 and `bestValue` worth 5, or `grades` with the number (`value`, what `criteria[].value` of a product carries) and the note of each class) and `lowValue`, the note counted for an unknown value. A criterion read in a value table is served as `grades` when its numbers are codes (its attribute names them in `numericMapping`: panel family of a TV, one grade per value of the table, labelled in the language of the edition; several values worth the same number have the same note), and as `bounds` when they are measures (GWP of a refrigerant) |
| `criteria[].reason`, `criteria[].sources[]` | Why the criterion has this weight, in the language of the edition, and its sources (`title`, `url`): the `v3.criteriaRationales` of the vertical. Absent when the vertical gives none |
| `criteria[].type` | `brand` for a brand criterion: weight only, it has no scale |

In version 3 the scale of the catalogue of the day is no longer published: `attributesConfig.configs[].scoring`,
`popularAttributes[].scoring` and the same field of the category summary are absent for the criteria of the list above
(the other attributes keep theirs), and `impactScoreConfig.audit`, the audit of version 1, is null.

**Product** (`GET /products/{gtin}` only, `scores.impactScore`; a list, a card and a referenced product never carry
the detail):

| Field | Content |
| --- | --- |
| `scaleRevision` | The scale the stored score was computed on, also in `scores.scores.ECOSCORE.metadatas.scaleRevision` |
| `criteria[]` | One line per criterion, heaviest first: `status` (`known`, `unknown`, `notApplicable`), `value`, `grade`, `valueLabel` (for a criterion read in a value table, the value the table read, labelled in the language of the edition: `R32` for a GWP of 675, `OLED` for a panel family of 0; then no `grade`, and no label once the attribute of the product no longer gives the stored value), `relativeValue` (the note out of 5, the low value when unknown), `weight`, `points` (out of 20; they add up to the score) and `maxPoints`. A brand criterion (`type: brand`) is listed only when the brand has a value |
| `possibleMin`, `possibleMax` | The score with every unknown criterion at 0, then at 5. Both equal the score when nothing is unknown |
| `brandCriteria[].effectiveWeight` | `maxPoints / 20` of the brand criterion: its weight over the weights counted in the score |

The detail is the breakdown of the engine, `ImpactScoreBreakdown.ofStored`, the only reading of a stored score
(`ImpactScoreV3Mapping.stored`): front-api writes no condition and computes no score. The engine gives none when the
stored score was computed with another methodology or scale revision, or when the criteria of today no longer give it
(a value completed since the batch): the product is still `RATED`, its score is shown **without its detail**, until the
next batch. The engine reads every score of the product, the whole `impactScoreMeta` and `attributes.all`: a read of
the product page must load them all (`ProductProjection.WITHOUT_VECTORS` does, `ProductImpactScoreDetailIT`).

The version served with a score is the product's own, `impactScore.methodologyVersion`, never the category's
(`currentMethodologyVersion`). Whether a score of another version is shown is the rule of
`ImpactScoreConfig.isCurrentMethodology` alone, no condition on a version is written in front-api; when such a score is
shown, it is served alone: no field of the tables above, and no calculation file
(`inVersionThreeAScoreOfVersionTwoKeepsItsVersionAndHasNoDetailNorFile`).

**Calculation file**: `GET /products/{gtin}/impact-score-calculation` (`ImpactScoreCalculationDto`, sent as the
attachment `impact-score-<gtin>.json`, cached one hour) gives everything needed to compute the score again without
any other call: the value, the scale, the weight and the points of each criterion, `countedWeight`, and `formula`, the
rule in one sentence. 404 when the product has no detail (not rated, before version 3, or a score the engine does not
explain). `inVersionThreeTheScoreComputedAgainFromTheFileIsTheDisplayedOne_forEachVertical` computes the score from the
JSON alone, for every rated vertical.

## Listing cards

`POST /products/cards` (GOU-2710) runs the same search as `POST /products`
(pagination, sort, filters, aggregations, result window, unknown vertical 404)
but returns `ProductCardSearchResponseDto`: each product is a
`ProductCardDto`, about 4 KB instead of about 50 KB for the full `ProductDto`
of a listing. Category grids, guides, the nudge tool and product alternatives
use it; the product page keeps `GET /products/{gtin}` and `POST /products`
stays unchanged for its other consumers (search page, open data, related
links, BrandShareChart).

`ProductCardMappingService` projects the full DTO, so card values follow the
same rules (fresh offers, localised names, ImpactScore exposure). A card keeps
the field names and nesting of `ProductDto` and only carries:

- `gtin`, `slug`, `fullSlug`; `base.{gtin, vertical, bestName,
  coverImagePath}`; `identity.{brand, model, bestName}`; `names.{displayName,
  cardName}`;
- `attributes.referentialAttributes` and the `indexedAttributes` (name, value,
  numeric value, no sourcing) of the vertical `popularAttributes`,
  `technicalFilters` and `ecoFilters`, plus the attribute of the active sort;
- `resources.{coverImagePath, externalCover}` and the first image (`url`,
  `originalUrl`);
- `scores.scores.ECOSCORE.{id, value}` and `scores.impactScore` (status and
  methodology version);
- `offers.{offersCount, bestPrice, bestNewOffer, bestOccasionOffer,
  offersByCondition, newTrend, occasionTrend}`, each offer reduced to merchant,
  favicon, `/contrib/` URL, condition, price and stock.

Absent values are omitted from the JSON, never replaced by zero. A frontend
listing that needs another field adds it to the card DTO (and to the golden
file `src/test/resources/fixtures/product-card-tv-listing.json`, regenerated
with `-Dgolden.update=true` in `ProductCardMappingServiceTest`), not back to
the full DTO.

### One entry per line (GOU-5763)

In a vertical whose variants are on (`variants.enabled` of its YAML, or
`variants.enabled-verticals`, ADR 0031 section 4), `POST /products/cards` and
`POST /products/counts` hold one entry per model and capacity instead of one per
page. It needs `joinedOffers=true`, the `verticalId` of a vertical with its own
index and no text query: the words of a query may name a colour that the head of
the line does not have. The admin view (`excludedCauses` filter) keeps one entry
per page too.

- `LineOffersQuery` keeps the line heads and the pages alone on their line. The
  sort, the filters and the aggregations on the price, the number of offers, the
  conditions and the colour read runtime fields computed from `modelGroup.line`,
  new and second-hand apart, for the market of the edition. A bucket counts while
  its best offer is fresh. Without any fresh bucket (page not summarised yet,
  summary out of date), the page keeps its own indexed values.
- When the filters only accept new offers, or only second-hand ones, the price and
  the number of offers are those of that bucket. A count reads the bucket of its
  own filters.
- `offers.line` (`ProductLineDto`) gives the same values to the card: number of
  offers, lowest price, new and second-hand prices with the page that has each,
  and one page per colour label of the edition, the cheapest in the condition that
  the filters ask for (in both when it has no offer there): "Bleu nuit" and
  "Bleu clair" are two entries of the colour `BLUE` in French, one "Blau" without
  `shade` in German. It comes from the source of the head
  (`ProductVariantsService.card`), without any other read. `names` is then the
  name of the line, without colour, with its memory when the model has several for
  that capacity (`256 Go, 8 Go RAM`). `bestPrice`, `bestNewOffer` and the other
  offers stay those of the page.

`POST /products`, `POST /products/search`, `GET /products/suggest`, the category
top products and the brand scores keep one entry per page. The top products of a
brand page keep one page per commercial model.

In such a vertical, the searches with a text (`POST /products/cards`,
`POST /products/search`, `GET /products/suggest`) keep one entry per page but show
the offers of its exact duplicates (`modelGroup.twins`), like the page they open.
`JoinedOffersQuery` then recognises a joined page by the start of its
`modelGroup.lineKey`: it has no `duplicateGroup`. Never add these offers to
`modelGroup.line`, which already holds them. The Google CSS feed has its own rule:
`SameProductViewService.isEnabled`, or `variants.enabled` or `variants.google` of
the YAML (`CssDuplicateOffers.carriesDuplicates`, GOU-5783). It does not read
`variants.enabled-verticals`, which turns the lines on here.

## Counts per choice

`POST /products/counts?verticalId=<id>` (GOU-5127) returns the number of
products of up to 40 filter sets, e.g. one per choice of a category page
(budget, condition, Impact Score tier, screen size):

```json
{ "counts": [
  { "key": "budget", "filters": { "filters": [
    { "field": "price.minPrice.price", "operator": "range", "max": 550 } ] } },
  { "key": "all" } ] }
```

gives `{ "budget": 838, "all": 2174 }`. Each number is the total of
`POST /products/cards` for the same vertical, edition and filters: a usage cost
bound is read at the electricity price of the market in both. The client composes
the complete filters of a choice (base of the page, active choices of the other
groups, this choice); the server knows nothing about the groups.

- `SearchService.countProducts` sends one Elasticsearch request (`size: 0`, one
  `filters` aggregation) on the index, the product scope and the filter
  translation of the search. A `rankingPercentile` filter also needs the number
  of ranked products of the vertical, read apart once per hour and shared with
  the search.
- 400 for more than 40 counts, a missing or duplicate key, or a field the
  vertical does not declare. Allowed: the filter fields of the vertical (see
  `GET /products/fields/filters/{verticalId}`), the `ranking` of an allowed
  score and the text value of an allowed numeric attribute. The search accepts
  other fields and finds nothing.
- Same caches as the listing: one hour in memory, one hour public.

## Global search relevance

`SearchService.globalSearch` (`POST /products/search/global`, page
`/rechercher`) applies relevance rules held by `GlobalSearchRelevance` and
configured under `front.global-search` (GOU-2029). They never reach
`SearchService.search` (category pages, `/products/search`), except the category
names below: `SearchServiceTest` pins the query it sends.

- **Ranking** of both levels (category groups and long tail): text score, plus
  a `match_phrase` bonus on `offerNames` (`phrase-boost`, `phrase-slop`), plus
  `offers-count-weight` x `log1p(offersCount)` (`function_score`, `boost_mode`
  `sum`), so that at comparable relevance the product sold by more merchants
  comes first. Freshness stays a filter (`lastChange`), not a score.
- **Category named in another language** (GOU-5361): offer names are French, so
  in an edition whose language is not French, a query equal to the singular
  (`productType`) or plural (`verticalHomeTitle`) name of an enabled vertical
  in that language also matches every product of the vertical
  (`SearchService.categoryNamedBy`; case, accents and hyphens ignored).
  `Kühlschrank` does not name the `Weinkühlschränke`. Equal scores are ordered
  by the root `offersCount` (all markets). The rule also applies to the filtered
  search and its filter counts (`/products/search`). The French queries do not
  change.
- **Accessories**: a product is an accessory when one of `accessory-terms`
  (or its plural with `s`) starts its offer name, within
  `accessory-head-words` words. Elasticsearch checks it with an `intervals`
  query filtered on `interval.start`: the field analyzer folds accents and
  case, and a term further in the name ("lave-linge avec filtre
  anti-calcaire") does not count. Positions of the multi-valued `offerNames`
  run on from one value to the next, so only the first indexed offer name is
  checked. When the normalized query contains one of the terms, nothing
  changes. Besides these head terms, when the query does not use the words
  itself, a name is also an accessory of the requested object with
  `pour <query term>`, `<accessory term> de/du/des <query term>` (one word
  tolerated in between) or the word `compatible` (GOU-2077); query terms are
  the whole query and each word of 4 letters or more, accents, case and
  hyphens ignored (`lave-linge` = `lave linge`). These words, the query stop
  words and the articles of the foreign head rule below follow the query
  language (`SearchLanguage`, GOU-4418): French for a French `edition`
  (the lists above, unchanged), `for` and `of` for `en`; the German words
  (`für`, `von`, `der`...) serve a German `edition`. `thermostat` only counts
  followed by `pour` or an appliance name, and "Lave-linge pour petits
  espaces" stays a product. `accessory-phrases` hold expressions that count
  anywhere in the name (`meuble tv`, `kit calfeutrage`...), for products
  without a category whose object comes after the 3rd word (GOU-2235). The
  long tail also sets apart the products whose `nature` is `ACCESSORY` or
  `SPARE_PART` (`longTailAccessoryQuery`); that clause is not used for the
  demotion in the category groups, so a product of a vertical is never
  demoted because of `nature`. Otherwise accessories are demoted in the category groups
  (`boosting`, `accessory-negative-boost`) and leave the long tail for the
  additive `accessoryResults` field (at most `accessory-results-limit`).
- **Foreign head names** (GOU-2474, long tail only): spare parts sold without
  merchant category name the object after the part ("Ressort Lave-linge -
  Twinstar", "Roue Panier Lave-vaisselle Bosch"), with neither `pour` nor
  `de`. The object of the query is the query without its leading and trailing
  brands (product `BRAND` and `known-brands`), articles, `head-modifiers`
  (`mini`, `compact`, `machine`, `série`, `lot`...) and words holding a digit
  (`lave-vaisselle bosch` gives `lave vaisselle`); the head of a name is its
  first word once the same words and the parenthesised parts are skipped
  ("Bosch Série 4 Lave-vaisselle ..." and "WW10T654DLH Lave-linge Samsung"
  start with their object). A long tail candidate is set apart when one of its
  offer names holds the object after another head and none starts with it, so
  "xiaomi poco m5 smartphone" does not set apart a product also named
  "Smartphone C21". The check runs in Java on the candidates read (the index
  cannot express it). Every long tail candidate is checked, with or without
  `datasourceCategories` (GOU-2497: "Kit de superposition lave-linge" in
  `KIT DE SUPERPOSITION`, "Wewoo Connecteur TV" in `ANTENNE` carry no
  accessory marker); `foreign-head-uncategorized-only: true` restores the
  GOU-2474 scope (products without category only). A query naming the part
  (`ressort lave-linge`) has that part as object, so nothing is set apart; a
  query naming an accessory term disables the rule as above. The products set
  apart join `accessoryResults`, merged by score with the Elasticsearch
  accessories. `foreign-head-enabled: false` turns the rule off. Vertical
  groups and `nature` are not affected. Known limit: a name that starts with
  the object ("Téléviseur Intelligent Lg, Téléviseur Infrarouge" for a remote)
  is kept.
- **Long tail** (`missingVerticalResults`, products without a vertical): only
  products with a fresh offer (`OfferFreshnessService`), an image and a
  readable title. The index holds neither `coverImagePath` nor an indexed
  image URL for these products, so the check runs in Java: the service reads
  the first `(page + 1) x pageSize x long-tail-over-read` candidates with a
  light source, keeps the displayable ones in order, serves the requested
  slice and fetches only that slice in full. An image is a cover or a merchant
  image that is not a placeholder (`noimage`). A readable title is an offer
  name of at least `min-title-words` words, one of them alphabetic, at least
  `min-title-word-length` letters long and other than the brand.
- **Post-filter limits**: `missingVerticalPage.totalElements` is exact when
  every candidate was read; otherwise it is the Elasticsearch total scaled by
  the share of displayable candidates read, so the last pages announced may be
  shorter or empty. At most `long-tail-max-candidates` candidates are read:
  `totalPages` is capped at `long-tail-max-candidates / (pageSize x
  long-tail-over-read)` (20 pages of 20).
- **Typo tolerance** (global search only): when the category groups, the long
  tail (`totalElements`) and the accessories are all empty, the search runs
  once more with `fuzziness: AUTO` and `prefix_length: 1` on the same
  `multi_match` ("lave linge hisence" finds the Hisense washing machines). Only
  for a query holding a letter and no digit (`SearchService.isTypoTolerant`):
  a model reference or a GTIN with one character changed names another
  product. The first pass and `SearchService.search` never tolerate typos.

### Disabled verticals

The products of a vertical with `enabled: false` stay out of every query not
scoped to a vertical (GOU-3170): suggest (`/products/suggest`), global search
and the product search without `verticalId`. The list of disabled verticals is
read from the configuration (`VerticalsConfigService`) at each query. A search
scoped to that vertical still lists them: its category page and product pages
stay served with `noindex, nofollow` until the opening, for QA review.

### GTIN typed as text

A query of 8 to 14 digits (`SearchService.gtinDocumentId`) is a GTIN, in the
global search as in a category search: the text clause becomes a nested bool
whose `should` holds the usual `multi_match` and an `ids` query on the product
of that GTIN, with `minimum_should_match: 1`. A product is indexed under its
GTIN as a number, so leading zeros are dropped (`0684910432559` finds
`684910432559`). The filters do not change: the product still needs a fresh
offer, and outside a vertical it must be displayable. Any other query is sent
unchanged.

Known limit: the `multi_match` lists `attributes.referentielAttributes.BRAND.keyword`
and `attributes.referentielAttributes.MODEL.keyword`, which the mapping does
not define (`BRAND` is a plain `keyword`, `MODEL` is not indexed), so the text
search reads `offerNames` only.

## Offer freshness

front-api never serves an offer older than `front.offers.max-age` (default: the
api rule `ProductRepository.VALID_UNTIL_DURATION`, 2 days), measured from the
offer `timeStamp`; an offer without timestamp is treated as stale. An offer whose
`expiresAt` is in the future stays fresh (GOU-5705, `OfferValidity`): its feed
row was skipped, not removed. The search queries read the same rule on
`price.minPrice.expiresAt`. The api drops
such offers only when it re-aggregates a product, and the daily batch only
re-aggregates vertical products: products outside verticals (books, DVDs...)
keep their old offers in Elasticsearch (GOU-1385).

`OfferFreshnessService` is the single filter. It applies to the offer list of
the product page, the best prices (overall, new, occasion: recomputed, the
precomputed `minPrice` is ignored), the offer count and occasion flag, the
`/contrib/` links (built only for fresh offers), the SEO meta description price
range, and the search suggestion and in-memory global search price sorts. The
frontend JSON-LD `Offer`/`AggregateOffer` is built from the offer list and
count, so it follows. A product whose offers are all stale is served as a
product without offer. Price histories and trends are kept.

### Headline offer (GOU-4562)

`offers.headlineOffer` is the offer the top of the product page puts forward,
computed once by `OfferFreshnessService.headlineOffer`: the cheapest fresh
second-hand offer (`OCCASION` or `REFURBISHED`, GOU-4578) when there is one,
otherwise the cheapest fresh new offer. At equal price the order is
`AggregatedPrice.DISPLAY_ORDER` (shipping cost, then the offers of the page
before those of its twins, then merchant, then URL, then condition in
`ProductCondition` declaration order), so the same offers always
give the same headline offer. The hero opens its condition first, the frontend
JSON-LD `AggregateOffer` summarises the offers of its condition bucket (out of
stock ones left out), and the Google CSS input sends it. None of them recomputes
it, and no consumer falls back to another offer when it rejects the headline
offer.

The price range and the offer count next to the headline offer cover its
condition bucket (`ProductCondition.bucket()`): `NEW`, or every second-hand
condition, `OCCASION` and `REFURBISHED` together (GOU-4578). The Google CSS
input and the frontend JSON-LD `AggregateOffer` (GOU-4579) follow the same rule:
offers of the bucket, in the currency of the headline offer, not known out of
stock. Each JSON-LD `Offer` keeps its own `itemCondition`; the `AggregateOffer`
has none, since a second-hand bucket may mix both.

The `/contrib/` token of an offer is deterministic (no id nor date in it: the
redirect sets them), so the same offer always gets the same link.

`offers.newLastOfferSeen` / `offers.occasionLastOfferSeen` date the last offer
of each condition, stale ones included (GOU-1699): the latest of
`price.lastOfferSeen`, recorded by the api before it drops expired offers, and
the indexed offer timestamps. The frontend dates the "last known price" of a
product without offer with it; the price history only records price changes.

Each price history entry carries the merchant of its price (`datasourceName`,
absent for entries recorded before GOU-3000). The trend (`newTrend`,
`occasionTrend`) compares the best offer with its merchant's previous price when
the history has one, else with the previous best price, and names the merchant
of the compared price (`lastPriceDatasourceName`): a marketplace seller still at
1,000 EUR is stable when a cheaper merchant leaves, not up by 601 EUR.

`offers.newMerchantHistory` / `offers.occasionMerchantHistory` (GOU-3211) list
the prices of each merchant, best price or not (`price.newMerchantPricehistory`
of the api), limited to the merchants with a fresh offer of the condition:
`null` without any, and for a product without vertical. The site and the MCP
server read the usual price of the shown offer's merchant there (GOU-3215);
`newHistory` stays the best price (trend, lowest price, chart).
The `PRICE_LAST_SEEN_*` timeline events use the same date once the offers are
dropped.

The `EPREL_SPARE_PARTS_END`, `EPREL_SOFTWARE_SUPPORT_END` and
`EPREL_SUPPORT_END` timeline events add the duration declared to EPREL to the
end of placing on the market. When the vertical declares the matching attribute
(`MINGUARANTEEDSUPPORTYEARS`...) and the product did not keep it, the value was
left out of the ImpactScore: the event is not created (GOU-5757). The `eprel`
block still quotes the declaration as is.

Elasticsearch filters, sorts and aggregations on `offersCount`,
`price.minPrice` and `price.conditions` still read the indexed values. The api
computes them when it aggregates a product, keeping the offers younger than 2
days at that time, and a product stays searchable while its `lastChange` is
less than 2 days old. Until its next aggregation (a feed fragment, or the 13h
batch for vertical products), an offer that expired since is still counted, can
still be `price.minPrice`, and its condition stays in `price.conditions`.
Nothing expires offers in the index between two aggregations. `price.offers`
and `price.lastOfferSeen` are not indexed, so a query cannot read the offer dates
of a product: only `price.minPrice.timeStamp` is indexed.

The aggregation on `price.conditions` gives two buckets: `NEW`, and `OCCASION`
for the products with an `OCCASION` or a `REFURBISHED` offer, each counted once.
The `OCCASION` count is therefore the total of a filter on both conditions
(GOU-5975); there is no `REFURBISHED` bucket.

`SearchService` (category listings, `/products`, `/products/cards`, global
search, suggestions) excludes the products whose only indexed offer is stale:
`offersCount <= 1` and `price.minPrice.timeStamp` older than
`OfferFreshnessService.freshSince()` (now minus `front.offers.max-age`) or
missing, as an offer without timestamp is stale. With a single indexed offer,
that offer is `price.minPrice`, so these products have no fresh offer; the
guard never hides a product front-api would show with an offer.

Still open: a product with several indexed offers keeps a stale `minPrice`
(wrong price filter and price sort), a stale condition (wrong condition filter)
and an overstated `offersCount`, until its next aggregation. Options, not
implemented: an api sweep that re-aggregates the price of the searchable
products whose `price.minPrice.timeStamp` is stale (a scheduling change); an
additional indexed date of the oldest offer, so the sweep also finds stale
offers that are not the cheapest (a mapping change); then a guard excluding
every searchable product whose `price.minPrice.timeStamp` is stale, which today
would also hide products that still have fresh offers.

- `front.offers.max-age` - maximum offer age (Spring `Duration`, e.g. `3d`;
  env `FRONT_OFFERS_MAX_AGE`).

## Factual product summary

`ProductFactualSummaryService` builds `names.factualSummary` of the product page
(`paragraphs`, `factsCount`, `templateVersion`; SEO lot I.8, GOU-2802): a text
of two or three short paragraphs built by rules from the product data, without
AI: ranking and strong or weak points; consumption and lifespan; price and
advice (GOU-5104). It is only built
when the vertical sets `factualSummary.enabled: true` (`false` in
`_default.yml`; `true` in `tv`, `refrigerator`, `freezer`, `wine-cooler` and
`dishwasher`, GOU-4571, and in `oven`, `air-conditioner`, `smartphones` and
`laptop`, GOU-4572) and has templates in
`i18n.<lang>.factualSummary` (`fr` strictly; `en`, then `default`).
`front.factual-summary.enabled-verticals` (env
`FRONT_FACTUAL_SUMMARY_ENABLED_VERTICALS`, empty by default) turns it on for
more verticals in one environment only, whatever the YAML flag: beta check of a
vertical before the PR that sets its flag. Exception: the owner decision GOU-4548
(19/12/2026) extends the summary to every vertical but `washing-machine` without
a prior beta check; the check follows the merge, and the rollback is
`factualSummary.enabled: false` in the faulty vertical.

One sentence per fact, in this order except the opening (below), each dropped
when its fact or one of its placeholders is missing (never filled):

| Template | Fact | Placeholders |
|---|---|---|
| `position` | ImpactScore rank (current methodology only), one template per situation (`RankingSituation`, below) | `score`, `count`, and by situation `percent`, `last`, `same`, `rank`, `tied` (optional) |
| `criteria.<KEY>` | one sentence per cited criterion (`strong`, `weak`, or `zero` for a strong value of 0; GOU-5108): up to 2 strong then 1 weak criteria of the active matrix with a numeric value, a unit and a vertical average, picked like the "why this score" block (relative score minus 2.5, then weight, then key). Badly ranked product (`LOW`, `BOTTOM`, `LAST`): its weak criterion first, then its best one. A criterion without sentence is never cited | `value`, `average` |
| `contrast` | put around the sentence of a criterion that goes against the ranking or the criterion before it in the same paragraph ("En revanche, ...") | `fact` |
| `noOffPower` | `POWER_CONSUMPTION_OFF` at 0, never written "0 W" | `watts` (optional) |
| `energy` | yearly use and cost, when `usagePowerAttribute`, `averageHoursPerDay` and the kWh price of the market of the edition are set (formula of `UsageCostAggregationService`, cost read from `USAGE_COST_YEAR` when indexed, then converted to that price; see "Electricity price by market") | `kwh`, `cost`, `watts`, `hours`, `kwhPrice`, `energyClass` (letter of `CLASSE_ENERGY`, optional) |
| `energyLabel` | energy label, only when `energy` is not produced (verticals without `usagePowerAttribute`; GOU-4669): class of `CLASSE_ENERGY` (A to G, or A+ to A+++), and the value of `factualSummary.energyConsumptionAttribute` with the unit of its attribute | `energyClass`, `consumption` (optional) |
| `durability` (when the vertical has this template), else `repairability` | official index out of 10 (`DURABILITY_INDEX`, `REPAIRABILITY_INDEX`): without a `durability` template, a `DURABILITY_INDEX` is ignored and the repairability index is cited (GOU-4572) | `index` |
| `spareParts` / `softwareUpdates` / `warranty` | `MINAVAILABILITYSPAREPARTSYEARS` / `MINAVAILABILITYSOFTWAREUPDATESYEARS` / `WARRANTY` with their unit; the warranty is left out when it is the usual one (below) | `years` |
| `price` / `priceSingle` | best fresh price of a new product, sold by several merchants or by one | `price`, `merchants` |
| `priceUsed` | the best fresh price is used or refurbished: the condition is always said, with the best new price when there is one | `price`, `newPrice` (optional) |
| `advice` | one usage advice among those that suit the product: without `attribute`, or whose `attribute` has one of the `values`. Not counted as a fact | - |

Ranking situations (GOU-5104), with `worse` the share of products rated strictly
worse, rounded down as in the score block. A percentage is only given in
between, so the text never says "100 %" nor "0 %":

| Situation | Rule, in this order |
|---|---|
| `FIRST` / `TIED_FIRST` | rank 1, alone or shared |
| `LAST` | no product rated worse |
| `SHARED` | more than a third of the vertical has the same score (172 of 257 air conditioners on 24/12/2026) |
| `BOTTOM` | `worse` below 5 %: "among the {last} worst rated", a round number |
| `LOW` | `worse` below 33 %: `percent` is the share of better products |
| `PODIUM` | rank 2 or 3 |
| `MIDDLE` / `HIGH` | `worse` below 67 %, or from 67 % |

The score block cuts the ranking at the median ("lower half", "upper half"), not in
thirds. `MIDDLE` covers both sides, so its wordings give the share of worse products
and never judge it ("in the middle of the ranking", "an average result") (GOU-5776).

- A badly ranked product cites a weak point first: its weakest criterion, or its
  energy sentence when an energy criterion is below the midpoint. Without any
  known weak point, no strong point is cited either.
- Never cited as strong or weak points: criteria with a sentence of their own
  (warranty, spare parts, software updates, indexes, consumption) and those of
  `factualSummary.sizeDependentCriteria`, which follow the size of the product:
  the average mixes all sizes.
- The text opens with its most striking fact (GOU-5108): the ranking, a
  criterion or a fact of the second paragraph, whichever has the score the
  furthest from the vertical average, in standard deviations
  (`scores.<KEY>.absolute`, real scores only). The ranking always opens at both
  ends (`FIRST`, `TIED_FIRST`, `PODIUM`, `BOTTOM`, `LAST`). A fact that goes
  against the ranking never opens the text, nor do the price and the advice.
  Same data, same opening.
- A warranty equal to `factualSummary.usualWarrantyYears` (2 by default, the
  legal one) says nothing of the product: its sentence is only given when the
  text would otherwise be below 3 facts or 40 words, never as the opening.
- Two criteria with the same figure ("0,3 W" off and on standby) are not both
  cited.
- A criterion is cited only when its value
  is better (strong) or worse (weak) than that average by at least 5 %, given
  `impactBetterIs`: on a min-max scale the relative midpoint is not the average.
  Value and average take two decimals when one of them is below 1, one
  otherwise; a value that is not 0 but would read 0 is not cited (GOU-4572).
- The price is not compared with the median of the vertical, which mixes all
  sizes. The median (`ProductRepository.verticalMedianBestPrice`, cached one
  hour) is only a guard: below 10 % of it, or without it, no price sentence.
  Measured on 324 pages on 24/12/2026: the 7 prices below 5 % were accessories
  or other products, none was between 5 % and 10 %, and the lowest true price
  was at 10.4 %.
- `||a | b||` picks one wording and `||a||` keeps or drops a segment (syntax of
  the vertical URL prefix), by a stable hash of the GTIN and of the sentence:
  the same product always gets the same text. `[[...]]` is an optional
  segment, dropped alone when one of its placeholders has no value.
- Write templates dense in product values: wording shared by all the pages of a
  vertical, and vertical constants (hours of use, kWh price, median), add no
  text of their own to a page (5-word shingles).
- Fewer than 3 facts: no summary. Above 130 words, the advice then the last
  facts are dropped, down to 3 facts; outside 40 to 130 words: no summary.
- Formats follow the language: decimal comma, no-break space before units and
  `%`, narrow no-break space for thousands. Prices and yearly costs are rounded
  to the euro.
- `templateVersion` is `fs-` and 8 hex digits of the SHA-256 of the language
  templates: it changes with any template edit.
- The frontend renders `paragraphs`, one `<p>` each, in the "Description" card under the hero
  (`ProductFactualSummary.vue`), in the server HTML, in place of the merchant
  descriptions, which only show on a product without summary.

## Commercial name of technical models (GOU-3016)

Many smartphones carry a reference as model (`SAMSUNG SM-A175F/DSB`,
`XIAOMI RN17PRO5G6256N`, `CROSSCALL SPX1.BO.NN000`). For the verticals listed
in `front.commercial-name.enabled-verticals` (`CommercialNameProperties`, env
`FRONT_COMMERCIAL_NAME_ENABLED_VERTICALS`, **`smartphones`** in `application.yml`
since GOU-3793; empty when the property is unset),
`ProductSeoMetaService.commercialLabel` replaces it by
`Brand CommercialName Capacity` (`Samsung Galaxy A17 128 Go`) in
`names.displayName`, `names.cardName`, `names.pageTitle` (H1) and the label of
`names.metaTitle` / `names.metaDescription`. It is computed when the product is
mapped: no aggregation change, no reindexing, URLs never change, and removing
the vertical from the list restores the previous names.

`ProductCommercialNameService` deduces the name, and returns nothing when in
doubt (the current name is kept):

1. **Technical model**: empty, or found as words (`Spider-X1` = `Spider X1`) in
   at most half of the distinct offer names.
2. **Alias table** first: the brand tables of the vertical
   (`verticals/.../eprel-model-aliases/<vertical>/*.yml`, Apple `mpnBases`:
   `MU123SX/A` gives `iPhone 15 Plus`). The part numbers of the product (model
   and alternate models) are read alone first, so that a feed attaching other
   models to the GTIN cannot outvote them (GOU-4032); otherwise they vote with
   the offer names, resolved by strict majority. The first name of the entry
   is shown without its leading brand, which the label adds (`Xiaomi 15 512 Go`,
   not `Xiaomi Xiaomi 15 512 Go`), and its lower-case words take a capital
   (`edge 60 fusion` gives `Motorola Edge 60 Fusion`, GOU-4694).
3. **Offer consensus**: the head of each offer name is the words after the
   leading brand and generic words (`Smartphone`, `Téléphone mobile`, `Handy`...,
   French, English and German since offer names mix merchant languages, GOU-4418), up to
   the first brand, colour, capacity or RAM (`128 Go`, `8/256`), network
   (`4G`, `5G`), dimension (`6,7"`, `17 cm`), year, generic word, long
   reference (model, `akaModels` of 6+ characters) or punctuation (` - `, `,`,
   `(`). The longest head prefix shared by at least 2 distinct offers and half
   of them wins, unless an incompatible prefix is as frequent (A16 and A17),
   most of its offers go on with other words (`Redmi Note 13/14/15` under
   `Redmi Note`), or it is one word without digit (`Galaxy`). The spelling is the
   most frequent one not written in capitals (`Galaxy A17`, `Spider-X1`); a word
   only written in lower case takes a capital (`400 smart` gives `400 Smart`,
   `moto g06` gives `Moto G06`).
4. **Network** (GOU-3024): `4G` or `5G` is added to the consensus name when at
   least 2 distinct offers and three quarters of the offers naming a single
   network agree on it (`Galaxy A17 4G`, `Galaxy A17 5G`, `Redmi 17 4G`,
   `Redmi 17 5G`). An offer naming both networks, a memory (`4G RAM`) and a
   glued reference (`REDMI174GNOIR`) do not count; without agreement, no
   network. Names from the alias tables never take a network.
5. **Form**: `displayBrand` + name + `STORAGE_CAPACITY` (`Go`/`To`, `GB`/`TB`
   in English; none under 16 Go, a memory read in megabytes on feature phones);
   no colour (`Samsung Galaxy A17 4G 128 Go`).

**Reference kept in the H1 (GOU-3792).** Samsung smartphones are searched by
reference (`sm-a576b/ds`). For the brands listed, case-insensitive, in
`front.commercial-name.reference-suffix-brands` (env
`FRONT_COMMERCIAL_NAME_REFERENCE_SUFFIX_BRANDS`, **`samsung`** in
`application.yml` since GOU-3793; empty when the property is unset), `names.pageTitle` (H1) and the label of `names.metaTitle` end
with the reference: `Samsung Galaxy A57 128 Go SM-A576B/DS`
(`ProductSeoMetaService.pageTitleLabel`). The reference is the cleaned model
without the leading brand. Only a name from the offer consensus takes it (not
an alias table name, not an Apple regulatory number), and only in the enabled
verticals; no reference when the model is empty or the label already holds it.
`names.displayName`, `names.cardName` and the meta description keep the short
form. The meta title keeps its 60-character limit: the reference makes the
`- avis, prix et impact` suffix give way to `- prix et impact` or to no suffix
(`Samsung Galaxy S26 Ultra 5G 512 Go SM-S948B/DS`, 46 characters, GOU-4775).

**Rollback**: empty both lists (`application.yml`, or
`FRONT_COMMERCIAL_NAME_ENABLED_VERTICALS=` and
`FRONT_COMMERCIAL_NAME_REFERENCE_SUFFIX_BRANDS=` in the environment); the
previous names come back at the next restart, without reindexing.

A regulatory Apple number (`A3094`, GOU-3003) is always replaced, whatever the
switch: it is the first rule of `commercialLabel`. Colour and country variants
of a model keep the same label (`Redmi Note 17 5G` black, purple and blue), as
with GOU-3003.

## Shared page titles (GOU-4033)

Colour variants of a same model are distinct products, each its own canonical
page, and often get the same H1 and meta title (`Xiaomi Redmi Note 17 5G 128 Go`
three times). `ProductTitleCollisionService` finds them for the verticals of
`front.title-color-suffix.enabled-verticals` (`TitleColorSuffixProperties`, env
`FRONT_TITLE_COLOR_SUFFIX_ENABLED_VERTICALS`; **`smartphones`** in
`application.yml` since GOU-4070, an empty list means no request and no
effect). For these products, `names.pageTitle` (H1) ends with the colour:
`Xiaomi Redmi Note 17 5G 128 Go Noir` (`ProductSeoMetaService.withColorSuffix`).
The label of `names.metaTitle` ends with it too, unless the title is too long:
the colour is the first thing dropped, before the features and the suffix, and
comes back when no suffix fits anyway (GOU-4775).
Display name, card name, meta description, URLs and canonicals never change.

- It reads the products of each enabled vertical (source limited to `id`,
  `akaModels`, `offerNames`, `attributes.referentielAttributes`,
  `attributes.indexed.STORAGE_CAPACITY`, `attributes.indexed.COLOR`; pages of
  1,000 products), computes their label (`ProductSeoMetaService.titleLabel`:
  the page title label, or brand and model), compares it case- and
  space-insensitively, and keeps in memory the GTINs of the labels shared by at
  least 2 products.
- It runs one minute after startup, then every
  `front.title-color-suffix.refresh-interval` (`PT6H`). Before its first
  computation, or when it fails, it reports no product; a later failure keeps
  the previous result (warning with the stack trace). The scan logs its
  products read, products sharing a label and duration. A product whose label
  fails is left out of the comparison; the scan goes on and logs one warning
  per vertical with the count and the first error (GOU-4054).
- Indexed products can hold a null alternate model (`"akaModels": [null]`,
  88 of 500 production smartphones on 09/12/2026):
  `ProductCommercialNameService` ignores blank alternate models.
- Brands of `front.title-color-suffix.excluded-brands` (**`samsung`**, GOU-3025
  observation until the measure of 05/01/2027, removable by PR after it) are
  never reported and never get the suffix.
- The colour is the label of the `COLOR` code in sentence case (`BLACK`, labelled `NOIR`, gives `Noir`),
  only when it holds a single colour (`NOIR/BLANC` adds nothing), never
  invented when missing, and not added when the label already names it. The
  meta title keeps its 60-character limit: its colour goes first when it is too
  long (GOU-4775).

**Rollback**: empty `enabled-verticals` (`application.yml`, or
`FRONT_TITLE_COLOR_SUFFIX_ENABLED_VERTICALS=` in the environment); the previous
titles come back at the next restart.

## Brand score per vertical (GOU-3473)

`BrandScoreService` computes, for one vertical, the brand score of the brand pages (GOU-3433, lot 1). The
`/brands` endpoints (below) expose it.

- **Rated products**: the products of the vertical's category page (`SearchService.verticalProductsQuery`: recent
  offers, no single stale offer, `excluded=false`, canonicalised duplicates left out) holding `scores.ECOSCORE.value`
  of the vertical's current methodology (`ProductRepository.currentImpactScoreQuery`, the sitemap rule: in V1 no
  version or version 1, in V2 version 2 only, in V3 version 3 or, until the batch, version 2,
  `docs/impactscore/v3-design.md`, 8). A product the page shows as `OUTDATED_METHOD` is left out of the
  count, the mean and the rank (GOU-3556).
- **One aggregation**: `terms` on `attributes.referentielAttributes.BRAND` (size 1000, above the 367 brands of every
  rated product on 03/12/2026; a truncation is logged) with `stats` of `scores.ECOSCORE.value`, plus `stats` of the
  vertical.
- **Brands**: every raw value goes through `BrandService.resolve`; values resolving to the same brand ("Miele",
  "MIELE", or a synonym of the referential) merge, their mean weighted by their number of products. A blank value
  counts in the vertical only. Each brand keeps its merged raw values (`brandValues`, sorted, GOU-3501), read from the
  same buckets.
- **Threshold**: a brand gets a mean and a rank from 5 rated products (`MIN_RATED_PRODUCTS`); below, only its number
  of products.
- **Rank**: by decreasing mean rounded to two decimals; equal means share the rank and the next one is skipped
  (1, 2, 2, 4). The mean of the vertical covers every rated product, brands below the threshold included.
- **Cache**: in memory per vertical and effective methodology version for `front.brands.score-cache-ttl` (`BrandsProperties`, default 6 h). A failed
  aggregation is not cached and reaches the caller.
- **Never**: a brand criterion, xmeta, agency rating or `BRAND_*_SCORING` in this score; nothing is written to the
  products or the ImpactScore.

## Brand pages endpoints (GOU-3474)

`BrandsController` serves the brand pages of GOU-3433 (lot 1) through `BrandPageService`. The routes are always
on: the feature flag was removed after the opening in production (GOU-5058).

- `GET /brands/{slug}?edition=` (`BrandDto`): the brand and, for each enabled vertical where it has rated
  products (in the order of the categories), the real manufacturer (`companyId`, name) and its group from
  `BrandService.manufacturer(brand, vertical)` (category entry of the referential, otherwise `company-id`), the number
  of rated products, the score (`average`, `productCount`, `rank`, `rankedBrandCount`) or `null` below
  `minRatedProducts`, and the mean of the vertical. `brandValues` lists the raw `BRAND` values merged into the brand
  in that vertical: a category page filtered on all of them lists its rated products, where the canonical name alone
  misses the case variants and synonyms (GOU-3501).
  Since GOU-3732 (lot 2), additive fields, information only (never part of a score, nothing in
  `BrandVerticalScoreDto`):
  - `commitments`: the sourced commitments (SBTi, CDP, CSRD, B Corp: `type`, `value`, `detail`, `url`, `retrievedAt`,
    `validUntil`) of the manufacturer and of the group (its `parentCompanyId`) of each vertical above, each company
    once (by id, else by name), each entry carrying `companyId` and `companyName`. A brand whose commitments are held
    by its group only (BOSCH: `robert-bosch-gmbh`, not `bsh-hausgerate-gmbh`) shows them.
  - `recalls`, `recallCount`: `BrandRecallService.recallsForBrand(name)` (RappelConso, Safety Gate), most recent
    first, limited to `front.brands.max-recalls` (20 by default), with the total. A failing recall source gives an
    empty list and a 200, never an error. Recall sources load in the background, never in the request thread
    (GOU-3740). `BrandRecallPreloadRunner` starts them once the application is ready, without delaying the startup
    (GOU-5498; not in the `local` profile, where the first call starts them). A call made before the end of the first
    load gets an empty or partial list, later calls get the last loaded recalls, including during a daily reload.
  Since GOU-4000, additive fields for the Fnac Darty Baromètre SAV (GOU-3725), information only (no aggregated note,
  never part of the ImpactScore nor of the brand score):
  - `serviceBarometer` (`BrandServiceBarometerDto`): the notes of `BrandService.serviceBarometer(name)`, one entry per
    edition and family (`edition`, `editionNumber`, `publishedAt`, `family`, `verticalIds`, `reliability`,
    `repairability`, `durability`, `url`, `retrievedAt`), most recent edition first (publication date, then number,
    then id) then by family. The three notes stay separate, each `null` when not published, never 0. An edition or a
    family the referential does not describe gives `null` number and date and no `verticalIds`. Empty list when the
    brand has none.
  - `barometerPublisherBrand`: `BrandService.isServiceBarometerPublisherBrand(name)`, true for a brand of the
    distributor that publishes the barometer (Proline), to be mentioned next to its notes.
  Since GOU-4412, each vertical gives, additively, `manufacturing` (`BrandManufacturingSiteDto`), display only (never
  part of the ImpactScore nor of the brand score): the sites of `BrandService.displayedManufacturingSites(name,
  verticalId)`, those of the manufacturer for the vertical, otherwise of its group. Each site gives `country`
  (ISO 3166-1 alpha-2, upper case; a site with another value is dropped and logged, never guessed), `city`, `type`,
  `confidence` (`group_factory` or `merchant_declared_country`, the latter always without `city` nor `operator`),
  `operator` and its licensed `sources` (`BrandSourceDto`: `label`, `url`, `license`, `licenseUrl`, `retrievedAt`). An
  empty list means unknown: the page shows it as such. No coordinates, distance or map in the contract.
  Since GOU-4438, each vertical gives, additively, `brandCriteria` (`ImpactScoreBrandSourceDto`, the same list as the
  category's `impactScoreConfig.brandCriteria`): one entry per active brand criterion of the vertical (`criterion`,
  `source` = `FNAC_DARTY_SERVICE_BAROMETER`, `edition`, `publishedAt`, `url`, `weight` of the active matrix), built by
  `ImpactScoreBrandSourceService`. The edition is the one in force (`ServiceBarometerEdition.inForce`, the rule of the
  api batch) when one of its families covers the vertical, otherwise `null`. Absent from the JSON while no brand
  criterion is active there (flag `impactscore.brand-reliability-verticals`, V2, weight above 0). The brand `score`
  stays the mean ImpactScore of the brand's rated products (option P1 of GOU-3433): the brand part is never added to
  it.
  Since GOU-4474 (lot 4, GOU-3727), additive field `news` (`BrandNewsDto`: `title`, `url`, `domain`, `seenAt`),
  display only: an article is never a controversy and never enters the ImpactScore, `BRAND_RELIABILITY` nor the
  brand score. The articles of `BrandService.news(name)` (validated at load by `services/brand`) are checked again
  by `BrandNews.rejectionReason()` and for an `https` URL, then only those whose `seenAt` (GDELT collection date, not
  publication) lies in the last 12 months are kept (`BrandPageService.NEWS_WINDOW_MONTHS`, clock injected in the
  constructor), most recent first, at most 5 (`BrandPageService.MAX_NEWS`). The `review`, `language`,
  `collectedFrom` and `brand` of the referential are never exposed. Empty array when there is none, never `null`.
  Since GOU-5589, each vertical gives, additively, `topProducts` (`BrandTopProductDto`: `name`, `fullSlug`,
  `impactScore`): the at most 5 best rated product pages of the brand, by decreasing ImpactScore then GTIN, chosen by
  `BrandTopProductsService`. Same rated products as the brand score, on every raw value of `brandValues`, with an
  active offer on the market of the edition and a page the product sitemap lists; one page per model (brand and model
  once normalized, duplicate group or joined model, commercial model where the variants are on). Empty array when there is none, never `null`, and
  without any search for an edition that is not live. The search is read
  by pages of 40 until 10 distinct models are kept, at most 10 pages (then a `warn`). Its own Caffeine cache, one entry
  per brand, vertical and edition: same lifetime as the brand scores (`front.brands.score-cache-ttl`), reloaded off
  the request thread at the first read after `front.brands.score-refresh-interval`. Nothing fills it at startup: the
  first page of a brand waits for the searches of its verticals. A failed search gives an empty list for the vertical,
  is not cached and logs one `warn`; the page still answers.
- `GET /brands?verticalId=&edition=` (`BrandRankingDto`, GOU-3497): the brands of the vertical holding a
  score, by rank, with `slug`, `name`, `average`, `productCount` and `rank`, plus the localised name and path of the
  vertical, its number of rated products, its mean and `minRatedProducts`. Unknown or disabled vertical: 404; missing
  `verticalId`: 400.
- `GET /brands/slugs?edition=` (`BrandSlugDto[]`, GOU-4660): every brand whose page `GET /brands/{slug}`
  serves, once per slug (`slug`, `name`), sorted by slug, for the sitemap and the links to the brand pages. Same
  computation as the brand page (`BrandPageService.servedBrands`, cached brand scores of the enabled verticals, no
  extra aggregation): a slug is listed if and only if its page answers 200, with the name that page serves. No
  `noindex` state: a brand without rated product in an enabled vertical is neither listed nor served. Empty array
  when no vertical has a rated product.
- Product page link (`ProductIdentityDto.brandSlug`, GOU-4661): `BrandPageService.servedSlug(brand)` resolves the
  product's raw brand through `BrandService.resolve` (case, accents, synonyms: `Samsung` and `SAMSUNG` give
  `samsung`) and gives its slug only when `GET /brands/{slug}` answers 200; `null` otherwise.
  Same `servedBrands()`, built from `BrandScoreService.cachedScores`: it reads the cache only and never
  computes, so no Elasticsearch request per product page; a vertical not cached gives `null`.
  In every environment, the cache is filled off the request threads by `BrandScoreService.refreshEnabledVerticals`
  (30 s after startup, then every `front.brands.score-refresh-interval`, default 2 h, below the TTL), which keeps
  the last good scores when an aggregation fails; without Elasticsearch (local profile) it only logs a warning. The
  frontend never computes the slug.
- **Slug**: `BrandPageService.slug(canonicalName)`, derived from the canonical name given by `BrandService.resolve`
  only (accents removed, lower case, other characters as one hyphen: `CONTINENTAL EDISON` → `continental-edison`).
  It never depends on a `company-id`. The requested slug goes through the same function before the lookup
  (GOU-4747): `LG`, `Lg` and `lg` serve the same brand, and the response always carries the canonical slug
  (`"slug": "lg"`), to which the frontend page redirects (301). No alias: a slug that normalizes to no served
  brand answers 404.
- **Known brand**: a brand with at least one rated product in an enabled vertical, inside the referential or not
  (the ranking links every ranked brand). Any other slug answers 404, a referential brand without rated product
  included. Two names giving the same slug: the first in alphabetical order is served and the collision is logged.
- Cache: the scores come from the `BrandScoreService` cache; responses are `public, max-age=3600`. The brand
  referential is downloaded again every day at 11:00 (`brand.reload-cron`, GOU-4967): companies, sites, notes and
  articles follow at once, the canonical names of the ranking and of the slugs at the next score refresh (2 h at most).

## Merchant domains count

`GET /stats/categories` returns `activeMerchantDomains` = `{ count, computedAt,
franceOnly }` (GOU-2037): the number of distinct merchant domains with at least
one active offer. It backs the "compare prices from N merchants" claim and the
Google CSS 50-domain threshold, so it is conservative. Unlike
`affiliationPartnersCount` (every configured partner), it leaves out affiliation
networks, merchants without an active offer and duplicate domains.

- **Source**: `price.offers` is not indexed in Elasticsearch, so the api records
  the date of the last offer of each datasource as fragments are aggregated
  (`DatasourceOfferActivityService`, `GET /merchants/offer-activity`, see
  `api/AGENTS.md`). Nothing scans the product index.
- **Active**: the datasource's last offer is fresh under `front.offers.max-age`
  (same rule as `OfferFreshnessService`).
- **Merchant domain**, in this order: the
  `front.merchant-domains.datasource-domains` entry of the datasource, the portal
  URL of its affiliation partner, its name when the name is a domain
  (`darty.com`). Offer URLs are never used: they are affiliation links
  (`awin1.com`...). A datasource without domain is not counted (logged).
- **Normalisation**: host only, lower case, without `www.`, reduced to the
  registrable domain of the public suffix list (Guava `InternetDomainName`):
  `https://fr.aliexpress.com` and `www.aliexpress.com` both count as
  `aliexpress.com`.
- **Not a merchant**: domains of `front.merchant-domains.excluded-domains`
  (Awin, TradeTracker, Effiliation, Kwanko, CJ, Webgains...) and their
  subdomains.
- **Market** (GOU-4370, ADR 0025): one count per market, from the offers of that
  market only (`MerchantDomainsService.current(Market)`). The endpoint returns
  France.
- **France**: a partner whose `countryCodes` do not include `FR` is left out.
  `franceOnly` is true only when every counted domain states its countries; the
  feeds give none today, so it is `false` (delivery to France is not filtered).
- **When**: `MerchantDomainsService.refresh()`, 30 s after startup then hourly,
  never in a user request. `computedAt` dates it; on failure the previous count
  is kept. `activeMerchantDomains` is `null` until the first success. Each
  refresh logs the counted domains, and the datasources not counted.
- **Warm-up**: the api starts recording at its first deployment with this
  feature (`trackedSince`); until `front.offers.max-age` has elapsed, merchants
  whose last offer predates it are missing and a warning is logged.

## Source attribution

`datasources.sources` of a product (GOU-2302) lists each source once: `name`,
`portalUrl`, `license`, `licenseUrl`, `attribution`, `recordUrl`,
`sourceUpdatedAt` and `retrievedAt`, sorted by name. The
attribute sourcing (`ProductSourcedAttributeDto.datasourceName`) references it
by name; the frontend sourcing tooltip and the "Sources" block of the product
page read it.

- **Sources**: the keys of `datasourceCodes` without
  `Product.TECHNICAL_DATASOURCE_CODES`, read on the product itself
  (`Product.sources` is only written on full indexation).
- **Licence fields**: stated in the datasource configurations
  (`DataSourceProperties`, open4goods-config `datasources/*.yml`), which only the
  api loads. `DatasourceAttributionService` reads `GET /datasources` with the
  `front.affiliation-partners` base URL and API key, keeps these five fields,
  re-keys them by `name` (the api keys them by file name) and never logs the
  response body.
- **Credited sources only**: a source whose datasource file declares a
  `license` or an `attribution` gets its declared `portalUrl`, `license`,
  `licenseUrl` and `attribution`. Any other source gets its name only, every
  other field `null`, whatever its file holds: no link without a declared licence
  or attribution (`amazon.fr.yml` holds an affiliation `portalUrl` and declares
  neither, so it gets its name only), and no link is taken from the affiliation
  partners. The rule is enforced here, not left to the frontend. Do not declare an
  `attribution` in a merchant file: its `portalUrl` would then be shown as is.
- **Never guessed**: a blank or missing field is `null` and only absolute
  `http(s)` URLs are exposed. The frontend shows a source's link and licence only
  for credited sources (no "unknown licence", no merchant link).
- **When**: at startup then hourly, never in a user request. On failure the
  previous snapshot is kept; until the first success the sources are listed
  without licence.
- **Record** (GOU-3302): a credited source also gets `recordUrl`,
  `sourceUpdatedAt` and `retrievedAt` (epoch milliseconds) from
  `Product.sourceAttributions`, the record the reference projection enriched the
  product from; `null` without attribution, and never for a source that is not
  credited. A source holding an attribution is listed even without a
  `datasourceCodes` key. The product page shows the update date and a link to
  the record next to the licence.

## Google CSS dry run

`front.css.*` (`CssProperties`, disabled by default) prepares the product pages sent to Google by the CSS API
(GOU-2079, lot GOU-2080). **Nothing is sent to Google**: no CSS client is instantiated, the module only depends on
`com.google.shopping:google-shopping-css` for the `CssProductInput` type.

- Market: only the offers of `front.css.market` (`FR` by default, GOU-4370) count, for the eligibility, the headline
  offer and the offers sent. Google compares the merchants of one country.
- Eligibility (`CssEligibilityService`, one `CssExclusionReason` per failed rule): at least
  `front.css.min-merchant-domains` (2) distinct merchant domains with a fresh offer, an image, a real title (not the
  GTIN, not a generic title), a valid GTIN, a canonical URL, not excluded from the catalogue (`Product#isExcluded()`,
  GOU-4536). The headline offer (GOU-4562) needs a price, a merchant and a URL, must not be known out of stock
  (`UNUSABLE_HEADLINE_OFFER`) and must have been seen less than `front.css.headline-max-age` (24 h) ago
  (`STALE_HEADLINE_OFFER`): Google checks the merchant's current price. No other offer replaces it. Its condition
  bucket must hold at least 2 offers in its currency (`SINGLE_OFFER_IN_HEADLINE_CONDITION`, GOU-4732): Google refuses
  `number_of_offers` = 1 (`integer_out_of_range`), for instance a lone occasion offer at the top of a page with new
  offers. `CssEligibilityService#sentOffers` gives both this count and the `numberOfOffers` of the mapping, so they
  never diverge; the headline offer and the count stay those of the page. With
  `front.css.require-confirmed-stock` (GOU-4907, `false` by default), the headline offer must also be announced in
  stock (`stockStatus` = `INSTOCK`): presumed (`PRESUMED`, a feed that says in stock on every line, GOU-5306, see
  `services/feedservice/README.md`), unknown, out of stock or never read (offer indexed before GOU-4896) gives
  `UNCONFIRMED_HEADLINE_STOCK`. The rule is about the headline offer only, `sentOffers` does not change, and a known
  quantity of 0 stays `UNUSABLE_HEADLINE_OFFER`. Two more rules on the headline offer only, both off by default
  (GOU-4949): `front.css.excluded-headline-merchants` (empty) lists sources by `datasourceName`, trimmed and case
  insensitive, whose offer at the top gives `UNRELIABLE_HEADLINE_MERCHANT` (the source name, not the resolved domain,
  so the reason does not depend on the affiliation partners); `front.css.headline-max-shipping-days` (not set, at
  least 1 or front-api does not start) gives `SLOW_HEADLINE_DELIVERY` above that number of days, never for an unknown
  delivery time. `front.css.allowed-headline-merchants` (GOU-5407, empty = every source accepted) lists the only sources
  accepted at the top, with the same comparison: any other one gives `UNRELIABLE_HEADLINE_MERCHANT` too, and so does a
  source of both lists. Blank entries are ignored: with nothing else, the list is empty. A refused source keeps counting
  in `sentOffers` and in the merchant domains, and stays on the site.
  Offers are read
  through `OfferFreshnessService` and the
  domains through `MerchantDomainsService.domainResolver()` (registrable domain, affiliation networks excluded).
  The cover (GOU-4566) must not be the "no image" icon of the batch (`PLACEHOLDER_IMAGE`), its resource must carry
  its dimensions (`COVER_SIZE_UNKNOWN`) and measure at least 500 × 500 px (`COVER_TOO_SMALL`, Google refuses smaller
  ones from 31/01/2027). With `masterCanonical` active, a page whose canonical points to its master page
  (`ProductDuplicateGroupService`, the rule of the page) is not sent (`NON_MASTER_DUPLICATE`): its master GTIN is.
  In a vertical whose YAML sets `variants.google` (ADR 0031, § 6, GOU-5765), a page joined as `SAME_PRODUCT` that
  is not its variant head is not sent either (`NOT_VARIANT_HEAD`, `VariantLines.variantHead`, whatever the
  indexability of the head): its head is, with their offers. `CssDuplicateOffers` reads the pages of the head's GTINs
  that point to it (`VariantLines.DUPLICATE_OFFER_FIELDS`) and copies their offers on the head in memory
  (`modelGroup.twins`, `TwinOffers.of`); the lowest price, the count and the availability are then those of the head
  and its duplicates, as the joined view of the page (GOU-5783). Without any offer on both, the reasons stay those of
  a page without offers. Under `variants.enabled` of the YAML alone, every page reads its offers with the twins the
  batch stores (`CssDuplicateOffers.carriesDuplicates`), as its product page shows them (ADR 0027). The environment
  lists `variants.enabled-verticals` and `variants.google-verticals` do not reach the feed.
- Mapping (`CssProductInputMapper`): `item_group_id` = `VariantLines.productGroupId` of the line key and `color` =
  the shade of the titles, only for a page of a proven line in a vertical whose YAML sets `variants.google`
  (GOU-5765); `rawProvidedId` = GTIN, `contentLanguage`/`feedLabel` from the properties,
  `cppLink` = `ProductCanonicalUrl.fullSlug` on `front.css.site-base-url`, followed by
  `front.css.cpp-link-tracking-params` ("CSS visits in Plausible" below). `headlineOfferPrice`, `headlineOfferCondition`
  and `headlineOfferShippingPrice` are those of the headline offer of the page (GOU-4562, "Headline offer"), the
  condition as `new`, `used` or `refurbished` (GOU-4578); `lowPrice`/`highPrice`/`numberOfOffers` describe the fresh
  offers of its condition bucket (new, or every second-hand condition) not known out of stock, the offers the JSON-LD
  of the page summarises ("Headline offer"; amounts in micros, decimal arithmetic).
  `headlineOfferLink` is the `/contrib/` link of the
  offer's button on the page, on `front.css.site-base-url` (`https://nudger.fr/contrib/...`), never `cppLink`: Google
  opens it to check the offer at the merchant. It stays the same while the offer does not change, so the fingerprint
  does too;
  `includedDestinations`, short `expirationDate`. `rating`, `reviewCount` and the ImpactScore are never sent.
  `productHighlights` is not filled: the index holds no such data.
  - `description` (GOU-4536) is composed by `ProductSeoMetaService.buildFactualDescription`: product type, name, then the
    governed attributes of the vertical (`popularAttributes`, `technicalFilters`, `ecoFilters`) as `name : value`. Google
    refuses prices, promotional text and the name of the site there: never send the meta description of the page.
  - `title` (GOU-4566): product type, then the label of the page title (display brand and model, colour when it tells
    two pages apart), by `ProductSeoMetaService.channelTitle`; a word of five capitals or more loses its capitals but
    the first (`SMART`, `LAVE-VAISSELLE`), acronyms and model codes keep their case.
  - `productDetails` (GOU-4566): the governed attributes of the vertical under their French label
    (`ProductSeoMetaService.governedAttributeFacts`, the facts of the description), at most
    `front.css.max-product-details`. Never a raw attribute: no price, promotion, stock or URL.
  - `mpn` (GOU-4566): the model cleaned of its trailing reference and leading brand, sent only when plausible: not the
    GTIN nor holding it, not GTIN-like, 40 characters at most, no feed reference (`_` followed by digits), at least
    one digit, not a sentence (several words, one without digit).
  - `itemGroupId` (GOU-4566): not sent. The batch computes no group in `smartphones` (`ProductDuplicateGroups`,
    vertical excluded), and elsewhere a group is one product under several GTINs, never variants.
  - Images: the cover is left out of `additionalImageLinks` by its resource (path, cache key or content), never by its
    URL: it is served as `.webp`, the other images with their extension.
  - Added text (GOU-4567): an image whose `imageInfo.addedText` is `true` (marketing line, badge, energy label, computed
    by the api module) is left out of `additionalImageLinks`. A cover with added text is sent as it is: neither replaced
    nor removed, and the product stays eligible. An image not analysed yet is sent.
  - `certifications`: the code is the EPREL **registration number**, from which Google finds the energy class. Without a
    number, no certification is sent.
- Images: Google reads them on `static.nudger.fr`, served by the `ui` module (`ui/src/main/resources/static/robots.txt`).
  Closing `/images/` to Google gets every product page refused.
- Dry run (`front.css.enabled=true`): `POST /admin/css/dry-run` (site editor role, like `/admin/cache/reset`) starts
  a background run (409 if one is running); `GET /admin/css/dry-run` returns the last report. Files written in
  `front.css.output-directory`: one `<vertical>.ndjson` per vertical (one `CssProductInput` per line) and
  `report.json` / `report.md` (per vertical: examined, eligible, count by exclusion reason; a product failing several
  rules counts once per reason; for the eligible products, covers with added text, images removed and images not
  analysed yet: the first two are partial until the third reaches 0).
- Stock of the headline offers (GOU-4907): among the products that pass every other rule, the report counts per
  vertical those whose headline offer is announced in stock, presumed (GOU-5306), of unknown stock, out of stock or never read
  (`headlineStock`), and by source (`datasourceName`) those not announced in stock (`unconfirmedBySource`). The counts
  are the same with `front.css.require-confirmed-stock` on or off: `inStock` is the number of products left with it on,
  as long as the merchant and delivery rules below are off, since these counts ignore them too. Both are `null` (`-` in
  `report.md`) in a report written before them.
- Source and delivery time of the headline offers (GOU-4949): among the products that pass every other rule
  (`front.css.require-confirmed-stock` included when it is on), the report counts per vertical and by source
  (`datasourceName`) the headline offers of unknown delivery time, of 7 days or less, 8 to 14, 15 to 30 and more than
  30 days (`deliveryBySource`; `report.md` adds the verticals up). The counts are the same with
  `front.css.excluded-headline-merchants`, `front.css.allowed-headline-merchants` and
  `front.css.headline-max-shipping-days` set or not: with all three off, the total of a source is the number of products
  lost by excluding it, or by leaving it out of the allowed sources. `null` in a report written before them.
- The sources are named by the dry run report (site editor endpoint and files of the host) and by the history and the
  log of the synchronisation on the host, never by Metriks.
- **Before setting `front.css.excluded-headline-merchants`, `front.css.allowed-headline-merchants` or
  `front.css.headline-max-shipping-days`**: read these counts. The synchronisation deletes the refused products it holds
  with no guard ("Deletes" below).
- **Before turning `front.css.require-confirmed-stock` on**: wait for a complete read of the feeds by an api that keeps
  the stock state (GOU-4896), then read these counts. An offer not read since counts as never read, so its product is
  refused, and the synchronisation deletes the refused products it holds with no guard ("Deletes" below).
- Dry run at startup (GOU-4484): with `front.css.enabled=true` and `front.css.dry-run-on-startup=true` (default
  `false`, `FRONT_CSS_DRY_RUN_ON_STARTUP`), front-api starts **one** run in the background once the application is
  ready (`CssDryRunStartupRunner`, same path as `POST /admin/css/dry-run`, same files, no Google client). It needs no
  site editor session: Ops sets both options (`front.css.sync.enabled=false`), restarts front-api, reads `report.json`
  in `front.css.output-directory` on the host, then sets `dry-run-on-startup` back to `false`. A failed run ends in an
  `ERROR` log line and never fails the startup.
- Scheduled dry run (GOU-4497): `front.css.dry-run-cron` (Spring cron, `FRONT_CSS_DRY_RUN_CRON`, default `-` =
  disabled, needs `front.css.enabled=true`) starts the same run (`CssDryRunService#start()`); skipped with a `WARN`
  while a run is in progress (manual, startup or scheduled). `report.json` is replaced atomically.
  `CssDryRunService#persistedReport()` reads it back (aggregates and `generatedAt`, survives a restart) and never
  starts a run: missing or unreadable file = empty result and a `WARN` log.

- CSS visits in Plausible (GOU-4733): `cppLink` ends with `front.css.cpp-link-tracking-params` (default
  `utm_source=google&utm_medium=css`; blank: the bare canonical URL), added with `?` or `&` and never twice. Only
  `cppLink` carries it: the canonical URL of the page (`<link rel="canonical">`), the eligibility and
  `headlineOfferLink` stay unchanged. The value is fixed, never a date nor a run identifier: Google wants the same link
  from one send to the next. Changing it changes the fingerprint, so the next run sends every held product again.
  Read the visits in Plausible with the filter `utm_medium` = `css` (source `google`); compare with CSS Center,
  "CSS performance", filter "free listings". The two counts can differ, as Google warns:
  https://support.google.com/css-center/answer/15454387?hl=en

### Google CSS synchronisation (GOU-2081)

`front.css.sync.*` sends the eligible products to Google (CSS API `CssProductInputsService`). **Disabled by default**
(`front.css.sync.enabled=false`): no client bean, no scheduled job, no credential needed to start. It also requires
`front.css.enabled=true`. No real call in CI or beta: tests use `SimulatedCssProductsClient`.

- Each run (`interval`, 6 h; `CssSyncService`) compares the products with the state of the last successful send
  (fingerprint of the `CssProductInput` without `expirationDate`, per `rawProvidedId`) and sends: an insert (upsert) for
  a new or modified product, a delete for a product no longer eligible or gone from a fully scanned vertical, and an
  insert again when an unchanged product expires in less than `resend-before` (24 h). A product that loses its fresh
  offers is no longer eligible, so it is deleted; one whose input already expired at Google is only forgotten.
- Read (GOU-4523): each vertical is read whole by `ProductRepository#getProductsMatchingVerticalId` (point in time,
  pages of 500, fails on an incomplete read), then its calls are sent; the read never waits for the throttled calls.
  A read failure skips that vertical before any of its calls (GOU-4569): nothing deleted, state of the products
  already sent kept, the next verticals are treated. The CSS dry run reads the same way.
- Calls (GOU-4530): the calls of a vertical overlap, up to `max-concurrent-requests` (4). Made one by one, they
  followed the response time of Google: 0.66 calls per second in prod on 2026-12-19. `max-requests-per-second` stays
  the ceiling: more calls in flight only let the run reach it. Only the gRPC call runs on the `css-sync-call-*`
  threads; the run thread alone holds the pace, the cap, the state and the counters. Every call of a vertical has its
  answer recorded before the next vertical, before the final deletes and before the last save of the state.
- Thread (GOU-4530): the runs have their own thread (`css-sync`), so a long run no longer delays the `@Scheduled` jobs
  of front-api. `initial-delay` counts from the end of the startup, `interval` from the end of the previous run. At
  shutdown, no new call is made and the state is saved at once, then at each answer of the calls in flight for 10 s;
  a product answered later is sent again by the next run.
- State: JSON file `front.css.sync.state-file`, written atomically and protected by a file lock (`.lock`), so it survives
  a restart and two instances sharing the file never run together. front-api is one jar per environment (beta, prod):
  a local file is enough; with several hosts, enable the sync on one instance only or share the volume.
- Safeguards: `max-requests-per-second` (2), `max-products-per-run` (0 = no limit), `verticals` filter, `gtins`
  closed list (empty = all products; GOU-2082 sample), a failed call leaves the state of that product untouched
  (retried next run, the rest is not resent).
- Incidents (GOU-4569): an error on one product (eligibility, mapping) skips that product and the run goes on; the
  report counts the skipped products and verticals (`productErrors`, `verticalErrors`, counters `css.products.errors`
  and `css.verticals.errors`).
- Deletes (GOU-4569, GOU-4897): sent last, once every vertical is read, in two groups. A vertical whose read fails
  gives no delete in either group.
  1. **Headline offer**: the products read by the run whose reasons hold `NO_FRESH_OFFER`, `UNUSABLE_HEADLINE_OFFER`,
     `STALE_HEADLINE_OFFER`, `UNCONFIRMED_HEADLINE_STOCK`, `UNRELIABLE_HEADLINE_MERCHANT` or `SLOW_HEADLINE_DELIVERY`
     (`CssExclusionReason.HEADLINE_OFFER_REASONS`, the only place of this list), other reasons or not. Always sent,
     whatever the guards: these reasons do not depend on the affiliation partners. Counted in `offerDeleted` (part of
     `deleted`) of the report, Metriks `params.offerDeleted` of `css.sync.deleted_24h`. When `offerDeleted` exceeds `max-delete-ratio` of the products held at the start of the
     run, the run raises an alert that holds nothing back (GOU-4907): `WARN`, `offerDeleteAlert` in the report, Metriks
     `css.sync.offer_deletes_alert_24h`. A simulated run raises it too; without held product there is none.
  2. **Others**: gone from the index, outside the closed list, any other reason. Sent only if two guards pass: the
     affiliation partners are loaded (after a restart with the api down, the merchant domains of their portals are
     unknown and products would wrongly fall under 2 merchants), and this group alone stays within `max-delete-ratio`
     (0.10) of the products held at the start of the run. Otherwise none of this group is sent: `WARN`,
     `deletesWithheld` and `deleteGuard` (`NO_PARTNERS`, `TOO_MANY_DELETES`) in the report, counter
     `css.products.deletes.withheld{guard}`, Metriks `css.sync.deletes_withheld_24h`. A withheld product is not renewed
     and expires at Google by itself.

  `max-products-per-run` counts the inserts first: a run whose inserts reach it sends no delete, neither group, and the
  next run tries again. When the cap falls within the deletes, the headline offer group goes first. An indexing outage
  longer than `front.css.headline-max-age` makes every headline offer stale: the next run then deletes every held
  product, with no guard.
- Failures: `PERMISSION_DENIED` and `UNAUTHENTICATED` abort the run at once. `RESOURCE_EXHAUSTED` pauses every call
  (10, 20, then 40 s) and tries that product again, 3 times at most, then rejects it; a new try counts in the rate
  limit and in `max-products-per-run`. After a first rejection, the other quota refusals of the run are rejected
  without any pause: products that Google always refuses do not hold the rest back. Other failures are not tried
  again, and `max-consecutive-failures` (10) in a row, in the order of the answers, abort the run. After an abort no
  new call is made; those in flight are still recorded.
- Metrics: `css.products.sent{type=insert|renewal}`, `css.products.rejected{reason}`, `css.products.deleted`,
  `css.products.expired`, timer `css.products.sync.duration` (a run), timer
  `css.products.call.duration{operation=insert|delete,result=success|<gRPC code>|UNEXPECTED}` (one call, as seen by
  front-api; `UNEXPECTED` is not an answer of Google and fails the run). The last log line of a run gives its duration,
  its calls and their average time; it is logged at `WARN` (prod logs `org.open4goods` at `warn`), as the end of a
  dry run and of a verdict read (GOU-4496).
- History (GOU-4497): each completed run report is appended to `<state-file stem>-history.json` next to the state
  file (atomic write, runs of the last 30 days, at most 500). `CssSyncStatsService` (exists with
  `front.css.enabled=true`, even when the sync is disabled) reads the files only: `lastRuns(window)` sums inserts,
  renewals, deletes and rejections by reason of the runs ended in `[now - window, now]`, plus the end of the last run;
  `heldProducts(delay)` counts the products of the state held by Google by vertical (a vertical whose products all
  expired stays at 0, an entry without vertical counts under `unknown` with a `WARN`), those expiring within the delay
  and those already expired. Counts only, never a GTIN. The run that appends ignores an unreadable history (`WARN`)
  and replaces it; `lastRuns` reads it strictly (`CssSyncHistoryStore#read()`, GOU-4498): a missing history is no
  run, a history that exists but cannot be read (corrupt, unknown field, not readable by the service, `null`
  document or run list, run without end or report, path that is not a regular file) throws.
  A run that throws is kept too (GOU-4496): `aborted`, `failure` = exception class or refusal reason (never its
  message, which may name a GTIN), counters reached before the failure; `lastRuns` also counts the `aborted` and
  `capped` runs and the failures by cause.
  `headlineStock` (GOU-4907) and `deliveryBySource` (GOU-4949) give the counts of the dry run for the products read by
  the run: the closed list only when `gtins` is set. A run written before these fields has `null`, never zeros; one
  written before `headlineStock.presumed` (GOU-5306) has 0 there. A front-api rolled back before GOU-5306 cannot read the
  history nor the dry run report that hold this field: copy the history file first, the next run replaces it.
  With `max-products-per-run`, a capped run does not read every vertical: compare its counts with `examined`.
- `front.css.sync.simulated=true`: whole job with the client that only logs (dry run).
- **Activation (lot 3 provides)**: a CSS account (`account-id`), a service account authorised on it with scope
  `https://www.googleapis.com/auth/content` (`service-account-path` or `service-account-json` from the secret store,
  never in Git), then `front.css.enabled=true`, `front.css.sync.enabled=true`, and the opt-in of the CSS programme
  on the Google side.
  - `account-id` is the **CSS domain** id: the CSS API product endpoints take `accounts/{cssDomainId}`, never a
    Merchant Center id.
  - The service account (`nudger-css-sync`, GCP project `nudger-fr`) is an Admin user of the CSS domain in CSS
    Center, the only access level the API documentation names. Its key reaches prod through the GitHub Environment
    secret `FRONT_API_CSS_SA_JSON`, rendered into the config tree as `front.css.sync.service-account-json`
    ([Service secrets](../docs/operations/prod-service-secrets.md)). Leave `service-account-path` unset: when set, it
    wins over the rendered key.
  - Google shows CSS product pages once more than 100 of them are approved (Presence on Google tab of CSS Center).
  - A closed sample is still possible: `front.css.sync.gtins` (for example `FRONT_CSS_SYNC_GTINS=<gtin1>,<gtin2>`).
    `max-products-per-run` alone is not enough: it applies to every run (6 h), so the next run would send other
    products. With `gtins`, every run only considers the listed products; a product sent before and missing from the
    list is deleted once its vertical is fully scanned, so Google holds exactly the listed eligible products. Listed
    GTINs not found are logged. Empty the list for the full send.

### Verdict of Google (GOU-4496)

`front.css.verdict.*` reads, once a day, the verdict of Google on the products it holds. **Read only** (no insert, no
delete) and **independent of the synchronisation**, which may stay disabled: it needs `front.css.enabled=true` and
`front.css.verdict.enabled=true` (default `false`). Covered by the agreement of Goulven on the first send (GOU-2082).

- Client: the same as the synchronisation (`CssSyncConfig` creates it when the sync or the verdict is enabled), with
  `front.css.sync.account-id` (CSS domain), `service-account-json`, `scope` and `simulated`.
- Read (`CssVerdictService`, thread `css-verdict`, `initial-delay` 10 min then `interval` 1 day): `cssProducts.list`
  by pages of 1,000 (`pageToken`), then `quotas.list`, paced at `front.css.sync.max-requests-per-second`.
- Files in `<front.css.output-directory>/verdict` (`CssVerdictStore`, atomic writes): `AAAA-MM-JJ.ndjson`, one line
  per GTIN (the `CssProduct` without its attributes: `destinationStatuses`, `itemLevelIssues`, `lastUpdateDate`,
  `googleExpirationDate`), kept 30 days; `summary.json`, the totals of the last read, or its cause when it failed.
- Totals for `front.css.verdict.country` (`FR`): `disapproved` when a destination refuses the country, else `pending`
  when one has it pending, else `approved` when one approves it, else `noStatus`; the 20 most frequent issues
  applying to the country (code, attribute, servability, products); the quota groups. The `destination` values are
  not documented by Google: they are logged at each read and kept in `summary.json`, never assumed by the code.

### Metriks endpoint of the CSS work (GOU-4498)

`GET /api/metriks/css` gives the CSS figures to the Metriks collector of open4goods-config as schema 2.0 events (same
JSON shape as api's `/api/metriks/*`). It is opened by the Metriks key only (`front.security.metriks-key`,
`ROLE_METRIKS`, see "Security"); hidden from the `front` OpenAPI contract (`@Hidden`), so the generated frontend
client does not change. It always answers 200, `Cache-Control: no-store`, and exists whatever `front.css.enabled`.

- Sources: files only (`CssDryRunService#readPersistedReport()`, `CssSyncStatsService`, `CssVerdictStore`): never a
  scan, never a Google call, aggregates only (no GTIN, instants truncated to the second).
- Events (group `css`, unit `count`); every id below is emitted whatever the state:
  - `css.eligibility.eligible` (`params.rows`: one row per vertical with `examined`, `eligible` and `exclusions` by
    `CssExclusionReason`), `css.eligibility.examined`, `css.eligibility.excluded.<reason in lower case>` (one per
    `CssExclusionReason`, 0 when none); `params.generatedAt` = date of the report;
  - `css.sync.held` (`params.rows` by vertical, `params.expired`), `css.sync.expiring_24h`, and over the runs ended in
    the last 24 h: `css.sync.inserted_24h`, `css.sync.renewed_24h`, `css.sync.deleted_24h`
    (`params.offerDeleted`: those of the headline offer, GOU-4897), `css.sync.rejected_24h` (`params.rows` by
    reason), `css.sync.runs_24h` (`params.lastRunAt` = end of the last stored run), `css.sync.aborted_24h` (failed runs included, `params.rows` by failure cause), `css.sync.capped_24h`,
    `css.sync.errors_24h` (products and verticals skipped on an error, `params.products`, `params.verticals`),
    `css.sync.deletes_withheld_24h` (runs in which a guard withheld deletes, `params.rows` by guard,
    `params.deletesWithheld`; GOU-4569), `css.sync.offer_deletes_alert_24h` (runs whose deletes for the headline offer
    exceeded `max-delete-ratio` of the held products, none withheld; GOU-4907);
  - verdict of Google (GOU-4496, `params.readAt`, `params.country`): `css.verdict.products`, `css.verdict.approved`,
    `css.verdict.pending`, `css.verdict.disapproved`, `css.verdict.no_status`, `css.verdict.approved_per_100`
    (unit `percent`, null with no product), `css.verdict.with_issues` (`params.rows`: top 20 issues),
    `css.verdict.quota_usage_max` (unit `percent`, highest daily use of a quota group, `params.rows` by group).
  - One event per vertical known by the report or the state (union of both, `unknown` excluded from eligibility):
    `css.eligibility.vertical.<id>.eligible`, `css.eligibility.vertical.<id>.examined`,
    `css.sync.vertical.<id>.held`. A known vertical with no product in a source gives 0 instead of disappearing
    (the `/metriks` cards come from the last run); `css.sync.vertical.unknown.held` counts the state entries without
    vertical.
- `params.state` says what a value means: `ok`; `no_report` (no completed dry run, value null); `sync_disabled`
  (`front.css.sync.enabled=false`, last figures of the files); `css_disabled` (`front.css.enabled=false`, value null);
  these are `ok` events, marked in the name too, never red on `/metriks`. `unreadable`: a report, state or history
  file that exists but cannot be read (an unknown field included, as for the write side), or whose figures cannot be
  built, gives `status: error` on the events that depend on it (history: `inserted_24h`, `renewed_24h`,
  `deleted_24h`, `rejected_24h`, `runs_24h`, `aborted_24h`, `capped_24h`, `errors_24h`, `deletes_withheld_24h`,
  `offer_deletes_alert_24h`) with a fixed `errorMessage` (details, path included, in the `WARN` log
  only). A corrupt history is still replaced by the next sync run (GOU-4497), which clears the error; with
  `front.css.sync.enabled=false` no run appends, so the error stays until the file is fixed or removed.
- Failed runs (GOU-4496): a dry run that fails keeps the previous report and its NDJSON files (new files are written
  aside, then moved) and leaves `report-failure.json`: the eligibility events become `error` (`params.state`
  `failed`, `params.generatedAt` of the kept report) until a dry run ends. Verdict: `verdict_disabled` and
  `no_verdict` are `ok` events without value; a failed read (`failed`, cause in `params.failure`), a summary older
  than two intervals (`stale`) or an unreadable one (`unreadable`) give `error`, never a zero.

## Contribution votes ip/ua purge

On every startup, once the application is ready, front-api runs on a background
thread the purge of the historical `ip` and `ua` fields of the
`contribution-votes` Elasticsearch index (board approval 2f4935d1, GOU-1230).
It removes only these two keys from the documents that hold one of them; no
other field changes and no document is deleted. It is idempotent: once the
index is clean, a run logs a single "rien à purger" line.

- `front.contribution-votes-purge.enabled` - toggle (default `true`,
  `FRONT_CONTRIBUTION_VOTES_PURGE_ENABLED`; `false` in the `local` profile).

It never blocks nor fails the startup: an error (Elasticsearch unreachable,
mapping where `exists` cannot see the fields) ends in one `ERROR` line and the
next startup retries. Every line starts with `contribution-votes purge ip/ua`
and holds counts only (documents before/after, with `ip` or `ua`, updated,
version conflicts, failures), never an IP or a User-Agent:

```bash
grep 'contribution-votes purge ip/ua' front-api.log
```

## Affiliation clicks mapping update

On every startup, once the application is ready, front-api writes on a
background thread the `AffiliationClick` mapping onto the existing
`affiliation-clicks` index (GOU-1828: `contentPath` as `keyword`). It is
additive and idempotent; no document is rewritten. An error ends in one
`ERROR` line starting with `affiliation-clicks mapping` and the next startup
retries; neither the startup nor the redirects are affected. See
[docs/architecture/affiliation-clicks.md](../docs/architecture/affiliation-clicks.md).

- `front.affiliation-clicks-mapping.enabled` - toggle (default `true`,
  `FRONT_AFFILIATION_CLICKS_MAPPING_ENABLED`; `false` in the `local` profile).

## Affiliation click reference

`/contrib/` redirects can carry the `AffiliationClick` id in the network's
reference parameter (Awin `clickref`, TradeTracker `r`, Effiliation `effi_id`,
Kwanko `argsite` on `mclic` and bare token `?P...V4` links, Materiel.net `data1` on `a_aid` links), so that
sales can be joined to clicks
(GOU-2522). Awin is on by default since 2026-11-21 (GOU-2526), Effiliation (GOU-4245), Kwanko and TradeTracker (GOU-4259) since 2026-12-14; Materiel.net is off by default: the redirect is then the token URL. See
[docs/architecture/affiliation-clicks.md](../docs/architecture/affiliation-clicks.md).

- `front.affiliation-click-ref.<awin|tradetracker|effiliation|kwanko|materielnet>-enabled` -
  per network (default `true` except Materiel.net, `false`, `FRONT_AFFILIATION_CLICK_REF_<NETWORK>_ENABLED`).

## Amazon search link by market

A product without any offer gets an Amazon search link on the store of its market. `front.amazon-search-link` holds
the French one; `front.amazon-search-link.markets.<MARKET>` holds the others (`BE`: `amazon.com.be`,
GOU-5238; `AT`: `amazon.de`, GOU-4380). A market without entry, or whose tag is empty, has **no Amazon link**: it never falls back to amazon.fr.

## Electricity price by market

`USAGE_COST_YEAR` is indexed once, at the French price (`averageKwhCost`). The front-api converts it for the other
markets with `averageKwhCostByMarket` (`_default.yml`): value on the page (with its sourcing), factual summary, and the
values, bounds and statistics of its search filter (`UsageCostConversion`). A market without its own price has no usage
cost, no energy sentence and no such filter, never the French figure.

## Affiliation target control

`/contrib/` redirects only reach a merchant or an affiliation network known by Nudger
(GOU-5221); any other target gets a 400 and records nothing. See
[docs/architecture/affiliation-clicks.md](../docs/architecture/affiliation-clicks.md).

- `front.affiliation-target.enabled` - toggle (default `true`, `FRONT_AFFILIATION_TARGET_ENABLED`);
  `false` lets an unknown target through and logs it.
- `front.affiliation-target.allowed-domains` - domains added to those of the affiliation partners,
  `front.merchant-domains` and `front.amazon-search-link`.
- `front.affiliation-target.merchants` - merchant names added to those of the same sources; any other name
  is recorded as `unknown`.

## API documentation

The frontend OpenAPI specification (`/v3/api-docs/front`) is public. Every
other endpoint, the Swagger UI (`/swagger-ui.html`) included, requires
authentication: the Nuxt server sends the shared `X-Shared-Token`, and users
get a JWT through Google sign-in (`POST /auth/google`). Include the access
token with the `Authorization: Bearer <token>` header.

## Edition contract (GOU-4376)

An edition is a market and a language (ADR 0025): `fr-FR`, `de-AT`, `fr-BE` (`Edition`, module `model`). Every public
endpoint takes an optional `edition` query parameter; without it, `fr-FR`. An unknown tag gives a 400
(`GlobalExceptionHandler`, as any parameter with an unreadable value). The language never comes
from the `Accept-Language` header or from user preferences, and there is no `X-Locale` response header.

- **Former parameter.** `domainLanguage=fr` is still accepted and means `fr-FR` (`LegacyDomainLanguageInterceptor`),
  because `mcp-server` sends it. Any other value without `edition` gives a 400. Remove it when no client sends it.
- **One rule for texts.** `Edition.localise(map)` gives the text of the edition's language, else the `default` entry
  for the editions in French (`fr-FR`, `fr-BE`: the language of the catalogue), else `null`. A missing translation is served as `null`, never as the French text. Names made of
  the brand and model, and catalogue keys, belong to no language and stay. The offer names are in French: only the
  editions in French use one as the name of a product; the others show the brand and model, else the GTIN.
- **Texts that depend on the market.** `Edition.localiseForMarket(map)`: `fr-BE` reads its own tag only, never the text
  written for France. The sales periods (`price-config.events`) are read this way, under the key `fr-BE`.
- **Prices** (GOU-4375). Offers, best price, counts, history, price sorts, filters and aggregations are those of
  `edition.market()`, through `OfferFreshnessService` and `MarketPriceFields.path(market, field)`. The price fields of
  the search requests and responses keep their name (`price.minPrice.price`, `offersCount`): `MarketFieldConversion`
  gives the index path. The lists and the search hold the products with a fresh offer in France or on the market of the
  edition (`OfferFreshnessService.listingMarkets`): a product offered in France only has no price on `de-AT`.
- **Affiliation partners** (GOU-5367). `GET /partners/affiliation` lists the partners of `edition.market()`
  (`AffiliationPartner.markets`: the home market of the feeds first, then their second markets). A partner without the
  field is a partner of `FR`. `affiliationLink` belongs to the home market: on a second market it is `null`.
- **Texts written by front-api** are in `texts/edition_<language>.properties` (`EditionTexts`), one file per
  language. No file: the text is `null`.
- **Indexability.** `base.indexable` is the answer for the requested edition (`EditionIndexingService`): the edition
  is live, the page has its URL, title and description in the language, and the product meets the edition's rule.
- **Alternates.** `alternates` (product `base`, category DTOs) maps each edition tag to the absolute URL of the same
  page, itself included, only where the page exists and is indexable. The map is the same in every edition, so that
  hreflang tags are reciprocal. The field is left out when no other edition has the page.

Settings, by tag, under `front.editions.<tag>`:

| Key | Meaning | Default |
|---|---|---|
| `base-url` | origin of the site, used in `alternates` | `https://nudger.fr` for `fr-FR` (`FRONT_EDITION_FR_FR_BASE_URL`), none elsewhere |
| `status` | `live` or `noindex` | `live` for `fr-FR`, `noindex` elsewhere |
| `index-rule` | `offer-or-score` or `offer-and-score` (offer of the market and ImpactScore V2) | `offer-or-score` for `fr-FR`, `offer-and-score` elsewhere |

Two other modules hold the same settings, and the values of an environment must agree: `ui` for the product sitemap
(`sitemap-index-rules.<tag>` = `index-rule`, same code `ProductIndexability`), and the Nuxt server for the `noindex` of
the whole edition (`NUXT_PUBLIC_EDITION_STATUSES` = `status`,
[Internationalisation](../frontend/docs/internationalisation.md#open-or-close-an-edition)).

## Building

From this directory run:

```bash
mvn clean install
```

Or build from the repository root:

```bash
mvn -pl front-api -am clean install
```

## Testing

Execute the tests with:

```bash
mvn test
```

## Observability

Each request is logged with endpoint, status, client IP and user subject. Metrics counters are exposed via Spring Boot Actuator at /actuator/metrics.

### Local caches (GOU-3644)

The `@Cacheable` caches of `CacheConfig` are bounded in bytes (`front.cache.*-max-bytes`, `CacheProperties`), each
value weighed by `CacheValueWeigher` (JOL). Rules:

- Caffeine runs its maintenance (eviction) on the writing thread (`executor(Runnable::run)`): never move it back
  to the common pool, where blocked workers delayed the eviction and let the heap fill up (GOU-3631).
- Never run blocking work (Elasticsearch, HTTP) on `ForkJoinPool.commonPool()` (`supplyAsync` without executor,
  parallel streams).
- A value heavier than 1/16 of its cache budget is returned but not cached (`BoundedCaffeineCache`).
- A value the weigher cannot measure is returned but not cached either, whatever the budget (GOU-4626), with one
  warning per value class. A new cached type must be measurable: add it to `CacheValueWeigherTest`.
- `CacheValueWeigher` sets `jol.magicFieldOffset=true` before the first JOL call (JOL reads it once; without it no
  record can be measured) and walks the graph itself: never go back to `GraphLayout.parseInstance`, which follows
  `Class` objects into the JVM caches and costs about 1 s per page of 100 products. No other class may use JOL.
- Meters per cache (tag `cache`): `cache.weighted.size` and `cache.max.weight` (bytes), `cache.oversized.rejections`
  (measured, too heavy) and `cache.weigher.fallbacks` (not measurable, 0 expected), next to the
  `CaffeineCacheMetrics` meters.

## Migration notes

DTO classes such as `ProductDto` are now implemented using Java records. This
means all fields are immutable and accessed via record accessors
(e.g. `dto.base()`). Ensure any custom code or tests no longer rely on
setters.
