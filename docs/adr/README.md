# Architecture Decision Records

Store ADR files as `NNNN-short-title.md`. Each ADR states its status (accepted,
superseded), the context, the decision and, when they are not obvious, its
consequences. Agents enrich or link an ADR when a change alters architecture,
cross-module contracts, infrastructure, data layout, security posture or
developer workflow. A decision that no longer matches `main` is revised or
deleted: Git history keeps the earlier text. Legal questions are out of scope
(see `AGENTS.md`, section 6.3).

## Decisions in force

### Product data and aggregation

- [ADR 0001: EPREL matching with score resolution](0001-eprel-matching-logic-scoring.md).
  When several EPREL candidates match a product, each gets a model-evidence
  score (3 exact, 2 or 1 partial, 0 none) and only a unique best candidate is
  accepted, so precision is kept while variants resolve.
- [ADR 0002: Product model identity confidence](0002-product-model-identity-confidence.md).
  `ProductModelCandidateHelper` is the single place that normalizes, scores
  and elects model candidates. Election is deterministic by evidence source
  (EPREL first, title-inferred last), weak evidence never promotes a named
  model, and sibling variants are rejected unless one safe winner exists.
- [ADR 0003: EPREL dry-run and logging redirection](0003-eprel-dry-run-and-logging-redirection.md).
  Completion services log through the parent's file logger, and EPREL
  matching can be traced on any GTIN through dry-run endpoints that write
  nothing.
- [ADR 0004: Aggregation service design](0004-aggregation-service-design.md).
  Aggregators are built by `AggregationFacadeService`, not as Spring beans.
  The standard chain is built once and shared, so its services hold no
  mutable state. The scoring chain is still built per run until its
  run-scoped state moves to a context object.
- [ADR 0007: Icecat module and data boundaries](0007-icecat-module-and-data-boundaries.md).
  `services/icecat` owns XML generation and parsing, versioned reference
  indexes and the live client, and never depends on `api`. Index rebuilds are
  explicit asynchronous commands behind read aliases.
- [ADR 0021: Reference datasets and projection onto products](0021-reference-datasets-and-projection.md)
  (amended 2026-11-15). Open GTIN/ISBN datasets are streamed and projected
  onto `Product` as synthetic `DataFragment`s, creating unknown products by
  default, with a per-source write whitelist and one `SourceAttribution` per
  source. A `ref-<id>` index exists only when a source must be searched at
  scale. `BarcodeValidationService` is the single identifier gate.
- [ADR 0024: Governed attribute matrices replace attributesConfig](0024-governed-attribute-matrices.md).
  Each vertical has a versioned matrix (`verticals/.../matrices/<id>.yml`):
  per attribute a definition, type, unit, admitted values, uses and an
  ordered list of admitted source classes with a measured confidence. The
  catalog keeps extraction mechanics only; a source not listed is rejected.
- [ADR 0026: Product indexes, a lean global index and one index per vertical](0026-product-indexes-global-and-per-vertical.md).
  The global index holds every product with `scores` and `attributes.indexed`
  in `_source` only; each vertical has a 1-shard index whose mapping is
  generated from its configuration and serves every search on scores and
  attributes. One writer feeds both in the same bulk, the nightly batch
  repairs the projection, and the global index is reindexed once, lean.
- [ADR 0027: Typed link between product pages, decided on proof](0027-same-product-link-and-proof.md).
  The brand and base model only give candidates; each page is joined to its
  twins on proof, or stays separate. A joined page carries the fresh offers
  of its twins next to its own, so the page and the lists show the same best
  price. Scores, canonicals and per-GTIN readers do not change.
- [ADR 0028: Manufacturer sites as a product data source](0028-manufacturer-sites-as-a-source.md).
  `services/brand-sites` reads the site of a brand, declared by a YAML file,
  into a store on disk; the projection of ADR 0021 completes products by GTIN
  from that store, under the class `MANUFACTURER`, ranked between EPREL and
  Icecat. Off by default; a brand is checked before it is enabled.
- [ADR 0029: Image analysis module, analysis store and optional worker](0029-image-analysis-module-store-and-worker.md).
  `services/image-analysis` does every image computation on ONNX Runtime and
  knows no product; `api` keeps the product rules. Results live in a store
  keyed by content hash and function version, not in the product. An optional
  external worker takes lots over HTTPS, and the server never depends on it.
