---
title: "ADR 0026: Product indexes, a lean global index and one index per vertical"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0026: Product indexes, a lean global index and one index per vertical

## Context

All products live in one Elasticsearch index, `products-moustik` (production, 2026-12-19: 134.5 M documents,
272 GB, 10 shards, 0 replicas, one node with 62 GB RAM and a 12 GB heap, disk 373 GB used of 894).

- Its mapping is `strict` at the root but has two dynamic maps whose **business key is part of the path**:
  `scores.<KEY>....` (~18 fields per key) and `attributes.indexed.<KEY>....` (5 to 6 fields per key). Every new key
  adds a subtree, and a mapping never shrinks.
- On 2026-12-18 the index reached its 1,500-field limit and writes that added a field were rejected (GOU-4461);
  #4371 raised the limit to 2,000. On 2026-12-19 it holds 1,546 fields: `scores` 789 (44 keys), `attributes`
  664 (119 keys).
- Each vertical adds 6 to 25 attribute keys and a few scores. With the owner's target of about **100
  verticals**, the current mapping would need ~10,000 fields and even a lightened one ~3,700.
- The searchable data is concentrated: 234,037 products have a vertical (laptop 106,518, smartphones 74,302,
  tv 13,782, the others under 12 k). All 23,757 scored products have a vertical. `attributes.indexed` exists on
  64.2 M products, 64.0 M of them without a vertical (`COLOR` 61 M). Embeddings (3.2 M) exist only on products
  without a vertical.

The analysis and the reproducible read-only queries are in the `analyse` document of GOU-4590. The owner decided
on 2026-12-19:

- **D1.** Products without a vertical stay (global search, open data, future verticals).
- **D2.** Target: about 100 verticals.
- **D3.** No stopgap: no intermediate limit raise, no lightening reindex. Go straight to the target.
- **D4.** Architecture: one global index and one index per vertical. A key/value model (`flattened` or `nested`)
  in a single index is not compared.
- **D5.** Freezing the batch during a reindex is acceptable.
- **D6.** `COLOR` outside verticals is useless: the global index needs **no** searchable attribute.
- **D7.** A clean reindex of the global index is planned, once the target is in place and validated. It drops the
  1,546 legacy fields, the residual keys and the root field `reviewMetadata`.

## Decision

### 1. Two kinds of index

| | Global index | Vertical index |
|---|---|---|
| Name | alias `products`, concrete `products-<yyyymmdd>` | alias `products-v-<verticalId>`, concrete `products-v-<verticalId>-<epochMillis>` |
| Common read alias | - | `products-verticals` (every vertical index) |
| Content | every product: the source of truth | every product whose `vertical` is the vertical, **excluded ones included** |
| `_source` | complete, minus `embedding` as today | complete, minus `embedding` |
| `scores`, `attributes.indexed` | in `_source` only, no field created | generated, typed fields (section 3) |
| Shards | 10, 0 replica (unchanged) | 1, 0 replica |
| Readers | reads by id (product page, aggregation, completions), global search, open data main pass, batch loads, exports, counts on root fields | category pages, filters, aggregations, sorts, nudge tool, MCP category search, vertical statistics, sitemap ranking, vertical generation statistics |

The base mapping (root fields, analyzers) is shared: a vertical index mapping is the global base mapping plus the
properties generated for its vertical. Field names do not change: a query on `scores.ECOSCORE.value` or
`attributes.indexed.WEIGHT.numericValue` keeps its path; only the target index changes. A product read by id is
always read from the global index.

