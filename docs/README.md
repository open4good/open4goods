# open4goods Documentation

Use this directory as the canonical documentation entry point. Keep docs small,
owned, and linked from this index when they become durable project knowledge.

## Sections

- `architecture/`: cross-module architecture notes and long-lived technical designs.
- `adr/`: architecture decision records.
- `business/`: mission, governance, product, and project-management material.
- `conventions/`: documentation and repository conventions.
- `datasources/`: datasource onboarding guides.
- `design/`: visual identity proposals (phase 3 of the nudger.fr redesign), with
  their HTML mockups and measurement tools; see [the design index](design/README.md).
- `operations/`: local tooling, MCP servers, deployment, and runbooks. See the
  [dependency maintenance and deployment runbook](operations/dependency-maintenance.md)
  for Renovate review and release policy.
- `en/` and `fr/`: localized product-facing documentation.
- `templates/`: reusable documentation templates.

## Active References

- [Documentation guidelines](conventions/documentation-guidelines.md)
- [MCP server setup](operations/mcp-servers.md)
- [Public MCP server usage: Plausible (mcp.nudger.fr), Spring Boot Admin, Kibana](operations/mcp-usage.md)
- [Google SSO OAuth clients](operations/google-sso-oauth-clients.md)
- [Service secrets, beta and prod (render + restart)](operations/prod-service-secrets.md)
- [Beta service login: read-only admin session for QA (GOU-4879)](operations/beta-service-login.md)
- [Infrastructure secrets, beta and prod (wave 3 runbook)](operations/infra-secrets-rotation.md)
- [Elasticsearch read access: which account reads which cluster](operations/elasticsearch-read-access.md)
- [Frontend asset hardening](operations/frontend-asset-hardening.md)
- [HTML edge cache (Cloudflare)](operations/html-edge-cache.md)
- [Frontend SSR workers (Nitro `node-cluster`)](operations/frontend-ssr-cluster.md)
- [`Server-Timing` of the server-rendered pages](operations/frontend-server-timing.md)
- [Production log triage](operations/production-log-triage.md)
- [IndexNow for the product pages: property, log, limit, stop (GOU-5591)](operations/indexnow-product-pages.md)
- [front-api cache metrics, read on the prod host (GOU-3699)](operations/front-api-cache-metrics.md)
- [Products index mapping at startup, api only (GOU-1835)](operations/product-index-mapping.md)
- [Products index alias `products`, roles and switch, beta then prod (ADR 0026, GOU-4647)](operations/product-index-alias.md)
- [Clean reindex of the global products index: copy, replay, switch (ADR 0026, lot 6, GOU-4745)](operations/product-index-reindex.md)
- [EPREL curated matches: table format, verification, switch (GOU-4048)](operations/eprel-curated-matches.md)
- [Same product corrections: table format, verification, effect (GOU-5502)](operations/same-product-corrections.md)
- [Recreated products and lost verticals, count and repair (GOU-1700)](operations/product-recreation-recovery.md)
- [Beta deployment workflows (auto deploy on merge, BETA_DEPLOY_FREEZE, product pages smoke)](operations/ci-workflows-status.md)
- [Beta batch on demand: launch one or several verticals, refusals, limits (GOU-5868)](operations/beta-batch.md)
- [Open data generation in the api: schedule, manual run, monitoring (GOU-2248)](operations/opendata-generation.md)
- [Open data mirrors: data.gouv.fr sync from the public manifest (GOU-2241)](operations/opendata-mirrors.md)
- [Reference datasets snapshot: GET /reference-datasets or GET /feeds/line-registry as an artifact, beta or prod (GOU-3356, GOU-5715)](operations/reference-datasets-snapshot.md)
- [GitHub issues opened by a human: signed webhook to the Growth routine (GOU-5399)](operations/github-issue-intake.md)
- [Offer expiry by feed read: read the measure, decide on `on` (GOU-4803)](operations/offer-expiry-by-feed-read.md)
- [Feed line registry: turn the skipping on and off, reset, read the measures (GOU-5708)](operations/feed-line-registry.md)
- [ADR index](adr/README.md)
- [Icecat reference data](architecture/icecat-reference-data.md)
- [Open data: generation, manifests, distribution (GOU-2237)](architecture/opendata.md)
- [Agent runner API (ADR 0023)](architecture/agent-runner-api.md)
- [ETIM integration and cross-referential design](architecture/etim_integration_design.md)
- [Outbound affiliation clicks](architecture/affiliation-clicks.md)
- [Duplicate product pages: canonical to a master page (GOU-2733)](architecture/duplicate-product-pages.md)
- [Public Nudger MCP server for AI assistants (ADR 0022)](../mcp-server/README.md)
- [Ranking and listing disclosure, art. D111-6 C. conso (GOU-1995)](business/ranking-and-listing-disclosure.md)
- [Editorial line for blog and guides, in French (GOU-3060)](business/editorial-line.md)
- [External GTIN/ISBN datasources: integration plans](datasources/integration/README.md)
- [ImpactScore tables per category, generated from the configuration, in French (GOU-5829)](impactscore/tableaux.md)
- [ImpactScore V2 design (versioned methodology, coverage, switch, simulation)](impactscore/v2-design.md)
- [ImpactScore V3 design (frozen scales, published low value, "not applicable"), not active](impactscore/v3-design.md)
- [ImpactScore V1/V2 simulation of 2026-11-13 (GOU-1887)](impactscore/v2-simulation-2026-11-13.md)
- [ImpactScore method decisions, in French](impactscore/decisions.md)
- [ImpactScore operation: batch, checks, EPREL metrics](ImpactScore_Computation.md)
- [Verticals configuration: files, matrices, scoring of a criterion](VerticalsConfiguration.md)
- [Extended EPREL collect by headless Claude Code, POC tool (GOU-3274)](../scripts/extended-eprel/README.md)
- [ADR 0001: EPREL matching logic scoring](adr/0001-eprel-matching-logic-scoring.md)
- [ADR 0002: Product model identity confidence](adr/0002-product-model-identity-confidence.md)
- [ADR 0003: EPREL dry-run and logging redirection](adr/0003-eprel-dry-run-and-logging-redirection.md)
- [ADR 0004: Aggregation service design](adr/0004-aggregation-service-design.md)
