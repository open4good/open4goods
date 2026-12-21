# Clean reindex of the global products index (ADR 0026, lot 6)

This runbook copies the global products index (`products-moustik` behind the
alias `products`) into a new index with the lean mapping, then switches the
alias. It implements
[ADR 0026, section 6](../adr/0026-product-indexes-global-and-per-vertical.md#6-clean-reindex-of-the-global-index-d7).
It runs on beta first, which gives the copy rate, the size ratio and the
effect of `best_compression`; production follows with an Ops card and the
usual production approval.

`<es>` is the Elasticsearch host, `<old>` the concrete index behind `products`
(`products-moustik` until the first reindex), `<new>` the new index, named
with its date (`products-20270115`). Reads use the Ops read-only account
(`/etc/open4goods/ops-es-readonly.curlrc`), writes the index admin account
(`/etc/open4goods/ops-es-index-admin.curlrc`, `manage` on `products*`).

## What the code does (GOU-4655, GOU-4744, GOU-4745)

- `product-index.reindex-target` (api, empty by default) names `<new>`. Set,
  the api at startup creates `<new>` with `product-settings.json`, the codec
  `product-index.reindex-codec` when set, and the lean mapping, then the alias
  `products-next` over it and the index `products-next-replay`, each when
  absent (`GlobalReindexService`).
- `ProductIndexWriter` writes every product to `products` and `products-next`
  in the same bulk (`require_alias`). An update of a product not copied yet
  (`document_missing`) and every delete record the id in
  `products-next-replay`.
- The nightly batch does not run while the property is set (log
  `Batch skipped: clean reindex ...`): its score cleanup writes without the
  writer. The realtime ingestion and the price sweep keep running.
- `POST /batch/product-index/replay` (admin key, 202) replays each recorded
  id, 200 per page: the product read in `products` replaces the copied one in
  `products-next`, or the copied one is deleted when `products` no longer holds
  it. A record is deleted only when unchanged since it was read: an id
  recorded again meanwhile is replayed again. 409: no property, or a replay
  already running.

## Order

| Step | Who | Action |
|---|---|---|
| 1 | Ops | Space check |
| 2 | Ops | Root fields check, after step 3 has created `<new>` |
| 3 | Ops | Property set, api restart, backfills stopped |
| 4 | Ops | `refresh_interval: -1`, copy, follow-up |
| 5 | Ops | Replay |
| 6 | Ops | Checks |
| 7 | Ops | Switch, residual deletes |
| 8 | Ops | Property removed, api restart, batch back |
| 9 | CTO, board | Old index deleted after 7 days, board approval |

Production also needs the production approval of the release train (property
and restarts). The batch is frozen from step 3 to step 8: plan the copy with
the rate measured on beta.

### 1. Space

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/_cat/allocation?v&h=node,disk.used,disk.total,disk.percent'
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/_cat/indices/<old>?v&h=index,docs.count,store.size,pri.store.size'
```

Projected use = `disk.used` + the size of the new index. Beta gives the ratio
new / old (expected below 1: lean mapping, `best_compression`); until then,
count the whole `store.size` of `<old>`. Start only when the projection stays
**under 80 %** of `disk.total` (the low watermark is 85 %: above it, no new
shard is allocated). Production on 2026-12-19: 373 GB used of 894, index
272 GB, so 645 GB (72 %) at worst.

### 2. Root fields

The root of the mapping is `strict`: a root field of `<old>` that the lean
mapping does not know makes the copy fail. After step 3:

```bash
for i in <old> <new>; do
  curl -s -K /etc/open4goods/ops-es-readonly.curlrc "http://<es>:9200/$i/_mapping" \
    | jq -r '.[].mappings.properties | keys[]' | sort > /tmp/root-$i.txt
done
comm -23 /tmp/root-<old>.txt /tmp/root-<new>.txt
```

Expected: nothing. A field listed here is still in documents of `<old>`: add it
to `product-mappings-lean.json` (`enabled: false` for a legacy object) by a Dev
PR, delete `<new>`, `products-next` and `products-next-replay` (nothing is
copied yet), and start again at step 3 with the new release.

This check reads root fields only. A release deployed between step 3 and the
switch that adds a field under an existing object (GOU-4802:
`price.offerFeedKeys` and `price.minPrice.feedKey`) puts it on `<old>` at the
`api` restart, never on `<new>`, which already exists: put it on `<new>` before
that restart, or deploy the release after the switch ("Deploy order for a new
field" in [product-index-mapping.md](product-index-mapping.md)).

### 3. Property and api restart

1. Stop the backfills and check that none runs: they write without the writer.

   ```bash
   curl -s -H "Authorization: $O4G_INTERNAL_API_KEY" https://<api>/batch/backfill
   curl -s -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" https://<api>/batch/backfill/stop
   ```

   No backfill starts until step 8.
2. Set `product-index.reindex-target: <new>`, and
   `product-index.reindex-codec: best_compression` if beta kept it, in the api
   configuration of the environment, outside the batch window (13:00), then
   restart the api.
3. Check the api log:
   `Clean reindex: index <new> created with the lean mapping`, then
   `Clean reindex: product writes go to <new> too`. An ERROR
   `index <new> or alias products-next not created` stops the procedure: remove
   the property and restart.
4. Check Elasticsearch:

   ```bash
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/_alias/products-next
   # Expected: {"<new>":{"aliases":{"products-next":{}}}}
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/products-next-replay/_count
   ```

`<new>` now receives the products written by the ingestion.

### 4. Copy

Stop the refresh of `<new>` during the copy:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X PUT 'http://<es>:9200/<new>/_settings' -d '{"index":{"refresh_interval":"-1"}}'
```

Start the copy, sliced (one slice per shard) and throttled:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST 'http://<es>:9200/_reindex?slices=auto&requests_per_second=<rate>&wait_for_completion=false' \
  -d '{"conflicts":"proceed",
       "source":{"index":"<old>","size":1000},
       "dest":{"index":"<new>","op_type":"create"}}'
