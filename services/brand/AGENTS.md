# Brand Service

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#brand) for detailed guidance.

**Purpose**: Brand resolution and scoring logic reused across applications.

## Brand referential

- Production reads `brands-company-mapping.json` and `brands/{company-id}.json` from the `main` branch of
  `open4good/brands-company-mapping`. Schema changes stay additive: this loader ships to production
  before any JSON on `main` uses a new field.
- The referential is read at startup (on-disk copies younger than `refreshInDays`, default 1, are reused without any
  download), then once a day by `BrandService.reloadReferential()`, which downloads every file whatever the age of its
  copy: a correction merged on `main` reaches api and front-api within about a day, without a restart. The time is `brand.reload-cron` in
  the `application.yml` of api and front-api (11:00 in both, two hours before the 13:00 batch of the api: only a batch
  of more than 22 h reads two referentials); without that key nothing is reloaded (`ui`, which reads no brand data).
- A reload builds a new `BrandIndex` apart and publishes it with one write. A public method of `BrandService` reads
  `index` once and passes it on, never twice. This holds per method, not per page: a caller of several methods may see
  the reload between two calls. The miss counter and the evidence added by `addSourceEvidence` survive a reload.
- If the referential cannot be downloaded or read, has another version or no brand left, the previous index stays in
  service with an error `Brand referential not reloaded`, until the next day or a restart; a company file that cannot
  be read keeps its previous details. A reload replaces the cached copy of a file only once accepted
  (`RemoteFileCachingService.refresh`): a refused file is not left to the next startup.
- The startup follows the same rule (GOU-4979): a file whose copy is outdated is downloaded, and replaces that copy only
  once accepted. If it cannot be downloaded or is refused (unreadable, other version, no brand), the service starts on
  the outdated copy, left as it is for the next startup, with an error `starting on its cached copy` (a warning for a
  company file). A recent copy that is itself refused is downloaded again. The startup fails when neither the remote
  referential nor a copy can be used, a referential without any brand included. A `BrandReferentialLoader` (local
  profile of front-api, tests) goes through no cache and may return an empty referential.
- `company-id` is the brand-wide company. The optional `manufacturers` array
  (`[{ "categories": [vertical ids], "company-id", "sources": [] }]`) overrides it for the verticals it lists.
  `BrandService.manufacturer(brand, vertical)` returns that manufacturer and its group (`parentCompanyId`);
  `manufacturingSites(brand, vertical)` follows the same resolution and returns the raw sites.
- `BrandService.displayedManufacturingSites(brand, vertical)` returns the sites to display (display only, never part of
  the ImpactScore): those of the manufacturer resolved for the vertical, otherwise those of its group, otherwise none
  (the page shows "unknown"). A site applies to the vertical when its `categories` lists it or is empty. A site is
  dropped, with one warning per brand and vertical, when no source has both `url` and `license`, or when its
  `confidence` is `unknown`; only its licensed sources are kept. A `merchant_declared_country` site keeps its country
  and sources, never its city, coordinates or operator. The result is cached until the next referential load and is
  made of copies: the referential sites are left unchanged.
- Every source (`sources[]` of a site, a `manufacturers` entry, a score, an x-meta) may carry, additively, `license`
  (short text, e.g. `CC0-1.0`, `Licence Ouverte 2.0`, `Données publiées par la société`) and `licenseUrl`.
  `SourcedReference.isLicensed()` is true when both `url` and `license` are set.
- Company files (`brands/{company-id}.json`) also carry, additively:
  - `manufacturing[].confidence`: `group_factory` (factory of the group for this category),
    `merchant_declared_country` (country declared by the merchant) or `unknown` (default when absent).
    `lat` / `lon` are optional (a site known only at country level): check `ManufacturingSite.hasCoordinates()`,
    never assume them.
  - `commitments`: `[{ "type", "value", "detail"?, "url", "retrievedAt", "validUntil"? }]` with `type` among
    `sbti_validated`, `cdp_score`, `csrd_report`, `bcorp`; `value` is a boolean, `detail` a short text
    (e.g. the CDP grade `A-`). Display only: commitments never enter the ImpactScore.
- Baromètre SAV Fnac Darty (no product routing here; only the reliability note is read by the api, for the
  `BRAND_RELIABILITY` criterion behind a flag, see `api/AGENTS.md`), additively:
  - on a brand entry (the commercial brand, not its company), `serviceBarometer`:
    `[{ "edition", "family", "reliability"?, "repairability"?, "durability"?, "url", "retrievedAt" }]`. Each note is an
    integer from 0 to 200, stored separately and optional: a missing note stays `null`, never 0. A note out of bounds
    or not an integer is dropped alone; an entry without `url`, `edition` or `family` is dropped, with a warning.
    `BrandService.serviceBarometer(brand)` returns the kept entries.
  - at the top level, `serviceBarometerEditions`: `[{ "edition", "number", "period", "publishedAt", "url",
    "methodologyUrl", "publisherBrands": [], "families": [{ "family", "label"?, "verticalIds": [], "routing"?: { "attribute",
    "values": [] } }] }]`: the family → vertical table, data only. An edition or a family without id is dropped; a note
    of an unknown edition or family is kept (logged) and never prevents the brand from loading.
    `BrandService.isServiceBarometerPublisherBrand(brand)` is true for a brand listed in `publisherBrands` (a brand of
    the distributor that publishes the barometer, e.g. Proline), the brand and each listed name being resolved
    through the reviewed synonyms.
