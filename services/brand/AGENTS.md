# Brand Service

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#brand) for detailed guidance.

**Purpose**: Brand resolution and scoring logic reused across applications.

## Brand referential

- Production reads `brands-company-mapping.json` and `brands/{company-id}.json` from the `main` branch of
  `open4good/brands-company-mapping`. Schema changes stay additive: this loader ships to production
  before any JSON on `main` uses a new field.
- `company-id` is the brand-wide company. The optional `manufacturers` array
  (`[{ "categories": [vertical ids], "company-id", "sources": [] }]`) overrides it for the verticals it lists.
  `BrandService.manufacturer(brand, vertical)` returns that manufacturer and its group (`parentCompanyId`);
  `manufacturingSites(brand, vertical)` follows the same resolution.

## Product recalls

- `BrandRecallService.recallsForBrand(brand)` lists the `ProductRecall`s of a referential brand, most recent
  first: source, reference, date, product label, category and risk as written by the source, public URL,
  retrieval date. No score or severity is derived from them, and nothing enters the ImpactScore.
- Source: RappelConso, `rappelconso-v2-gtin-espaces` on data.economie.gouv.fr (Licence Ouverte 2.0). Config in
  `BrandServiceProperties.Recalls`: `rappelConsoUrl` (default: JSON export of the used fields, non-food recalls
  only) and `refreshInDays` (default 1).
- A recall is attached only when its raw brand, normalized, is a reviewed brand or synonym
  (`BrandService.reviewedCanonicalName`, no fuzzy matching, no miss counted); the others are counted in the load log.
- Loaded lazily on the first call through `RemoteFileCachingService`, then at most once per `refreshInDays`. A failing
  source keeps the last recalls (empty if none), logs a warning, never throws, and is retried after one hour.