# Answer: {"task":"<node>:<id>"}: keep it
```

- `op_type: create` with `conflicts: proceed`: a product already written by
  the double write is newer than the copy and is kept; its conflict is counted
  in `version_conflicts`, not in `failures`.
- `<rate>` is in documents per second, for all the slices. Start low (beta
  gives it), then adjust while the ingestion, the search latency and the
  Elasticsearch load stay normal:

  ```bash
  curl -s -K /etc/open4goods/ops-es-index-admin.curlrc \
    -X POST 'http://<es>:9200/_reindex/<task>/_rethrottle?requests_per_second=<rate>'
  # -1 removes the throttle
  ```

Follow the copy:

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/_tasks/<task>?filter_path=completed,task.status,error,response.failures'
```

`task.status` gives `total`, `created`, `version_conflicts` and the slices.
The copy is done when `completed` is `true`; `error` absent and
`response.failures` empty. A failure (mapping, disk) stops the copy: read it,
fix the cause, and run the same copy again (`op_type: create` skips what is
already there).

Then put the refresh back (value of `product-settings.json`):

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X PUT 'http://<es>:9200/<new>/_settings' -d '{"index":{"refresh_interval":"80s"}}'
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -X POST 'http://<es>:9200/<new>/_refresh'
```

### 5. Replay

The copy brought back the products deleted while it ran, and the former
version of the products updated before it reached them. Replay them:

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
  -H "Authorization: $O4G_INTERNAL_API_KEY" https://<api>/batch/product-index/replay
# Expected: 202
```

The api log ends with `Clean reindex: replay done from products to
products-next: <n> copied again, <n> deleted, <n> recorded again meanwhile`.
An ERROR `replay failed` keeps the remaining ids: fix the cause and call it
again. The ingestion goes on recording the deletes until the switch: the
count of `products-next-replay` is small but rarely 0.

