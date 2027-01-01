# Nudger Front API - AGENTS Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)  
> This guide **extends** the root conventions with front-API-specific rules for Spring Boot 4 and SpringDoc.

## 1. Mission
Provide a **clear and fully documented REST API** for the Nuxt 3 frontend, using Spring Boot 4 and SpringDoc.
The OpenAPI contract is generated directly from the annotated controllers and DTOs.

---
Main product endpoints are implemented by `ProductController`.

## 2. Architecture (hexagonal + cache)
~~~text
Controller  →  Service  →  Repository/Client
               ↘ cache  ↙
~~~
- **Controller** : HTTP, auth, validation, always returns a `ResponseEntity`.  
- **Service** : orchestration, localisation, statistics, cache abstraction.  
- **Repository/Client** : persistence access or open4goods services.

---

## 3. Tech stack

| Layer     | Choice              | Notes                                   |
|-----------|---------------------|-----------------------------------------|
| JDK       | 21 +                | No preview features                     |
| Framework | Spring Boot 4       | Exclude spring-boot-starter-webflux     |
| Docs      | springdoc-openapi   | Swagger UI auto-enabled                 |
| Build     | Maven multi-module  | **open4goods** parent                   |

---

## 4. Layout
~~~text
src/main/java       ← REST & service code
src/main/resources  ← configuration
src/test/java       ← unit tests
~~~

---

## 5. Build & Test
~~~bash
# Build the module
mvn --offline clean install

# Run only the tests
mvn --offline test

# From the repo root
mvn --offline -pl front-api -am clean install
~~~

### Configuration properties

The module exposes configurable security settings via
`front.security.*` mapped by `SecurityProperties`:

- `front.security.enabled` - toggle Spring Security.
- `front.security.cors-allowed-hosts` - list of allowed CORS origins.
- `front.security.metriks-key` - key of the Metriks workflow (GOU-4498), sent raw in the `Authorization` header
  (never a query parameter, never `Bearer`). `MetriksKeyFilter` grants `ROLE_METRIKS` alone, only on
  `/api/metriks/<segment>` (strict pattern, constant-time comparison of the trimmed header with the trimmed key);
  `/api/metriks/**` requires `ROLE_METRIKS`.
  Blank (default): no Metriks key is accepted. Never commit or log it.
- `front.security.service-login.*` - read-only service login of QA on the beta (`POST /auth/service`, GOU-4879,
  `docs/operations/beta-service-login.md`): `enabled` (`application-beta.yml` only), `token-sha256`,
  `session-duration` (30 minutes at most). `ServiceLoginService` answers 404 without the `beta` profile or with the
  `prod` one, whatever the properties. Its session holds `ROLE_ADMIN_READ` alone: never accept that role in a
  `@PreAuthorize` nor give it a refresh token. Never log the token nor its fingerprint.

`impactscore.brand-reliability-verticals` (GOU-4406, GOU-4408) lists the verticals whose V2 matrix takes
`BRAND_RELIABILITY`. It must equal the api value in every profile (`BrandCriteriaVerticalsParityTest`): the api
stores the score and its `methodologyRevision`, front-api exposes the matrix, `ui` compares the
revision to write the sitemap (GOU-5922). Never set it in one module only.
Beta overrides live in `application-beta.yml` (profile `beta` of `jvm-launch.sh`, `spring.profiles.active=nudger,beta`);
wave 1 (GOU-4442) lists `tv,smartphones,dishwasher` there, prod keeps the blank `application.yml` value.
The brand part of the ImpactScore (`impactScore.brandCriteria`, `ImpactScoreConfigDto.brandCriteriaEnabled` and
`brandCriteriasPonderation`, GOU-4437) is mapped only by `ImpactScoreBrandCriteriaMapping`, from the active matrix and
the stored `BRAND_*` scores (metadata keys of `BrandReliabilityScore`): never derived from the ImpactScore, never
imputed, and absent from the JSON while no brand criterion is active (`@JsonInclude(NON_NULL)`). Rules in
`docs/impactscore/v2-design.md`, 4.1. Its source per vertical (`ImpactScoreConfigDto.brandCriteria` and
`BrandVerticalDto.brandCriteria`, GOU-4438) is built only by `ImpactScoreBrandSourceService`, with the api batch's
edition rule (`ServiceBarometerEdition.inForce`): never a second rule in front-api.

