# Products index mapping at startup (GOU-1835)

This note says which application writes the settings and mapping of the
products index (alias `products`), when, and which log lines to look for when
it fails.

## Which index

The index is the Spring property `product-index.name`, default the alias
`products` over one concrete index
([product-index-alias.md](product-index-alias.md), ADR 0026, GOU-4647,
GOU-4677). The `api` creates the index only when the property names
`products-moustik`; under the alias it never creates it (an absent alias is a
failed attempt), and the field limit below is read and raised on each concrete
index behind it.

The concrete index changes at each clean reindex
([product-index-reindex.md](product-index-reindex.md), step 7): `products-moustik`
until the first one, `products-20261221` on beta since 2026-12-21. The commands
below read the alias `products`. Where they name `<index>` (close, settings,
open, cluster health), use the concrete index that `GET _alias/products`
returns: an index no longer behind the alias is a frozen copy, so a command on
it changes nothing for the applications.

## Vertical indexes (ADR 0026, lot 2)

The `api` property `product-index.vertical-indexes` (comma-separated vertical
ids) lists the verticals whose products are also written to the alias
`products-v-<verticalId>`, by `ProductIndexWriter` (product-repository). Since
GOU-4937 the `application.yml` of `api`, `front-api` and `ui` lists every
configured vertical, for beta and production alike; the `api` empties it in its
`dev` and `local` profiles. Empty, every write is the former request on the
global index. Not empty:

- a full write of a listed vertical indexes the global index and the vertical
  alias in the same bulk, and deletes the id from the previous vertical alias
  when it changed. The previous vertical comes with the writes of the feeds,
  which have just read the product (GOU-5711); for the others, the writer first
  reads `vertical` from the global index (`mget`, 200 ids at most);
- vertical items carry `require_alias`: a vertical index not created yet
  refuses them instead of being auto-created; those refusals (404
  `no such index [...] and [require_alias] ...`) are counted with the other
  rejections but logged once per vertical every 10 minutes, with their total
  since the previous line (WARN `Vertical index products-v-<v> missing: <n>
  items refused (require_alias) since the last log`, GOU-4724);
- another item refused by a vertical index is counted with the full indexation
  rejections and logged at ERROR (`vertical index items refused by
  Elasticsearch, global writes kept`); the global write is kept and the nightly
  batch rewrites the vertical;
- a key of `scores` or `attributes.indexed` missing from the vertical mapping
  (`dynamic: false`) is written but stays in `_source`, not searchable. The
  writer counts the products per key (`ProductIndexWriter.undeclaredKeys()`,
  keys `<verticalId> scores.<KEY>` and `<verticalId> attributes.indexed.<KEY>`)
  and logs each key at WARN when it first appears in a vertical, then at most
  once a day with the products written since its last log (`Vertical <v>: keys
  {scores.<KEY>=<n>} are not in the mapping of products-v-<v>, kept in _source
  but not searchable`, GOU-4678, GOU-5584; again after an api restart):
  declare them in the vertical configuration. The declared keys are read on the
  live mapping of the alias and kept 10 minutes, so a key added by an api
  startup is no longer counted after at most 10 minutes. A mapping that cannot
  be read counts nothing for 10 minutes and never blocks the write (WARN
  `Mapping of products-v-<v> not read`, silent when the index is missing);
- scripted updates (realtime partial updates, datasource purge OFFERS, expired
  price sweep, backfill engine) run the same painless script on the global
  index and on the vertical alias, in the same bulk (GOU-4650). The vertical
  comes with the product (`ProductPartialUpdateHolder`, or the `vertical` field
  read with it). A product missing from its vertical index is skipped there
  (`document_missing_exception`, not counted): the batch adds it. A backfill
  restore writes the global index only (the backup holds no vertical);
- after the batch of a listed vertical, the reconciliation deletes from its
  alias the ids whose global document no longer has this vertical (checked by
  a realtime `mget` before the delete), and logs `Reconciliation of
  products-v-<v>: N products in the vertical index, M of the vertical in the
  global index, K deleted from the vertical index`.