### 6. Checks

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc 'http://<es>:9200/<old>/_count'
curl -s -K /etc/open4goods/ops-es-readonly.curlrc 'http://<es>:9200/<new>/_count'
```

- Counts: the same, give or take the products written in the last minutes
  (refresh 80 s).
- Samples: 20 ids taken at random in `<old>`, plus 5 updated in the last hour
  (`lastChange`), read in both indexes (`GET <index>/_doc/<id>`): same
  `_source`, except a product written between the two reads.
- Fields: `ProductIndexMappingRunner.fieldCount` is the count of the api log;
  by hand, the number of leaf `type` in `GET <new>/_mapping` is a few hundred,
  against ~1,550 in `<old>`.
- A search and a category page of beta answer from `<new>` once the alias
  moves; on beta, check them right after step 7.

Any doubt stops the procedure here: remove the property, restart the api, and
`<old>` stays the index, untouched.

### 7. Switch

Run the replay once more and wait for its log line, then switch at once, in
one atomic request:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST http://<es>:9200/_aliases -d '{"actions":[
    {"remove":{"index":"<old>","alias":"products"}},
    {"add":{"index":"<new>","alias":"products"}},
    {"remove":{"index":"<new>","alias":"products-next"}}]}'
curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/_alias/products
# Expected: {"<new>":{"aliases":{"products":{}}}}
```

The applications read and write `products`: no restart for `ui` and
`front-api`. Until step 8, the api still sends its writes to `products-next`,
now absent: they are refused (`require_alias`, WARN `Index products-next
missing`), the writes to `products` are kept.

Residual deletes: a product deleted between the last replay and the switch is
still in `<new>`. Its id is in `products-next-replay`; delete from `<new>` the
ids that `<old>` no longer holds:

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/products-next-replay/_search?size=10000&_source=false' \
  | jq '{ids: [.hits.hits[]._id]}' > /tmp/replay-ids.json
curl -s -K /etc/open4goods/ops-es-readonly.curlrc -H 'Content-Type: application/json' \
  'http://<es>:9200/<old>/_mget?_source=false' -d @/tmp/replay-ids.json \
  | jq -c '.docs[] | select(.found == false) | {delete: {_index: "<new>", _id: ._id}}' > /tmp/deletes.ndjson
wc -l /tmp/deletes.ndjson
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/x-ndjson' \
  -X POST 'http://<es>:9200/_bulk' --data-binary @/tmp/deletes.ndjson | jq '.errors'
# Expected: false (skip the bulk when the file is empty)
```

### 8. Property removed, batch back

1. Remove `product-index.reindex-target` and `product-index.reindex-codec`
   from the api configuration, restart the api.
2. Check the api log: `Products index mapping: index products, action
   MAPPING_UPDATED` (`ProductIndexMappingRunner` puts the lean mapping on a
   lean index), no `Clean reindex` line.
3. The next batch runs at 13:00; the backfills can start again.
4. Delete `products-next-replay` (temporary, holds ids only).

### 9. Rollback window and old index

`<old>` stays 7 days, untouched (no writes since step 7). Rollback during this
window, one atomic request, then a restart of the api for the mapping:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST http://<es>:9200/_aliases -d '{"actions":[
    {"remove":{"index":"<new>","alias":"products"}},
    {"add":{"index":"<old>","alias":"products"}}]}'
```

The products written to `<new>` since the switch are then missing from `<old>`
until the ingestion and the batch write them again.

Deleting `<old>` is irreversible: it needs a board approval, created by the
CTO after the 7 days, with the checks of step 6 and the space it frees.

## Limits

- A product written by the ingestion between the read of the replay (`mget`
  in `products`) and its write to `products-next`, a few milliseconds, can be
  overwritten there by the version read just before. The next write of this
  product corrects it; the samples of step 6 show such a case.
- The batch does not run between steps 3 and 8: the scores and the vertical
  indexes are those of the last batch until step 8.

## Related

- [Products index alias `products`](product-index-alias.md)
- [Products index mapping at startup](product-index-mapping.md)
- [ADR 0026](../adr/0026-product-indexes-global-and-per-vertical.md)