- Press articles (lot 4, GOU-3727), additively:
  - on a brand entry, `newsQuery`: the GDELT query of the brand, read by the collector of the referential only
    (`BrandReferentialEntry.getNewsQuery()`, `null` when absent).
  - in a company file, `news`: `[{ "brand", "title", "url", "domain", "language", "seenAt", "collectedFrom",
    "review": { "by", "at", "ref" } }]`, absent = empty. `seenAt` is GDELT's `seendate` (collection, not
    publication), an ISO 8601 date-time with offset (UTC, e.g. `2026-12-15T08:30:00Z`).
  - `Company.setNews` keeps an article only when every rule of `BrandNews.rejectionReason()` passes: `brand` set,
    `review.by` is `goulven`, `review.ref` is `GOU-<n>/<interactionId UUID>` (never a URL), `review.at` and
    `seenAt` are ISO 8601 date-times with offset and `review.at >= seenAt`, `url` is an absolute `https` URL,
    `domain` equals its host lower-cased without `www.`, `title` is plain text (not blank, 300 characters at most,
    no `<` directly followed by a letter, `/`, `!` or `?`, no control character), `collectedFrom` is `GDELT`,
    `language` is `fr`. The others are dropped with a warning naming the brand and the reason. The array is read
    leniently: a field of an unexpected JSON type, an element that is not an object or a `news` that is not an
    array is dropped the same way and never fails the company load.
  - `BrandService.news(brand)` returns the kept articles of the brand's company (`company-id`) whose `brand`
    resolves to the same reviewed brand, in file order. No 12-month window nor per-brand limit here (front-api
    applies them). Display only: an article is never a controversy and never enters the ImpactScore nor
    `BRAND_RELIABILITY`.
- Enum values are read leniently (case-insensitive, `-` or `_`) so a new value on `main` never fails a company
  load: an unknown site `type` or `confidence` reads as `unknown` and the site is kept; an x-meta of unknown
  `type` and a commitment of unknown `type` or without `url` are dropped with a warning.
- `BrandReferentialCompatibilityTest` loads verbatim, dated copies of `main` from
  `src/test/resources/brands-company-mapping/`; refresh them with a new dated directory, never by editing one.

## Product recalls

- `BrandRecallService.recallsForBrand(brand)` lists the `ProductRecall`s of a referential brand, all sources merged,
  most recent first: source, reference, date, product label, category and risk as written by the source, public URL,
  retrieval date. No score or severity is derived from them, and nothing enters the ImpactScore. A product present in
  both sources is listed twice, once per source.
- Sources, configured in `BrandServiceProperties.Recalls` (`refreshInDays`, default 1, applies to both):
  - RappelConso (`RAPPELCONSO`): `rappelconso-v2-gtin-espaces` on data.economie.gouv.fr (Licence Ouverte 2.0).
    `rappelConsoUrl` defaults to a JSON export of the used fields, non-food recalls only.
  - Safety Gate (`SAFETY_GATE`), the EU rapid alert system for dangerous non-food products: French XML weekly reports
    of the European Commission (CC0 1.0, `rapex-rapid-alert-system-non-food` on data.europa.eu, one report every
    Friday). `safetyGateReportsUrl` is the list of the reports, `safetyGateWeeks` (default 260, about five years) the
    number of most recent reports read. Label: `product` and `name` of the alert, joined by an en dash; risk: its `riskType`; reference: its
    case number; URL: its public alert page. A published report is cached for a year: once the cache is warm, a
    refresh downloads the list and the new report only.
- A recall is attached only when its raw brand, normalized, is a reviewed brand or synonym
  (`BrandService.reviewedCanonicalName`, no fuzzy matching, no miss counted) and its category is not one of
  `excludedCategories`; the others are counted in the load log (`not attached` for the brand lookup alone, then
  `excluded by category`). The source text is shown as is.
- Exact matching keeps namesakes outside the excluded categories: in the data of 2026-12-08, a circular saw blade
  branded `Black`, an eau de toilette branded `Tom`, leather shoes branded `Create`, a RappelConso `5s` branded `pro`
  are attached to the referential brands BLACK, TOM, CREATE and PRO.
- `excludedCategories` (`BrandServiceProperties.Recalls`, compared ignoring case, accents and spacing) lists the source
  categories that no vertical covers and that carried namesakes in five years of data (GOU-3997: toys branded `LG` by
  a toy importer): by default `bébés-enfants (hors alimentaire)` (RappelConso, top-level category: the sub-category is
  not read) and `Jouets` (Safety Gate). The rule is per category, not per brand: it also drops the genuine toy
  recalls of a referential brand (a vidaXL playset). A load that reads recalls but none in an excluded category logs
  a warning: the source has likely renamed a category, and the exclusion no longer applies.
- Each source is loaded through `RemoteFileCachingService` by `preload()` (called by front-api once started,
  GOU-5498) or else on the first call, then at most once per `refreshInDays`. Creating the service loads nothing.
  Loads run on a bounded pool of the service (one daemon thread per source,
  `brand-recalls-<n>`), never in the calling thread (GOU-3740): a call never waits and gets the last loaded recalls
  of each source (empty before its first load; Safety Gate's first load downloads one file per week, about 1 s each).
  A source has at most one load in flight; reads are lock-free (a `volatile` map replaced as a whole). A failing
  source (a weekly report included) keeps its last recalls (empty if none), logs a warning, never throws, and is
  retried after one hour. `close()` (called by Spring when the context closes) stops the pool and interrupts a
  running load.
- Tests: the package-private constructor takes the `RecallFeed`s with their executor (`Runnable::run` loads in the
  calling thread); the other one takes the pool, so that a test waits for its loads with `awaitTermination`.