Writers outside `ProductIndexWriter`: `NatureBackfillOperation` targets the
products without vertical only (query and script); `clearScores` skips the
products of the batched verticals, which include every listed vertical;
`BackupService` copies to a new physical index, not to the live aliases.

## Who writes it

Only the `api` writes the products index mapping, once per startup, after its
Spring context is created (`ProductIndexMappingRunner`, an
`ApplicationRunner`). During a clean reindex, `GlobalReindexService` also puts
the lean mapping on the new global index, earlier in the startup (see "Deploy
order for a new field").

- Index absent: created with `product-settings.json` and
  `product-mappings.json` (module `model`).
- Index present: the `index.mapping.total_fields.limit` of
  `product-settings.json` is set on it when higher than its current one
  (`PUT _settings`, never lowered), then `product-mappings.json` is put on it
  (`PUT _mapping`). A mapping change only adds fields; existing fields never
  change.

### Field budget (GOU-4461)

Elasticsearch rejects a document that would add a field beyond
`index.mapping.total_fields.limit`; the other documents of the same bulk
request are indexed. `attributes.indexed` is dynamic, so a new attribute key,
or the `provenance` of a key never written before, adds fields. On
2026-12-18 the production index had exactly 1,500 fields (`scores` 789,
`attributes` 620), its limit: the 40 refrigerators with `LOW_NOISE` needed
`attributes.indexed.LOW_NOISE.provenance` and were rejected at every batch
and sanitisation, keeping their former attributes (`FROID STATIQUE`, `1 PORTE`).
Before GOU-4461 the limit was only read when the index was created. It is now
2,000 and the `api` raises it on the existing index at startup.

Check the margin, read only:
`GET products/_settings/index.mapping.total_fields.limit` and the
number of fields of `GET products/_mapping`.

`ui` and `front-api` never write to the products index at startup. The
`Product` document has `createIndex = false` and `alwaysWriteMapping = false`.
Before GOU-1835, building the `ElasticProductRepository` proxy ran `exists`
then `PUT _mapping` in `ui` and `api`, and any transient Elasticsearch failure
there failed the whole startup (GOU-1812, 2026-11-07). That repository had no
caller and was removed (GOU-4647).

A new field of `product-mappings.json` therefore reaches the production index
when the `api` restarts, not when `ui` restarts.

### Lean global mapping (ADR 0026, lot 5, GOU-4654)

When `product-index.vertical-indexes` holds every configured vertical, the
searches on `scores` and `attributes.indexed` read the vertical indexes, and
so do the counts of rated products (`products-verticals`, once each listed
vertical index exists) and the score cleanup outside the batched verticals
(global index on `impactScoreMeta`, `products-verticals` on `scores`). The
`api` then creates or puts the global mapping with `dynamic: false` on
`scores` and `attributes.indexed`: a new key stays in `_source` and adds no
field; the keys mapped before stay searchable. Otherwise
`product-mappings.json` is put as is (`dynamic: true`) and an INFO line names
the verticals without index. Removing a vertical from the list puts
`dynamic: true` back at the next startup.

After each mapping the `api` counts the fields of each concrete index (objects,
leaves and multi-fields, as Elasticsearch counts them against the limit). Above
`api.product-index-mapping.max-fields` (default 1,800; 0 disables the check),
it logs an ERROR and stops starting. Check on beta, read only, that a new key
adds no field: the number of fields of `GET products/_mapping` before and
after a batch that writes it.

### Deploy order for a new field (GOU-1882, `impactScoreMeta`; GOU-2233, `nature`; GOU-2301, `sources`; GOU-3302, `sourceAttributions`; GOU-3941, `attributes.indexed.*.provenance`; GOU-4686, `price.datasources`; GOU-4802, `price.offerFeedKeys` and `price.minPrice.feedKey`; GOU-4803, `price.feedOffers`; GOU-4896, `price.minPrice.stockStatus`; GOU-4370, `price.minPrice.market`; GOU-4375, `price.markets`; GOU-5705, `price.minPrice.expiresAt`; GOU-5759, `modelGroup.lineKey`, `modelGroup.lineHead` and the stored-only line fields; GOU-5760, `modelGroup.line` and `modelGroup.variants`; GOU-5762, `modelGroup.clicks`, stored only)

The root of the mapping is `strict`: a document carrying a field the index
mapping does not know yet is **rejected**. When a release adds a field that
the batch writes (for example `impactScoreMeta`, ImpactScore V2 design 1.3):

1. Deploy and restart the `api` first (a full release does), so the mapping
   is put before the first batch writes the field.
2. Check the `api` log: `action MAPPING_UPDATED` (or `CREATED`), not
   `failed after 3 attempts`.
   These INFO lines (`VerticalIndexManager`, `GlobalVerticalIndexCopier`, `ProductIndexWriter`) show in
   beta and prod through the `logging.level` keys of the api `application.yml` (GOU-4723), although
   `org.open4goods` is at WARN there.
3. Check the mapping, read only, with the Ops account:
   `GET products/_mapping/field/impactScoreMeta.*` must list the new
   properties (`GET products/_mapping/field/nature` for the
   `nature` keyword, `.../_mapping/field/sources` for the `sources` keyword,
   `.../_mapping/field/price.datasources` for the `price.datasources`
   keyword, `.../_mapping/field/price.offerFeedKeys,price.minPrice.feedKey`
   for the two feed key keywords,
   `.../_mapping/field/price.minPrice.stockStatus` for the stock state of the
   best offer, `.../_mapping/field/price.minPrice.market` for its market,
   `.../_mapping/field/price.minPrice.importedAt` for the import date of its
   feed, `.../_mapping/field/price.markets.*` for the prices of the markets
   other than France: 6 fields per market,
   `.../_mapping/field/price.minPrice.expiresAt,price.markets.*.minPrice.expiresAt,modelGroup.twins.*.minPrice.expiresAt`
   for the expiry date of the best offer: one `date` per market and per twin
   market, `.../_mapping/field/modelGroup.lineKey,modelGroup.lineHead,modelGroup.name,modelGroup.shade,modelGroup.clicks`
   for the variant lines of the smartphones: a keyword, a boolean, two
   keywords and a long with `"index": false`).
   `_mapping/field` returns leaf fields only: for an object without
   properties it answers `{"<index>":{"mappings":{}}}`, as for a missing
   field, even when the object is mapped. Read these from the whole mapping;
   an empty `{}` then means the field is missing:
   - `GET products/_mapping?filter_path=*.mappings.properties.price.properties.feedOffers`
     for `price.feedOffers`, the offers of the other feeds of a merchant
     (expected: `"type": "object", "enabled": false`);
   - `GET products/_mapping?filter_path=*.mappings.properties.modelGroup.properties.variants`
     for the variants of a smartphone model (expected: `"type": "object", "enabled": false`), and
     `.../_mapping/field/modelGroup.line.colors,modelGroup.line.prices.*` for its line summary: a keyword,
     then 4 fields per market (FR, BE, AT) and per condition (`newPrice`, `usedPrice`);
   - `GET products/_mapping?filter_path=*.mappings.properties.sourceAttributions`
     for `sourceAttributions` (expected: `"type": "object", "dynamic": "false"`).

   The vertical indexes get the same
   additive fields at the same startup (`VerticalIndexManager`, action
   `MAPPING_UPDATED`): check one with
   `GET products-v-tv/_mapping/field/price.offerFeedKeys`.
4. Only then let the batch run. On beta first, then production.

During a clean reindex ([product-index-reindex.md](product-index-reindex.md)),
the new global index created by an earlier startup gets the new fields at the
same `api` restart (GOU-4802): `GlobalReindexService` puts the lean mapping on
it when it is lean, log `Clean reindex: lean mapping put on the existing index
<new>`. It runs once the Spring singletons are created, before the web server
and the scheduled tasks start, so before any double write to `products-next`.
Check it like the others: `GET <new>/_mapping/field/price.offerFeedKeys`. A
new index that is not lean (WARN `exists but is not lean`) or an ERROR `lean
mapping not put on the existing index` needs Ops: see "Fields added during the
reindex" in [product-index-reindex.md](product-index-reindex.md).

If step 2 fails, the batch rejects every product it scores until the next
successful `api` restart: restart the `api` (see "After an ERROR") before the
next batch. For `price.datasources` (GOU-4686), `price.offerFeedKeys`
(GOU-4802) and `price.feedOffers` (GOU-4803) it is worse: every product write carries them, an empty list
included, so the realtime ingestion and the price sweep have every write
refused too, not only the batch. Restart the `api` at once. The same goes for
`price.minPrice.stockStatus` (GOU-4896), carried by every product whose best
offer was read since that release. It needs no reindexing: a product indexed
before has none, to be read as unknown, until its offers are read again (offers
expire after 2 days). `price.markets` (GOU-4375) is written only for a product
offered outside France: a missing mapping refuses those products alone.
`price.minPrice.market` (GOU-4370, ADR 0025) is carried by every product write
with a best offer, realtime ingestion, price sweep and batch: same urgency, the
`api` first. It is stored without being indexed (`index: false`) and needs no
reindexing: a product indexed before has none, read as France (`FR`).
`price.minPrice.importedAt` (GOU-5190) is carried by every product whose best
offer comes from a feed with a known import date (Awin): the `api` first too.
It is a stored date, neither indexed nor sortable (`index: false`,
`doc_values: false`), and needs no reindexing: a product indexed before has
none, and its page dates the price by the read, as before.
`price.minPrice.expiresAt` (GOU-5705, flux lot 2) is the date until which the
best offer stays valid although its feed row was skipped; the same field is in
`price.markets.<M>.minPrice` and `modelGroup.twins.<M>.minPrice`. The readers
(search, counts, sitemap, price sweep) query it from that release, but nothing
writes it yet (lot 3): no write is refused, no reindexing is needed, and a
product without it follows the 2-day rule, as before. Put the mapping (`api`
first) before the release that writes it.

### New analyzers: language sub-fields of `offerNames` (GOU-4403)

`offerNames.de` and `offerNames.en` (ADR 0012, ADR 0025 section 11) use the
analyzers `german_unstemmed` and `english_unstemmed` of `product-settings.json`.
The analysis settings are only read when the index is created (at startup the
`api` sets only `index.mapping.total_fields.limit` on the existing index, see
"Field budget"): on an index created before GOU-4403, the `PUT _mapping` fails
(`analyzer [german_unstemmed] has not been configured`) and **no new field of
that release reaches the index** until Ops adds the analyzers. The field limit
is set before the `PUT _mapping` and is not held back by that failure. The
French search reads `offerNames` only and does not change at any step.

Ops, on beta first, then on production, **before** the release that carries
GOU-4403 restarts the `api` (an index can hold unused analyzers). An index
created by a clean reindex already has them: run the check of step 3 first, and
if it lists them, skip steps 1 and 2.

1. Copy the `analysis` object of `model/src/main/resources/product-settings.json`
   at the release tag.
2. `POST <index>/_close`, then
   `PUT <index>/_settings` with `{"analysis": <that object>}`, then
   `POST <index>/_open`. The index serves no search between close and
   open: do it at low traffic, and wait for
   `GET _cluster/health/<index>?wait_for_status=yellow`.
3. Check: `GET products/_settings?filter_path=**.analysis` lists
   `german_unstemmed`, `english_unstemmed` and the unchanged `french`.
4. Deploy and restart the `api`; its log shows `action MAPPING_UPDATED`
   (after `index.mapping.total_fields.limit raised from <old> to <new>` on the
   first startup that carries GOU-4461), and
   `GET products/_mapping/field/offerNames` lists the `de` and `en`
   fields.
5. Reindex in place the products that have a vertical and an offer, so that
   they fill the sub-fields:
   `POST products/_update_by_query?conflicts=proceed&wait_for_completion=false&requests_per_second=500`
   with the body
   `{"query":{"bool":{"filter":[{"exists":{"field":"vertical"}},{"range":{"offersCount":{"gt":0}}}]}}}`
   (about 49 k documents in production on 2026-12-18), then follow the task
   with `GET _tasks/<task id>`. Do not run it on the whole index: 133 M
   documents take about 46 h at 500/s. The other products (no vertical or no
   offer) get the sub-fields at their next write by the batch; until then, an
   English query still finds them through `offerNames`, as before. Products
   written by the batch after step 4 already have them. Until step 5 ends, a
   German or English query still matches `offerNames`, as before.

`ProductIndexMappingRunnerIT.c6_languageSubFieldsReachAnIndexCreatedWithoutTheirAnalyzers`
runs this procedure on a real Elasticsearch.

## Retries and startup

At most 3 attempts. The delay before the second one is
`api.product-index-mapping.retry-delay` (default `2s`), doubled before the
third. After the third failure the `api` keeps starting: the index exists in
production and its current mapping stays usable. Only fields added since the
last successful startup are missing from the mapping until the next restart.

## Log lines

All lines come from `org.open4goods.api.services.ProductIndexMappingRunner` in
the `api` log and start with `Products index mapping: index products` (the
alias; `index products-moustik` before GOU-4677).
Beta and prod set `org.open4goods` to `warn`; `api/src/main/resources/application.yml`
keeps this logger at `INFO` so the result line stays visible.

| Level | Message | Meaning |
| --- | --- | --- |
| INFO | `action CREATED, attempt n/3, <f> fields, scores and attributes.indexed <not dynamic\|dynamic>, <d> ms` | Index created with settings and mapping. |
| INFO | `action MAPPING_UPDATED, attempt n/3, <f> fields, scores and attributes.indexed <not dynamic\|dynamic>, <d> ms` | Mapping put on the existing index. |
| INFO | `scores and attributes.indexed stay dynamic, verticals [..] have no index of their own` | The global mapping is not lean: list these verticals in `product-index.vertical-indexes`. |
| INFO | `index.mapping.total_fields.limit raised from <old> to <new>` | Field limit of `product-settings.json` set on the existing index (before the mapping). |
| WARN | `attempt n/3 failed` | One attempt failed. The line carries the full stack trace, `Caused by` included: read the last `Caused by` for the root cause (timeout, 401/403, `cluster_block_exception`...). |
| ERROR | `failed after 3 attempts, <d> ms, mapping not applied; the api keeps starting` | All attempts failed. The `api` runs with the mapping already in the index. |
| ERROR | `interrupted after n attempt(s)` | The JVM was stopping during a retry wait. |
| ERROR | `holds <f> fields, above api.product-index-mapping.max-fields <m>: the api stops starting` | The mapping grew past the budget: find the new keys in `GET products/_mapping` before raising the threshold. |

```bash
grep -A60 'Products index mapping' /opt/open4goods/logs/nohup-api.log
```

## After an ERROR

1. Read the `Caused by` of the three WARN lines.
2. Check the index state, read only, with the Ops account:
   `GET products/_settings?filter_path=**.blocks` (no block expected)
   and `GET _cluster/health/<index>`.
3. Once Elasticsearch is healthy, restart the `api` through the usual release
   procedure: the next startup puts the mapping again. Nothing else depends on
   it; `ui` and `front-api` do not need a restart.

`sources` (GOU-2301) is derived from `datasourceCodes` and written by the
repository on each full write. Existing products get it when the batch
rewrites them, which covers the verticals only: the other products have no
`sources` (so no "datasource" filter hit, empty `sources` column in the open
data export) until a feed or a purge rewrites them.

`sourceAttributions` (GOU-3302) is an object with `"dynamic": false` and no
sub-field: it is kept in `_source` and read back, never searched. It reaches
the existing index by the same additive `PUT _mapping` (no reindexing); until
then a product carrying it would be rejected by the strict root. Only the
reference projection writes it, so no product carries it before that
projection runs. `ProductRepositorySourceAttributionsIT` checks both on a real
Elasticsearch. Its `scope` sub-field (GOU-3859, `SKU` or `FAMILY`) needs no
mapping change for the same reason; a document stored before it reads back
`SKU`.

`attributes.indexed.<KEY>.provenance` (GOU-3941, ADR 0024 "Per-value
provenance") is declared by the dynamic template `disable_indexed_provenance`
(`{"type": "object", "enabled": false}`), not by `properties`: `indexed` is
`"dynamic": "true"` and its keys are not known in advance. It is kept in
`_source` and read back, never searched; one mapping field per attribute key.
No reindexing: a document without it reads back with no provenance, and the
batch writes it when it rewrites a product. The deploy order matters more than
for a field of the strict root: a batch running **before** the `api` restart
is not rejected, `indexed` maps the object dynamically (`path` as `text` +
`keyword`, `date` as `long`...), and that mapping stays until a reindex. So:
restart the `api`, check
`GET products/_mapping?filter_path=*.mappings.properties.attributes.properties.indexed.properties.WEIGHT.properties.provenance`
(an existing key, `"enabled": false` once a product carrying it is written;
`_mapping/field` does not return it, see step 3 of the deploy order)
and `GET products/_mapping?filter_path=**.dynamic_templates` (lists
`disable_indexed_provenance`), then let the batch run; beta first, then
production. `ProductRepositoryValueProvenanceIT` checks the template, the
read-back of an older document and the additive update on a real
Elasticsearch.

These two checks only apply to an index not created by a clean reindex. On one
that is (`products-20261221` on beta), neither lists anything (`{}` or an empty
list) and that is expected: `product-mappings-lean.json` empties `dynamic_templates` and sets
`attributes.indexed` to `"enabled": false`, so no attribute key is mapped and the
provenance only lives in `_source`. Do not hold the batch back for it.

## Vertical indexes (ADR 0026, lot 2a, GOU-4648)

`VerticalIndexManager` (api, `ApplicationRunner`) creates and maintains one
index per vertical listed in `product-index.vertical-indexes` (empty: nothing is
created). Each vertical `v` has a concrete index
`products-v-<v>-<epochMillis>` behind the alias `products-v-<v>` and the
common alias `products-verticals`; 1 shard, 0 replica, `_source` without
`embedding`.

`VerticalIndexMappingFactory` generates the mapping: the global base mapping
with `scores` and `attributes.indexed` declared key by key and
`"dynamic": "false"` (an undeclared key stays in `_source`, no field, no
rejection). Attributes: every key of the vertical matrix, `value` as `keyword`
(`ignore_above: 256`) plus `numericValue` as `double` when numeric (matrix type
when `governed`, else `filteringType`). Scores: `ECOSCORE`, the `asScore`
keys, the composite scores, `DATA_QUALITY`, `BRAND_RELIABILITY` and the
`BRAND_<provider>_SCORING` keys of the matrix, `value` as `double` and
`ranking` as `integer`. On 2026-12-20: tv 271 fields, laptop 247.
`VerticalIndexMappingFactoryTest` checks, for every real vertical, that each
score and indexed attribute field the front-api searches there (filters,
aggregations, sub-sets, nudge tool) is mapped.

The three `application.yml` (`api`, `front-api`, `ui`) list every configured
vertical, enabled or not: beta since GOU-4653, production since GOU-4937.
`BrandCriteriaVerticalsParityTest` (front-api) fails when the three lists differ
or when a vertical of `verticals/*.yml` is missing: a new vertical is added to
the three files in its own PR.

**First start on an environment.** The `api` copies the verticals one after the
other in an `ApplicationRunner`, so after the web server has started:
`publish-jars.sh`, which waits for the 401 of `http://localhost:8081`, does not
wait for the copies. Until the last one, the `api` is not "ready" for Spring:
`/actuator/health` answers `OUT_OF_SERVICE` and Spring Boot Admin does not get
its registration. The mapping of the global index is put before the copies
(`ProductIndexMappingRunner` is the first runner), so a field added by the same
release is not refused meanwhile. Measured on beta on 2026-12-20: 7 to 15 ms per product
(smartphones 284 s for 32,000, laptop 392 s for 56,000), about 17 min for the 10
verticals. Production held 230,000 products with a vertical on 2026-12-24: about
35 min expected, up to 1 h. Until the alias of a vertical exists, the reads
of `front-api` and `ui` are served by the global index (one WARN per read) and
the writes to its index are refused and counted; the second copy catches up the
products changed meanwhile. An `api` stopped during a copy starts that vertical
again at its next start and leaves an unused concrete index, without alias, to
an Ops card.

**Rollback**, before the clean reindex of the global index only
([product-index-reindex.md](product-index-reindex.md)): empty
`product-index.vertical-indexes` for the three modules (in a release, or in
`configs/<env>/<module>/application-active.yml` of open4goods-config, which wins),
then restart `front-api` and `ui`, and the `api` last: the reads leave the
vertical indexes before the `api` stops writing them. They go back to the global
index, which was always written in full. The `api` puts `dynamic: true` back on
the global `scores` and `attributes.indexed`; a key first written while they were
`dynamic: false` is only in `_source` and becomes searchable product by product,
when the batch rewrites it. The vertical indexes stay, unread and no longer
written: before listing the verticals again, delete them (Ops card), else they
are served stale until the next batch. After the clean reindex, the global index
maps neither scores nor attributes: emptying the list breaks the filters and
sorts, switch back to the old global index first.

At every api startup, per listed vertical, the generated mapping is compared
with the live one on `scores` and `attributes.indexed`:

- no alias: index created, filled by the copy, then both aliases added, so a
  search never reads it half filled; second copy of the products changed
  meanwhile (`action CREATED`);
- every live field still generated identically: `PUT _mapping`, which adds the
  new keys (`action MAPPING_UPDATED`, also on a plain restart);
- otherwise (key removed, type changed): new index, copy, atomic switch of both
  aliases, second copy of the products changed meanwhile (`action REBUILT`).
  The previous index is kept for rollback and is never deleted by the api:
  deleting it is an Ops card.

The copy (`GlobalVerticalIndexCopier`, GOU-4651) reads every product of the
vertical from the global index, excluded ones included, and writes it to the
new concrete index by bulks of 200, then refreshes it. The read is the adaptive
one (`ProductRepository.exportGlobalVerticalAdaptive`, GOU-4724): point in
time and `search_after`, 200 complete products per page (about 21 MB for TV,
whose pages of 1,000 were above the 100 MB client buffer); a page still above
the buffer is read again with half the products, a product alone above it is
skipped. The second copy of a rebuild reads only the products whose
`lastChange` is after its start. A refused bulk is
logged at WARN and skipped: the nightly batch rewrites the vertical. A failure
on one vertical is logged at ERROR and the api keeps starting. Log lines:
`Vertical index: <n> products of <v> copied into <index> (all), <n> refused, <n> pages read again smaller, <n> skipped above the response buffer [ids], <n> ms`
and `Vertical index: products-v-<v> -> <index>, action <A>, <n> fields, <n> score keys, <n> ms`.

## Vertical reads (ADR 0026, lot 3, GOU-4651)

The `front-api` reads the same property `product-index.vertical-indexes`; its
value must equal the `api` one. For a listed vertical, the category search
(`SearchService.search`: hits, sorts, filters, aggregations, the admin
`excluded` aggregation) reads `products-v-<v>`. Two cases stay on the global
index: a request holding a `rankingPercentile` filter (until lot 4b, below),
and a vertical index the `api` has not created yet (WARN `Vertical index
products-v-<v> missing, search served by the global index`). Every other read
(product page by id, global search, suggest, statistics, sitemap) is unchanged
until lot 4.

The value and its rollback are in the section above.

### TV trial check on beta

With `ops_readonly` (read on `products*`) on the beta Elasticsearch, after a
TV batch:

```bash
# Counts: the two numbers must be equal (excluded products included)
curl -s -u "$ES_USER" "$ES/products-v-tv/_count" | jq .count
curl -s -u "$ES_USER" "$ES/products/_count" -H 'Content-Type: application/json' \
  -d '{"query":{"term":{"vertical":"tv"}}}' | jq .count

# Latency: the same TV category bodies, alternated on both indexes, 50 rounds,
# request cache off; p50 and p95 of the Elasticsearch "took" (ms) per index
cat > listing.json <<'JSON'
{"size":24,"sort":[{"price.minPrice.price":"asc"},{"id":"asc"}],
 "_source":{"excludes":["embedding"]},
 "query":{"bool":{"filter":[{"term":{"vertical":"tv"}},{"term":{"excluded":false}},
   {"range":{"offersCount":{"gt":0}}}]}},
 "aggs":{"brand":{"terms":{"field":"attributes.referentielAttributes.BRAND","size":50}},
   "price":{"histogram":{"field":"price.minPrice.price","interval":100}},
   "impact":{"histogram":{"field":"scores.ECOSCORE.value","interval":2}}}}
JSON
cat > filtered.json <<'JSON'
{"size":24,"sort":[{"scores.ECOSCORE.value":"desc"},{"id":"asc"}],
 "_source":{"excludes":["embedding"]},
 "query":{"bool":{"filter":[{"term":{"vertical":"tv"}},{"term":{"excluded":false}},
   {"range":{"offersCount":{"gt":0}}},{"range":{"scores.ECOSCORE.value":{"gte":10}}}]}},
 "aggs":{"price":{"histogram":{"field":"price.minPrice.price","interval":100}}}}
JSON
for round in $(seq 50); do for body in listing filtered; do for index in products products-v-tv; do
  took=$(curl -s -u "$ES_USER" "$ES/$index/_search?request_cache=false" \
    -H 'Content-Type: application/json' -d @"$body.json" | jq .took)
  echo "$index $body $took"
done; done; done > took.txt
for index in products products-v-tv; do
  grep "^$index " took.txt | awk '{print $3}' | sort -n | awk -v i="$index" \
    '{v[NR]=$1} END {print i, "n=" NR, "p50=" v[int(NR*0.5+0.5)], "p95=" v[int(NR*0.95+0.5)]}'
done
```

The figures go to the `mesures` document of GOU-4651.

## Vertical reads of the repository (ADR 0026, lot 4a, GOU-4652)

`ProductRepository` routes its vertical reads with the same property; `ui`
(sitemap) reads it too, so the value must be the same in `api`, `front-api` and
`ui`. For a listed vertical these reads go to `products-v-<v>`:

- score counts and ranges of the vertical generation
  (`countMainIndexHavingScore`, `countMainIndexHavingScoreWithFilters`, `countMainIndexHavingScoreThreshold`, `scoresCoverage`,
  `getScoreRange`) and `countMainIndexValidAndRated(vertical, config)`;
- the ImpactScore statistics of a vertical (`impactScoreVerticalStats`, its
  outdated count included) and the brand scores (`BrandScoreService`,
  front-api);
- the sitemap of a vertical (`exportVerticalForSitemap`, `ui`) and the admin
  random products of a vertical.

`exportAllInVerticalsAdaptive` (open data impact pass, laptop coverage,
reference projection) reads `products-v-<v>` for one vertical and
`products-verticals` for several when each one is listed and its index exists;
otherwise the global index. A listed vertical whose index is missing is read
from the global index (WARN `Vertical index products-v-<v> missing, read served
by the global index`). Queries keep their `vertical` filter, so both indexes
give the same result. Counts on root fields (totals, excluded) and the reads by
id stay on the global index.

## Search of the front-api, lot 4b (GOU-4653)

- **Target.** `SearchService.search` reads `products-v-<v>` for a vertical. A
  search without vertical whose filters require a `vertical` term (the
  navigation of several verticals, `CategoriesController` top products) reads
  the index of that vertical, or `products-verticals` for several when each one
  is listed and its index exists, else the global index. The query keeps its
  `vertical` filter.
- **Percentile.** A `rankingPercentile` filter on `scores.<KEY>.ranking` is a
  `range` (`count * from / 100 <= ranking < count * to / 100`); no script any
  more. `count` is `scores.<KEY>.absolute.count` of the best ranked product of
  the vertical (current ImpactScore methodology only for `ECOSCORE`), read once
  per vertical and score and kept one hour, the lifetime of the cached search
  results. A percentile without a single vertical (none, or several) or without
  a ranked product matches nothing.
- **Validation.** `POST /products` and `/products/cards` without `verticalId`,
  and `POST /search`, answer 400 to a filter on `scores.*` or
  `attributes.indexed.*`; the global sorts, filters and aggregations no longer
  list a score (`ProductDtoSortableFields`, `AllowedGlobalFilters`,
  `AllowedGlobalAggregations`, `FilterRequestDto.FilterField`).