`impactscore.score-without-offers-verticals` (GOU-5820) lists the verticals in ImpactScore version 3 whose products
without offers nor score are scored too, out of the ranking (`docs/impactscore/v3-design.md`, 9). It must equal the api and ui
values in every profile (`BrandCriteriaVerticalsParityTest`). Such a page is `RATED` with a `null` position and
`ratedCount`. Whether a stored score is current goes through `ImpactScoreConfig.isCurrentMethodology` or
`ProductRepository.currentImpactScoreQuery`: never compare the revision of a product without offers yourself.

`impactscore.reserved-places-verticals` (GOU-5744) lists the verticals whose first places go to the products whose
criteria are filled in enough (`docs/impactscore/v2-design.md`, 2.4). It must equal the api value in every profile
(`BrandCriteriaVerticalsParityTest`), except between the two steps of a switch (`docs/impactscore/decisions.md`): the api
ranks, front-api sorts and explains. A list "best ImpactScore first" of one
vertical goes through `ReservedPlaces`, in Elasticsearch or in memory. `reservedPlaces` and `placement` are absent from
the JSON while the rule does not apply.

ImpactScore version 3 (GOU-5825, `docs/impactscore/v3-design.md`, README "ImpactScore, methodology version 3"): the
scale of a category, the detail of a product's score and the calculation file are mapped only by
`ImpactScoreV3Mapping`. A stored score is read by `ImpactScoreV3Mapping.stored` alone (the engine's
`ImpactScoreBreakdown.ofStored`): never write a condition on versions, revisions or status next to it, never call
`ImpactScoreBreakdown.of` (the batch's) nor compute a note or a score here. Empty means "the score without its detail",
never "not rated". A note comes from `ImpactScoreConfig.relative` (which throws before version 3 and for a brand
criterion: test `isV3Active()` first), a bound and a low value from `frozenCriterion`. Every version 3 field is absent
from the JSON while the vertical is not in version 3 (`@JsonInclude(NON_NULL)`): a dormant `v3` block changes no
character of an answer, and the tests named in the README keep it so.

Rate limiting is configured via `front.rate-limit.*` mapped by
`RateLimitProperties`:

- `front.rate-limit.anonymous` - requests per minute for unauthenticated users.
- `front.rate-limit.authenticated` - requests per minute for authenticated users.

Visitor questions (ADR 0023) are configured via `front.questions.*` mapped by `QuestionsProperties`
(`enabled` is `false` by default: every `/questions/**` endpoint answers 404; daily per-IP quota, length bounds).
Never log the visitor text, email or tracking token; see README "Visitor questions".

Offer freshness is configured via `front.offers.max-age` mapped by
`OfferFreshnessProperties` (default: the api rule `ProductRepository.VALID_UNTIL_DURATION`); an offer whose
`expiresAt` is in the future stays fresh beyond it (`OfferValidity`, GOU-5705).
Any code exposing offers, prices or `/contrib/` links must read them through
`OfferFreshnessService`, never `Product.bestPrice()`, `getOffersCount()` or
`getPrice().getOffers()` directly (see README "Offer freshness"). Pass it the market of the edition
(`edition.market()`); a query takes the path of a price field from `MarketPriceFields.path(market, field)`, never by hand.
A product query keeps `SearchService.singleStaleOfferQuery(offerFreshnessService.freshSince())` in its
`must_not`: never compute the freshness cutoff from a constant.

Google CSS preparation is configured via `front.css.*` mapped by `CssProperties` (disabled by default; dry run
by default; the Google client exists only with `front.css.sync.enabled=true` (GOU-2081, README "Google CSS
synchronisation") or `front.css.verdict.enabled=true` (read only, GOU-4496, README "Verdict of Google"), never in
CI/beta: use `SimulatedCssProductsClient`; the verdict path never inserts nor deletes). The eligibility reads offers
through `OfferFreshnessService` and merchant domains through `MerchantDomainsService.domainResolver()` (see README
"Google CSS dry run"); never send `rating`/`reviewCount`. The offer sent as headline offer is
`OfferFreshnessService.headlineOffer`, the one of the top of the page and `offers.headlineOffer` (GOU-4562, README
"Headline offer"): never another rule, never a fallback to another offer, and `headlineOfferLink` is its `/contrib/`
link, never `cppLink`. `cppLink` alone carries `front.css.cpp-link-tracking-params` (GOU-4733): never add it to the
canonical URL of the page. The scheduled dry run (`front.css.dry-run-cron`, `-` =
disabled by default) goes through `CssDryRunService#start()`; figures for monitoring come from the files only
(`CssDryRunService#persistedReport()`, `CssSyncStatsService`, GOU-4497): never a scan or a Google call per HTTP
request, never a GTIN in an aggregate. `GET /api/metriks/css` (`MetriksController`, `CssMetriksService`, GOU-4498)
exposes them to the Metriks collector: `ROLE_METRIKS` only, `@Hidden` from the frontend contract (hence no
`edition`), always 200; keep its event ids stable (README "Metriks endpoint of the CSS work", per-vertical
events at 0 for every vertical known by the report or the state), a missing report or a disabled module is an `ok`
event marked in `params.state`; a report, state or history file that exists and cannot be read is `error` on the
events depending on it, with a fixed message (never a path or an exception text). Read the history strictly for
figures (`CssSyncHistoryStore#read()`), leniently only on the write side (`load()`).

Open data metadata (`/opendata/*`) is read from the published `manifest.json`
(`{open-data-config.public-base-url}/manifest.json`) by `OpenDataManifestService`, configured via
`front.opendata.*` mapped by `OpenDataManifestProperties` (cache TTL, timeouts, `max-age` of the
`openDataManifest` health component, GOU-2290). Never use the live index counts for these endpoints, never
throw: an empty base URL means no HTTP call and null values; an unreadable manifest gives null values or the last
manifest read, and a `DEGRADED` health that never turns the aggregate DOWN (see
`docs/architecture/opendata.md`).

The factual product summary (`names.factualSummary`, GOU-2802) is built by `ProductFactualSummaryService`
when the vertical YAML sets `factualSummary.enabled`, or when `front.factual-summary.enabled-verticals`
(`FactualSummaryProperties`, empty by default) lists the vertical in one environment (beta check). Never fill a
missing fact; rules in README "Factual product summary".

Product names of technical models (`SAMSUNG SM-A175F/DSB`, GOU-3016) are replaced by the commercial name deduced from
the offers (`Samsung Galaxy A17 4G 128 Go`) only for the verticals of `front.commercial-name.enabled-verticals`
(`CommercialNameProperties`, `smartphones` in `application.yml` since GOU-3793), in display name, card name, page
title and meta title. Never store it, never change a URL; any product label goes through
`ProductSeoMetaService.commercialLabel`. When the offers do not agree, keep the current name; the network (`4G`,
`5G`) is kept only when they agree on it (GOU-3024). For the brands of
`front.commercial-name.reference-suffix-brands` (`samsung`), the page title and meta title end with the reference
(`... 128 Go SM-A576B/DS`, `ProductSeoMetaService.pageTitleLabel`, GOU-3792); display and card names stay short.
The H1 of colour variants sharing their title ends with the `COLOR` attribute
(`ProductSeoMetaService.withColorSuffix`, GOU-4033), never the display or card name; their meta title too, unless it is
too long: the colour is the first thing it drops, before the features and the suffix, and comes back when no suffix fits
anyway (GOU-4775). Only in the verticals of
`front.title-color-suffix.enabled-verticals` (`TitleColorSuffixProperties`, empty by default; rollback: empty list).
`ProductTitleCollisionService` keeps the shared labels in memory; it never throws and reports nothing until computed.
A value indexed as a code (ADR 0025, section 10) is shown through `AttributeConfig.valueLabel(code, language)`: the
`label` of the aggregation buckets (`SearchService.withValueLabels`, after the cached search) and of the indexed
attributes, the colour suffix and the meta description features. Never another language and never the code as a label:
a missing label stays absent, and the caller shows the value as before.
A yes/no attribute (`BOOLEAN`, or a raw oui/non/true/false without configuration) is never a bare value in the meta
description: true, it reads `name : value` and is left out when its name is the product type; false, it is left out.
A value of 3 characters or less without unit nor suffix (energy class `G`) reads `name : value` too, and is left out
without attribute name (GOU-4754).
The description keeps as many features as its 160 characters hold (GOU-4672); the title keeps two measured ones.
Rules in README "Shared page titles".
Rules in README "Commercial name of technical models".

`base.duplicateGroup` (GOU-2733) is mapped by `ProductDuplicateGroupService` from the group the batch stores on
the product, only when the vertical YAML sets `masterCanonical.enabled` or `front.master-canonical.enabled-verticals`
(`MasterCanonicalProperties`, empty by default, beta check) lists it; never for `smartphones`, whose exact duplicates
get it from `VariantLines.canonicalHead` when `variants.google` or `variants.google-verticals` is on (GOU-5765), and
only when that head is indexable in the edition (`EditionIndexingService.isIndexable`, read through an
`ObjectProvider` to break the cycle; the ui sitemap applies the same rule, GOU-5783).
`masterFullSlug` follows `ProductCanonicalUrl`; `base.indexable` keeps its D2 meaning. By the same rule,
`SearchService` leaves the non-master pages (`duplicateGroup.canonicalised`) out of every product list (GOU-3326). See
`docs/architecture/duplicate-product-pages.md`.

`same-product.enabled-verticals` (`SameProductProperties`, ADR 0027, GOU-5502) is declared with the same value as the
api. Test a vertical with `SameProductViewService`. In an enabled vertical, a caller that sends `joinedOffers=true`
(GOU-5504) gets the offers of the twins (`modelGroup.twins`) on the page, the cards, the lists, their counts, `/search` and
`/suggest`, each with its `twinGtin`. Without it, or elsewhere, neither the request nor the answer changes: the MCP server
and the alerts never send it.

- With the same parameter, `attributes.twinAttributes` of the page gives the values of the twins for the attributes it
  lacks, each with its `twinGtin` (GOU-5506). Read them through `TwinAttributes.shown`, for display only: never add them to
  `indexedAttributes`, which the structured data and the comparisons read. The lists, `/search` and `/suggest` never carry
  them.
- Java reads the offers through `OfferFreshnessService.freshPrices(product, market, joined)`, Elasticsearch through
  `JoinedOffersQuery`. Same rule on both sides: change them together (`SearchServiceVerticalIndexIT` compares them).
- Filters are plain clauses. Runtime fields serve only the sort and the aggregations of the index of one vertical, never
  the global index: without that index, the list is not joined.
- Price histories, trends, last offer dates, indexability, sitemap and `BrandScoreService` stay on the offers of the page.
- The Google CSS feed always reads the joined offers in an enabled vertical, while a page shows them only once the site
  sends `joinedOffers`. Never enable a vertical in production before that site is online, and disable it first when the
  site is rolled back: Google would get a price that the page does not show.
- The list and the page may differ in one case: the best offer of the page itself has expired, others of its own are
  fresh, and its twins count. The list then ignores every offer of the page itself until `PriceExpirySweepService` (api,
  every 30 minutes) writes the new best offer.
- The exact duplicates of a smartphone (ADR 0031) join the same way outside the lists with one entry per line:
  `SameProductViewService.joinsDuplicates`. Never widen `isEnabled` for them: the Google CSS feed reads it, next to its own
  rule for these offers (`CssDuplicateOffers.carriesDuplicates`: `variants.enabled` or `variants.google` of the YAML, not
  the lists of the environment). An entry of a line shows `modelGroup.line`, which already holds these offers: never add
  them on top.
- `ProductController` passes `joinedOffers` through `SameProductViewService.applies`: where no joined offer can show, the
  one-hour caches of `SearchService` hold a single answer.

`base.variants` (`ProductVariantsService.page`, GOU-5764) lists the pages of the model of a phone, by capacity then colour,
for its swatches and its price grid. Product page only, with `joinedOffers=true`, when `variants.enabled` or
`variants.enabled-verticals` lists the vertical, and only on a page whose proof is `CERTAIN`. It shares its single
multiget (`VariantLines.LINE_NAME_FIELDS`) with `base.productGroup`: never add a read of the variants elsewhere, and
read nothing when both flags are off. New and used prices stay apart (`newPrice`, `usedPrice`); the entry of the page
(`current`) has the prices of its buy box, offers of its exact duplicates included, which the page joins under the same
flag, like the searches with a text and never an entry of a line. `color` is a code, `shade` a French phrase of the
vocabulary for the tint of the swatch, `colorLabel` the text to show.

`base.nearModel` (`ProductNearModelService`, GOU-5753) links a page that the batch left separate to another one of its
model, on the product page only and when the caller sends `joinedOffers=true`. It has its own flag, whatever the joined
view: `sameProduct.nearModel` in the vertical YAML or `same-product.near-model-verticals` (front-api only, empty by
default), tested with `SameProductViewService.isNearModelEnabled`. Never compute the verdict again: read `modelGroup`.
An `UNPROVEN` page never carries a `difference`; unknown or incomplete evidence gives none. The proof of a correction is
never served. The other pages are read in one request limited to the useful fields (`ProductRepository.multiGetFields`),
never when the flag is off, the parameter absent or the answer a list. A new measure of the model needs its
`near-model.<KEY>` texts, a new colour family of `sameProduct.colors` its `near-model.COLOR.<FAMILY>` ones. Rules in `docs/architecture/duplicate-product-pages.md`, "Near model".

The brand score per vertical (GOU-3473) is computed only by `BrandScoreService`: mean ImpactScore of the rated
products of the category page (current methodology only, `ProductRepository.currentImpactScoreQuery`), brand keys merged through `BrandService.resolve` (never string equality), threshold
of 5 products, cache `front.brands.score-cache-ttl` (`BrandsProperties`). Never add a brand criterion, xmeta, agency
rating or `BRAND_*_SCORING` to it, never write it to a product. Rules in README "Brand score per vertical".
The `/brands` endpoints (GOU-3474 and GOU-3497, `BrandsController` and `BrandPageService`) are always on (flag
removed, GOU-5058). The brand slug derives from the canonical name of `BrandService.resolve` only, never from a
`company-id`; the manufacturer and group per vertical come from `BrandService.manufacturer`. The commitments of these
companies and the brand's recalls (`BrandRecallService`, GOU-3732) are display only: never derive a score or a rating
from them, and a failing recall source must give an empty list, never a 5xx. The Baromètre SAV notes of the brand
(`serviceBarometer`, `barometerPublisherBrand`, GOU-4000) are display only too: three separate notes, `null` when not
published (never 0), no aggregated note. The `manufacturing` sites of each vertical (GOU-4412) come from
`BrandService.displayedManufacturingSites` only: display only, an empty list means unknown (never guess a country),
never expose coordinates or a distance. The press articles (`news`, GOU-4474) come from `BrandService.news` only,
checked again before serving (`BrandNews.rejectionReason()`, `https`), last 12 months on an injected clock, 5 at most,
never the `review`: never a controversy, never part of a score. `GET /brands/slugs` (GOU-4660) lists the brands
`GET /brands/{slug}` serves, from the same `BrandPageService.servedBrands()`: never a second rule nor another source
for the sitemap or the links. The product page link (`identity.brandSlug`, GOU-4661) comes from
`BrandPageService.servedSlug` only (raw brand through `BrandService.resolve`, same `servedBrands()`): `null` when the
brand page would answer 404, never a slug computed by the frontend. It reads the score cache only
(`BrandScoreService.cachedScores`) and never computes: never call `scores()` from a product page path; the scheduled
`refreshEnabledVerticals` fills the cache. Rules in README "Brand pages endpoints".

Global search relevance is configured via `front.global-search.*` mapped by
`GlobalSearchProperties` (accessory terms, ranking weights, long tail filter).
It only applies to `SearchService.globalSearch`; never route `search()` through
`GlobalSearchRelevance` (see README "Global search relevance").

### Local profile (offline startup)

`application-local.yml` holds the offline defaults for the `local` profile (the module's
default profile, see root `README.md`, "Running Locally (Offline Mode)"). It must start with no
network, no token and no pre-existing cache file; `LocalProfileOfflineStartupTest` enforces
this. When adding an integration with an external system, give it a `*.enabled` flag defaulting
to `true` (so `default`/`devsec` are unaffected) and set it to `false` here, or make its startup
fail-soft (log + degraded health) -
never require a network call or a token to reach `Started NudgerFrontApiApplication`.

---

## 6. SpringDoc Rules

### 6.1 Controller annotations

| Required               | Why                                 |
|------------------------|-------------------------------------|
| `@Operation`           | summary, description                |
| `@ApiResponse`         | document every HTTP status code     |
| `@Parameter`           | path/query/header parameters        |
| `@RequestBody`         | POST/PUT payload                    |
| `@SecurityRequirement` | auth or captcha                     |
| `@Tag`                 | group controllers                   |

Every controller MUST declare at the class level :
```
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
```

> **Rule**: add `schema = @Schema(...)` for every `@Parameter` to specify the type.
> Missing schemas lead to `UNKNOWN_PARAMETER_NAME` fields in the generated Nuxt client.
>
> Example:
> ```java
> @Parameter(name = "page[number]", in = ParameterIn.QUERY,
>     description = "Zero-based page index",
>     schema = @Schema(type = "integer", minimum = "0"))
> ```

**Example**
~~~java
@Operation(
    summary = "Get product offers",
    description = "List offers for a GTIN, sorted by total price.",
    parameters = {
        @Parameter(
            name = "gtin",
            description = "GTIN 8-14 digits",
            required = true,
            example = "00012345600012")
    },
    responses = {
        @ApiResponse(responseCode = "200", description = "Offers found",
            content = @Content(mediaType = "application/json",
                schema = @Schema(implementation = OfferDto.class, type = "array"))),
        @ApiResponse(responseCode = "404", description = "Product not found")
    }
)
public ResponseEntity<List<OfferDto>> getOffers(@PathVariable String gtin) { ... }
~~~

### 6.4 Edition contract

- Every exposed controller method takes
  `@RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition` and documents it in the
  `@Operation.parameters` array (optional, default `fr-FR`).
- Pass the `Edition` through to the service layer. Read a localised map with `Edition.localise(map)` only: a missing
  translation is `null`, never the text of another language.
- A sentence written by front-api goes in `texts/edition_<language>.properties` (`EditionTexts`), not in Java.
- Details: README "Edition contract".

### 6.2 DTO annotations  
*Every field* must have `@Schema`.

~~~java
public record OfferDto(
    @Schema(description = "Merchant name", example = "Amazon")
    String datasourceName,

    @Schema(description = "Displayed offer title", example = "Oral-B Electric Toothbrush")
    String offerName,

    @Schema(description = "Total price", example = "29.99", minimum = "0")
    double price,

    @Schema(description = "ISO 4217 currency", example = "EUR",
            allowableValues = {"EUR", "USD", "GBP"})
    String currency,

    @Schema(description = "Product URL", format = "uri",
            example = "https://example.com/product/123")
    String url
) {}
~~~
*Prefer Java `record` for immutability.*

### 6.3 Enums & nested DTOs
- Enums: either `allowableValues`, or annotate the `enum` class directly.  
- Nested DTOs follow the same rules - no exceptions.

---

## 7. Validation checklist
1. `mvn spring-boot:run`
2. Open `/swagger-ui.html` (authenticated; `/v3/api-docs/front` is public)
3. Verify:  
   - all endpoints are listed  
   - each DTO field has description & example  
   - 4xx/5xx responses documented  
   - arrays & nested objects resolved correctly  

---

## 8. Coding standards

| Rule                               | Reason                          |
|------------------------------------|---------------------------------|
| Always return `ResponseEntity`     | Explicit status & headers       |
| Ban `Map<String,Object>`           | Schema clarity                  |
| Mark nullable fields explicitly    | Client safety                   |
| Use constants for descriptions     | DRY & consistency               |
| Test controllers & inner services  | No contract regressions         |
| Controller logging                 | INFO on method entry, WARN for validation issues, ERROR for critical failures |



## 9. Documentation

Follow java / spring documentation best practices :
* Use javadoc at class, field and method level
* Use inline code comments to leverage human
* Keep README.md and AGENTS.md up to date

### 9.1 documentation baseline

* Every class MUST expose detailed Javadoc at class level
  and for each public or private method. Mention parameters, return values and error handling when relevant.
* Add light inline comments when business rules are non obvious. Prefer short, focused comments over redundant prose.

### 9.2 Spring configuration metadata

* Whenever a `@ConfigurationProperties` class is created or updated, mirror its structure in
  `src/main/resources/META-INF/additional-spring-configuration-metadata.json` so IDE auto-completion stays accurate.
* Nested collections should use the `[].property` notation (e.g. `front.partners.mentors.partners[].name`). Include
  defaults and descriptions when available.

---

## 10. Quick references

| Action          | URL / Command        |
|-----------------|----------------------|
| Raw spec        | `GET /v3/api-docs` (Basic auth)  |
| Swagger UI      | `GET /swagger-ui.html` (Basic auth) |
| Build module    | `mvn --offline clean install`  |
| Tests only      | `mvn --offline test`           |

---
## 11. Contract-first workflow
- Les contrôleurs et DTOs sont la **source unique** du contrat OpenAPI.
- Toute évolution utilisée par le frontend doit être implémentée ici (contrôleur ou DTO), puis validée via `mvn --offline clean install`.
- Le fichier `/v3/api-docs/front` obtenu sert ensuite à régénérer le client dans le dépôt `frontend` (`pnpm generate:api`).
- Ne jamais modifier manuellement la spécification ou le code généré.

END