**Projection scope (point 1): every product of the vertical, excluded ones included.** 234 k documents in total,
107 k for laptop. The invariant stays simple to check and repair ("vertical index `v` = global documents with
`vertical: v`"), counts of excluded products per vertical stay exact, and the `excluded` filter keeps its place
in queries. Projecting only the 25 k non-excluded products would make every exclusion change a move between
indexes, for a saving of a few hundred megabytes.

### 2. Writes

A single component, `ProductIndexWriter` (product-repository), turns a write into bulk operations on every target.
`ProductRepository` and the raw-client writers go through it; nothing else writes product documents.

- **Full write** of a product with vertical `v`: index in the global index and in `products-v-v`, in the **same
  bulk request**. Without a vertical: global only.
- **Previous vertical (point 2, amended by GOU-5711).** When the vertical `u` held by the global index differs from
  the new one, the bulk also deletes the id from `products-v-u`. The realtime path read the product by
  `ProductRepository.multiGetForAggregation` just before: the vertical noted at that read, before the aggregation can
  change it, goes with the write (`ProductWrite`, `StoredVertical`: known, none, or unknown). For the writes that carry
  it as unknown (batch, `sanitizeVertical`, completions, reference projection), `ProductIndexWriter` reads `vertical`
  from the global index before the bulk (`mget`, `_source: vertical`, at most 200 ids, those ids only).
  `delete(Product)` is fixed to delete by `getId()`, not `gtin()`.
  - Limit: when another write (batch, `sanitizeVertical`, completion, reference projection, direct save) moves a
    product from `u` to `v` between the read of the feed and its write, the feed write puts `u` back in the global
    index and leaves the copy of `products-v-v`. The next reconciliation of `v` deletes it, at the end of the next
    batch of `v` that indexes its products. The writer used to read `v` itself.
- **Partial updates (point 3).** `ProductPartialUpdateHolder` carries the product's vertical; its callers already
  hold the full product (`DataFragmentStoreService`). The price expiry sweep and the datasource purge (OFFERS)
  add `vertical` to the fields they read. The same painless script runs on both targets, in the same bulk. The
  backfill operations either target products without a vertical (`NatureBackfillOperation`) or go through the
  writer.
- **Failures.** A bulk is not atomic. An item that fails on a vertical index is counted in `IndexationRejections`
  and logged, like a global failure today; it does not fail the global write. The vertical index is repaired by
  the batch (below), so a lost item is stale until the next nightly run at worst. A bulk refused as a whole with a
  413 (above `http.max_content_length`, which each extra index brings closer), or whose connection Elasticsearch cuts
  before the client reads that 413, is sent again in halves, down to one product, the operations of a product staying
  together (GOU-4852, GOU-4860).
- **Reconciliation.** The vertical batch already loads every product of the vertical from the global index and
  rewrites it in full, so each nightly run re-projects the whole vertical. After the run, the batch deletes from
  `products-v-v` every id whose global document no longer has `vertical: v` (both sides fit in memory: 107 k ids
  at most) and logs the counts of both sides.
- **Vertical lifecycle.** Opening a vertical (even `enabled: false`) creates its index at api startup; the next
  batch fills it. A vertical removed from the configuration keeps its index until an Ops card deletes it.

### 3. Vertical mapping generated from the configuration (point 4)

`VerticalIndexMappingFactory` (api) builds the mapping from the loaded `VerticalConfig`:

- **Attributes**: every key of the vertical's matrix. Type: `MatrixAttribute.type` when the matrix is governed,
  else `AttributeConfig.filteringType`. Each key gets `value` (`keyword`, `ignore_above: 256`), and `numericValue`
  (`double`) when the type is `NUMERIC`. `name`, `provenance` and the legacy `source` are not mapped.
- **Scores**: `ECOSCORE`, the matrix keys whose attribute has `asScore: true`, the composite scores, `DATA_QUALITY`,
  `BRAND_RELIABILITY` and the declared `BRAND_<provider>_SCORING` keys. Each key gets `value` (`double`) and
  `ranking` (`integer`). Everything else (`absolute`, `relativ`, `metadatas`, `aggregates`, ids) stays in
  `_source` only. `absolute.count` is no longer searched (section 5).
- `scores` and `attributes.indexed` are `dynamic: false` in vertical indexes, not `strict`: a key produced but not
  declared (a brand score named from data) does not reject the product. The writer counts undeclared keys per
  vertical and logs each one when it first appears in a vertical, then at most once a day with the number of products
  written since its last log (GOU-5584), so the declaration is added instead of discovered in production.
- **Change of mapping.** At api startup the index manager compares the generated mapping with the live one.
  - An added key is a `PUT _mapping` (additive).
  - Any other difference (type changed, key removed) rebuilds the vertical index: create
    `products-v-<id>-<epochMillis>`, copy the vertical from the global index, switch the alias atomically, then copy
    again the products whose `lastChange` is later than the copy start, and keep the previous index for rollback.
    This reuses the versioned-index pattern of `IcecatIndexVersionManager`. Writes go to the alias, so a rebuild
    takes minutes and needs no freeze.
- A vertical index keeps the global `total_fields.limit` (2,000); the largest vertical today needs a few hundred.

### 4. Global index lean mapping (points 5 and 7)

- **Interim, without reindex.** Once every searching read is on vertical indexes (lot 5), `PUT _mapping` sets
  `dynamic: false` on `scores` and `attributes.indexed` of the live global index. New keys then stay in
  `_source` and create no field: the mapping stops growing at about 1,550 fields. ES allows updating `dynamic` on
  an existing object; an integration test proves it on ES 9 before the production change (lot 1).
- **Target (D6, D7).** The global mapping declares `scores` and `attributes.indexed` as `enabled: false` (one
  field each), drops `reviewMetadata`, the residual score keys (`CONSOMMATION ELECTRIQUE (ARRET)`,
  `POWER_CONSUMPTION`, `DECIBELS_MAX`, `DATA-QUALITY`, `ESG`, `BRAND_SUSTAINABILITY`) and attribute keys
  (`COMPARTMENT_COUNT`, `FREEZER_STARS`, French keys) from searchable fields. `enabled` cannot be changed on an
  existing object, hence the clean reindex (section 6). Product documents are not rewritten: their `_source` keeps
  every key, the by-id reads and open data exports are unchanged.
- Global reads that search `scores` today move:
  - counts of scored products (`countMainIndexHavingImpactScore`, `countMainIndexValidAndRated`) read
    `products-verticals`, since every scored product has a vertical;
  - `countScoredOutsideVerticals` and `exportIdsScoredOutsideVerticals` (score cleanup) query
    `products-verticals` for non-batched verticals and the global index on `impactScoreMeta`, which stays
    searchable. A product that leaves its vertical is written unscored, as the batch does today.

### 5. Reads and cleanups

- **Routing.** `ProductRepository` and front-api `SearchService` take the target from the request: a vertical
  gives `products-v-<id>`, several verticals give `products-verticals` with the `vertical` terms filter, none gives
  `products`. The inventory of the ~60 read paths and their target is in the `lectures` document of GOU-4590 and is
  the checklist of lots 4 and 5. MCP reads go through front-api and need no change.
- **Removed (filters always empty, `relativ` is disabled):** `ecoscoreRelativ` in `AllowedGlobalFilters`,
  `AllowedGlobalAggregations` and `FilterRequestDto`; the `relativ.value` line of `mapImpactScores`; the sort on
  `ECOSCORE_RELATIVE_FIELD`. `relativ.value` stays in `_source` for display.
- **Removed (no callers):** `scoreAbsoluteCardinality`, `scoreRelativCardinality`, `getAllHavingVertical`,
  `searchInValidPrices`, `getByTitle`, the uncalled counts, and the unused `ElasticProductRepository`.
- **Global sorts and filters on scores** (`ProductDtoSortableFields.ecoscore`, score entries of the global
  enums) are removed: the search page does not use them. `ProductController.sanitizeFilters` rejects a score or
  attribute field when no vertical is given.
- **Percentile filter.** `absolute.count` is the same for every product of a vertical. `SearchService` reads it
  once per vertical and score (cached until the next batch) and sends a `range` on `ranking`; the painless script
  goes.
- **`Score.value` is the raw value**, not `relativ.value`: `relativize()` writes only `relativ.value`. The nudge
  tool's minimum (`scoreMinValue`, for example repairability 6) is on the raw scale and stays correct. The
  `Score.java` comment is fixed.

### 6. Clean reindex of the global index (D7)

Run by an Ops procedure (`docs/operations/`), measured on beta first, once lots 1 to 5 are in production and
validated.

1. **Space.** The copy is temporary: both indexes coexist until the switch. The procedure starts only if the
   projected disk use stays under 80 % (ES low watermark: 85 %). The lean index is expected below 272 GB; beta
   gives the ratio, and `index.codec: best_compression` is measured there.
2. **Freeze** the batch (D5). Realtime ingestion and the price sweep keep running: `ProductIndexWriter` writes
   to both global indexes (old and new) during the copy.
3. **Copy** with `_reindex`, `op_type: create`, `conflicts: proceed`, sliced, throttled so that ingestion and
   search latency stay normal. A document already written by the double write is not overwritten by the older
   copy.
4. **Replay.** An update that targets an id not yet copied fails on the new index (`document_missing`); a
   delete of such an id answers `not_found` (404) and leaves nothing to delete. The writer records the ids of both
   cases; after the copy, each updated id is copied again from the old index, and each deleted id is deleted from
   the new one, since the copy may have brought it back.
5. **Check** counts, sample documents and the field count (`_mapping`), then **switch** the alias `products`
   atomically and stop the double write. The batch restarts.
6. **Rollback window**: the old index is kept 7 days. Deleting it is irreversible and needs a board approval.

### 7. Order of vertical openings until lot 5

The global index has ~450 fields left. Until `dynamic: false` is set (lot 5), every opening states its field
cost: new attribute keys x 5 to 6 fields, plus new score keys x ~18 fields (section Context). A vertical whose cost
exceeds 200 fields waits. A field added to `Score` or `IndexedAttribute` costs one field per existing key and waits
too.

## Migration lots

Each lot is an issue under GOU-4590 with the usual gates; production follows the release train and Ops cards.

| Lot | Content | Level |
|---|---|---|
| 1 | Prerequisites: alias `products` over `products-moustik` (code reads and writes the alias; ES roles in `infra-secrets-remote.sh` cover `products*`); IT proving the `dynamic` update on an existing object; dead code and `relativ` filters removed; `Score.java` comment | N3 |
| 2 | `ProductIndexWriter`, `VerticalIndexMappingFactory`, vertical index manager (create, additive mapping, rebuild with alias swap), previous-vertical read, partial updates carrying the vertical, raw writers routed, reconciliation. Behind `product-index.vertical-indexes` (list of verticals, empty by default) | N3, split write / mapping |
| 3 | TV trial: `tv` in the list on beta, category page and filters served by `products-v-tv`, latency p50/p95 of category queries measured against the global index. Proof on beta: yes | N3 |
| 4 | Every vertical: remaining vertical reads rerouted (repository counts and stats, `BrandScoreService`, sitemap, vertical generation statistics, open data impact pass, multi-vertical navigation on `products-verticals`), percentile as `range` | N3, split by module |
| 5 | Global reads on `scores` moved, then `dynamic: false` on the global `scores` and `attributes.indexed`, with a field-count check in the mapping runner | N3 |
| 6 | Clean reindex: lean mapping file, double write to two global indexes with replay, Ops runbook measured on beta, then production by Ops card | N3 + Ops |

## Consequences

- The global mapping becomes fixed: ~1,550 fields after lot 5, a few hundred after lot 6, whatever the number of
  verticals. A vertical costs only its own index (a few hundred fields, 1 shard).
- Every write of a product with a vertical costs a second bulk item. A page of full writes costs one `mget` of its
  verticals at most, none when all its products come from the feeds (GOU-5711). The batch rewrites at most 234 k
  products per night; the cost is small next to the 134 M documents of the global index.
- A vertical index can lag the global index by one failed item until the next nightly batch. Product pages read
  the global index and are never stale because of it.
- Changing an attribute or score type rebuilds one vertical in minutes instead of reindexing 272 GB.
- The Elasticsearch read connector and the `lecture-elasticsearch` skill must name the vertical indexes; the skill
  is managed and is updated by the owner from text written in the lot 4 issue.
- Out of scope, followed separately: the open data columns `source.*` of `ImpactDataset`, which nothing writes
  any more (goal 2.2).

## Amendments

- 2026-12-20 (GOU-4647, QA review of GOU-4590): section 6 step 4, a delete of an id not yet copied answers
  `not_found` and is replayed after the copy; section 7, the field cost of an opening is counted per key.
- 2026-12-20 (GOU-4647): `ProductIndexDynamicMappingIT` proves on ES 9 that `PUT _mapping` sets `dynamic: false` on
  `scores` and `attributes.indexed` of an existing index. The api puts `product-mappings.json` again at each
  startup and that file says `dynamic: true`: lot 5 changes the file, not only the live index.
- 2026-12-20 (GOU-4651, lot 3): the front-api routes the category search of a listed vertical to `products-v-<id>`.
  Until lot 4b, a search with a `rankingPercentile` filter stays on the global index: its script reads
  `scores.<KEY>.absolute.count`, which a vertical index does not map. A vertical index not created yet gives way to
  the global index.
- 2026-12-20 (GOU-4697, lot 3): the index manager copies the vertical from the global index when it **creates** an
  index too, before adding its aliases (section 2, "Vertical lifecycle": the next batch no longer has to fill it), so a
  search routed to it never reads an empty index.
- 2026-12-20 (GOU-4652, lot 4a): `ProductRepository` reads the vertical counts and statistics, the sitemap and the
  brand scores from `products-v-<id>`. A read of several verticals uses `products-verticals` only when each index
  exists, since the common alias would silently miss a vertical whose index is not created yet; otherwise the global
  index. `ui` reads `product-index.vertical-indexes` too (sitemap).
- 2026-12-20 (GOU-4653, lot 4b): the front-api search reads `products-verticals` for a search without vertical whose
  filters require several verticals (navigation), with the same existence check as lot 4a. The percentile count is
  kept one hour, the lifetime of the cached search results, not until the next batch: the front-api does not see the
  end of a batch. A percentile across several verticals matches nothing, since rankings are per vertical.
- 2026-12-20 (GOU-4654, lot 5): `product-mappings.json` keeps `dynamic: true`. `ProductIndexMappingRunner` applies it
  with `dynamic: false` on `scores` and `attributes.indexed` when `product-index.vertical-indexes` holds every
  configured vertical, so a deployment without the list (production until the train brings it) keeps searchable
  keys on the global index. It counts the fields after each mapping and stops the api start above
  `api.product-index-mapping.max-fields` (default 1,800). The rated counts read `products-verticals` when each listed
  vertical index exists, assuming the list holds every vertical. The score cleanup clears the vertical indexes too,
  by update by query on `products-verticals`, so that a cleared product is not found again there.
- 2026-12-20 (GOU-4655, lot 6a): `product-index.reindex-target` (api, empty by default) turns the double write on:
  `ProductIndexWriter` also writes the alias `products-next`, in the same bulk, with `require_alias`. A bulk delete has
  no `require_alias` and would auto-create an index named `products-next` when the alias is missing, so a delete is not
  sent there: its id is recorded in `products-next-replay`, as the id of an update refused with
  `document_missing_exception`. The replay deletes from the new index each recorded id that the global index no longer
  holds (section 6, step 4). Lot 6 is split in pull requests under 400 lines: double write (6a), lean mapping and new
  index, replay and runbook.
- 2026-12-20 (GOU-4744, lot 6b): with `product-index.reindex-target` set, `GlobalReindexService` creates the new
  global index at api startup with the lean mapping: `product-mappings.json` overlaid with
  `product-mappings-lean.json`, where `scores`, `attributes.indexed` and the legacy root objects still mapped in
  production (`reviewFacts`, `reviewFetchDiagnostics`, `reviewMetadata`, `reviews`: 1,582 fields read on 2026-12-20)
  are `enabled: false`, without dynamic templates. The legacy objects are listed because the root is `strict`: the
  `_reindex` would fail on them. `product-index.reindex-codec` sets `index.codec` (for instance `best_compression`).
  The service also creates `products-next` and `products-next-replay` when absent. `enabled: false` cannot go back
  to an object with fields, so after the switch `ProductIndexMappingRunner` puts the lean mapping on a lean index.
- 2026-12-20 (GOU-4745, lot 6c): the replay is `POST /batch/product-index/replay` (api, admin key), run before the
  switch, 200 recorded ids per page; a record is deleted with `if_seq_no`, so an id recorded again meanwhile is
  replayed again. The batch freeze of step 2 is the property itself: the nightly batch does not run while
  `product-index.reindex-target` is set; the backfills are stopped by hand. Every delete is recorded until the double
  write stops, so the runbook (`docs/operations/product-index-reindex.md`) replays just before the switch, then deletes
  from the new index the recorded ids that the old index no longer holds. A product written in the few milliseconds
  between the read of the replay and its write to the new index can keep the version read; its next write corrects
  it.
- 2026-12-21 (GOU-4802): a field added by a release deployed during the reindex was put on the old index at the api
  restart, never on the new one, whose `strict` mapping then refused every double write and stopped the copy. At each
  api startup, `GlobalReindexService` now puts the lean mapping on a new index that exists already and is lean (a
  failure is logged at ERROR, the alias is put anyway). It runs once the singletons are created
  (`SmartInitializingSingleton`), before the web server and the scheduled tasks start, so before any double write.
- 2026-12-23 (GOU-4938): `GlobalReindexService` refuses the reindex (ERROR, nothing created) while a configured vertical
  is missing from `product-index.vertical-indexes`: its filters and sorts on scores would break at the switch. The
  runbook holds the figures of the beta run (GOU-4781).
- 2026-12-24 (GOU-4937): `product-index.vertical-indexes` lists every configured vertical in the `application.yml` of
  `api`, `front-api` and `ui`, no longer in their `application-beta.yml`: lots 3 to 5 are active in production from the
  release that holds this change, the condition of section 6. A parity test fails when the three lists differ or when
  a configured vertical is missing. The `api` keeps an empty list in its `dev` and `local` profiles.
  `ProductIndexMappingRunner` now runs before the vertical index manager: the first copies last tens of minutes in
  production and must not delay the mapping of a field added by the same release.
- 2026-12-30 (GOU-5711): section 2, "Previous vertical": a full write of the feeds carries the vertical noted when the
  product was read, and the writer no longer reads it again. The other full writes keep the second read.