- [ADR 0030: Feed line registry, in measure first](0030-feed-line-registry.md).
  The api keeps, per datasource configuration, the GTIN and 64 bit
  fingerprint of each feed line, outside the heap. A complete pass removes
  what it did not see, an incomplete one keeps it 48 h. Off by default,
  measured on beta; skipping a line comes with lots 3a and 3b.
- [ADR 0031: Smartphone variants: commercial model, axes, proof and lines](0031-smartphone-variants.md).
  A smartphone model is its brand and the commercial name read in its titles,
  never `MODEL` alone. Storage (and memory when several) makes list lines,
  colour and shade make swatches; each page joins its line on proof. The line
  head carries the line price; `ProductGroup` groups the colours of a line.

### Search and public surfaces

- [ADR 0012: Consumer product search](0012-consumer-product-search.md)
  (amended 2026-12-29). Public search is lexical, with no text embedding. A
  trial of semantic search within the verticals is authorised; it needs judged
  relevance and capacity benchmarks before any code reaches production.
- [ADR 0022: Public Nudger MCP server](0022-public-mcp-server.md). A separate
  `mcp-server` module exposes seven read-only tools over the front-api
  contract. Ranking is by ImpactScore or price only, merchant links go through
  `/contrib/` with a `/mcp/<client>` origin, logs never hold user text, and
  calls are rate-limited.
- [ADR 0023: Visitor product questions answered by an agent CLI](0023-visitor-product-questions.md).
  A visitor's buying question goes through a short grill, then an agent CLI
  (Claude Code or Codex, in an isolated runner container) writes an answer
  page from `mcp-server` data only. `api` orchestrates and validates the JSON
  output, an editor approves it, and the page is published at
  `/{vertical}/questions/{slug}`. Behind a flag, beta only.

### Markets and editions

- [ADR 0025: Market and edition](0025-market-and-edition.md). A market is a
  country (currency, merchant scope); an edition is a market plus a language
  (`fr-FR`, `de-AT`, `fr-BE`) on the national domain of the country, under a
  path prefix for a second language (`nudger.be/nl/`). Offers and prices are
  per market (a source can be declared for a second one), texts per language, with no silent fallback: an untranslated page
  is `noindex` and has no hreflang. hreflang is reciprocal and only targets
  indexable pages. The ImpactScore uses one European cohort, the same note
  everywhere, and each entry of a market in that cohort is a published version.

### Content and identity

- [ADR 0009: XWiki content and identity retirement](0009-xwiki-content-and-identity-retirement.md).
  Blog and editorial content are Nuxt Content collections reviewed through
  Git. Authentication is Google SSO through the Nuxt BFF, with a
  deny-by-default email-to-role map per environment.

### Delivery and operations

- [ADR 0006: GitHub Environments and systemd runtime](0006-github-environments-and-systemd-runtime.md).
  Service secrets live in the `beta` and `prod` GitHub Environments and are
  rendered on the hosts by `render-service-secrets.sh`. Non-secret config and
  host scripts stay in `open4goods-config`. Services run under fleet's
  `nudger-jvm@<service>` units.
- [ADR 0015: Paperclip issue governance](0015-paperclip-issue-governance.md).
  Paperclip owns active work, Git owns ADRs and contracts. Merges need an
  independent review and green CI; a merge deploys beta; production goes
  through the release train after the owner approves the release.
- [ADR 0019: Dependency maintenance and release policy](0019-dependency-maintenance-policy.md).
  Renovate opens grouped, scheduled PRs. Maven and frontend npm patches at least
  7 days old merge on green CI alone; every other update is reviewed by hand.
  Majors wait for a Dependency Dashboard approval, and security fixes are handled
  at once.

## Deleted records

Deleted on 2026-11-28 because their subject is no longer on `main`; their text
stays in the Git history: 0005 (B2B Product Data API), 0008 (generated MCP
tooling), 0010 (source-neutral product reference, superseded by 0021), 0011
(price observation time series), 0013 and 0014 (WorkOrder phases and
promotion), 0016 (secret-scan baseline), 0017 (B2B EPREL facets), 0018
(promotion readiness gate) and 0020 (legacy backup import).
