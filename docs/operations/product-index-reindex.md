# Clean reindex of the global products index (ADR 0026, lot 6)

This runbook copies the global products index (`products-moustik` behind the
alias `products`) into a new index with the lean mapping, then switches the
alias. It implements
[ADR 0026, section 6](../adr/0026-product-indexes-global-and-per-vertical.md#6-clean-reindex-of-the-global-index-d7).
Beta ran it on 2026-12-21 (GOU-4781), which gave the figures below; production
follows with an Ops card and the usual production approval.

`<es>` is the Elasticsearch host, `<old>` the concrete index behind `products`
(`products-moustik` until the first reindex), `<new>` the new index, named
with its date (`products-20270115`). Reads use the Ops read-only account
(`/etc/open4goods/ops-es-readonly.curlrc`), writes the index admin account
(`/etc/open4goods/ops-es-index-admin.curlrc`, `manage` on `products*`). Neither
does everything: the index admin account has no cluster privilege
(`_cat/allocation`, `_tasks`, `_rethrottle`, `_cancel`: 403), the read-only one
has no `monitor` on the indexes (`_stats`: 403). `_cat/indices/<index>` is
refused to both.

## Beta figures and production projection

| | Beta, measured 2026-12-21 | Production, projected |
|---|---|---|
| Products | 81.1 million | 134.7 million |
| `<old>`, primaries | 154.8 GiB | 273.9 GiB |
| `<new>`, `best_compression` | 71.5 GiB (ratio 0.461) | 119 to 126 GiB |
| Copy at `requests_per_second=6000` | 5,177 docs/s, 4 h 21 min | 7.2 h |
| Batch frozen, step 3 to step 8 | 5 h 35 min | 8 to 8.5 h |
| Elasticsearch disk after the copy | 65 % | about 56 % (502 of 893.8 GiB), without the margins of step 1 |

- `best_compression` makes the index 39 % smaller than the default codec: keep
  it.
- Production window: step 3 after the end of a batch (`End of batch in ... s`),
  step 8 before 13:00 the next day: at most one batch is skipped.
- The replay had no id to process on beta (no delete, no update of a product
  not copied yet). Production will be its first real run: read its log line and
  its counts at steps 5 and 7.

## Before starting

All of these, on the environment to reindex:

1. The vertical indexes are active and read. The lean index does not index the
   scores nor the indexed attributes: without them, the filters and sorts of the
   category pages break at the switch. The `products-v-<id>` of every configured vertical exist
   (11 with `monitor`, GOU-5623):

   ```bash
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc 'http://<es>:9200/_alias/products-v-*' \
     | jq -r '.[].aliases | keys[] | select(startswith("products-v-"))' | sort -u
   # Expected: one line per configured vertical, 10 on 2026-12-23
   ```

   and `product-index.vertical-indexes` lists every configured vertical, with the
   same value in `api` (written), `front-api` and `ui` (read).
2. The release in service contains GOU-4852 (`8d70365e7`) and GOU-4860
   (`b17260bcd`): before them, a bulk above 100 MB lost its whole batch of
   products. `git merge-base --is-ancestor <sha> <tag>` answers 0 for both.
3. The disk guard of step 4 prints a number.

## What the code does (GOU-4655, GOU-4744, GOU-4745)

- `product-index.reindex-target` (api, empty by default) names `<new>`. Set,
  the api at startup creates `<new>` with `product-settings.json`, the codec
  `product-index.reindex-codec` when set, and the lean mapping, then the alias
  `products-next` over it and the index `products-next-replay`, each when
  absent (`GlobalReindexService`). A lean `<new>` that exists already gets the
  lean mapping again (`PUT _mapping`, GOU-4802): a field added by a release
  since reaches it at the same restart as `<old>`. This runs before the web
  server and the scheduled tasks start, so before any double write.
- While a configured vertical is missing from `product-index.vertical-indexes`,
  the api logs `Clean reindex refused: verticals [...] ...` at ERROR, creates
  and changes nothing, and starts normally (GOU-4938). The writes to
  `products-next` are then refused, those to `products` kept.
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
and restarts). The batch is frozen from step 3 to step 8 (8 to 8.5 h projected
in production).

### 1. Space

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/_cat/allocation?v&h=node,disk.used,disk.total,disk.percent'
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc \
  'http://<es>:9200/<old>/_stats/store,docs?filter_path=_all.primaries'
```

Projected use = `disk.used` + `<new>` + the margins below. `<new>` = the store
size of `<old>` x 0.461, the ratio measured on beta. Start only when the
projection stays **under 80 %** of `disk.total` (the low watermark is 85 %:
above it, no new shard is allocated).

Two margins that a reading at one moment does not show:

- **Products backup**, when it is on the same disk (beta: `/diskb`): its
  temporary folder grows to about 48 GiB on beta before it replaces the former
  backup.
- **Segments held by a scroll**: an open scroll keeps the segments already
  merged by the ingestion. On beta, `<old>` went from 293.7 GB to 166.3 GB when
  the restart of step 3 closed the scroll of the products backup. The copy is a
  scroll too and does the same as long as it runs: keep several tens of GiB
  free, and read the size of `<old>` just after a restart or without a backup
  running.

Production on 2026-12-21: 375.6 GiB used of 893.8, `<old>` 273.9 GiB, so 502 GiB
(56 %) before these margins.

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

#### Fields added during the reindex

This check runs once, after step 3. A release deployed later, before the
switch, that adds a field to `product-mappings.json`, at the root or under an
existing object (GOU-4802: `price.offerFeedKeys` and `price.minPrice.feedKey`),
needs the field on `<new>` too: until then every double write carrying it is
refused there, and the copy stops on the first document of `<old>` holding it.
The `api` restart of that release puts it on both: on `<old>` by
`ProductIndexMappingRunner`, on `<new>` by `GlobalReindexService`, first.
Check after the restart:

- the api log has `Clean reindex: lean mapping put on the existing index
  <new>`;
- `GET <new>/_mapping?filter_path=*.mappings.properties.<field>` lists the
  field (read-only account), with `.properties.` between the levels of a nested
  one (`price.properties.offerFeedKeys`); `{}` means it is missing. Not
  `_mapping/field/<field>`: it leaves out objects without properties, such as
  `price.feedOffers`.

Two cases need Ops:

- WARN `index <new> exists but is not lean`: `<new>` was not created by the
  api. Put the new properties on it by hand (`PUT <new>/_mapping` with them,
  index admin account) before restarting the api with the release.
- ERROR `lean mapping not put on the existing index <new>`: the alias
  `products-next` is put anyway and the double writes carrying the field are
  refused. Read the cause in the ERROR, fix it, then restart the api or put the
  properties by hand, and recover the refused writes as below.

Recovering refused double writes: a write refused by `<new>` for another
reason than a product not copied yet is not recorded in `products-next-replay`.
Its id is only in the ERROR line `... vertical or new global index items
refused by Elasticsearch, global writes kept: {products-next/<id>=...}` of the
api log. Once `<new>` maps the field, record these ids for the replay of
step 5, which copies them again from `products`:

```bash
zgrep -h 'items refused by Elasticsearch' <api log files> \
  | grep -o 'products-next/[0-9]*' | cut -d/ -f2 | sort -u > /tmp/refused-ids.txt
wc -l /tmp/refused-ids.txt
awk -v at="$(date +%s%3N)" '{print "{\"index\":{\"_index\":\"products-next-replay\",\"_id\":\"" $1 "\"}}";
  print "{\"at\":" at "}"}' /tmp/refused-ids.txt > /tmp/replay-records.ndjson
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/x-ndjson' \
  -X POST 'http://<es>:9200/_bulk' --data-binary @/tmp/replay-records.ndjson | jq '.errors'
# Expected: false (skip the bulk when the file is empty)
```

If the copy stopped on such a document (step 4, `response.failures`), run the
same copy again first. A refused write is never lost from `products`: the
global write of the same bulk is kept.

### 3. Property and api restart

1. Stop the backfills and check that none runs: they write without the writer.

   ```bash
   curl -s -H "Authorization: $O4G_INTERNAL_API_KEY" https://<api>/batch/backfill
   curl -s -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" https://<api>/batch/backfill/stop
   ```

   No backfill starts until step 8.
2. Know what the restart interrupts, and choose the moment: the feed import in
   progress stops and the queued feeds wait for the next cycle (46 on beta); a
   products backup in progress is lost by a manual restart (a deployment waits
   for its end, GOU-5700). The backup check runs again 15 minutes
   after the startup, then every hour, and starts a new one when the last
   complete backup is too old: it then runs during the copy (margins of step 1).
   Check the date of the last complete backup before restarting.
3. Set `product-index.reindex-target: <new>`, and
   `product-index.reindex-codec: best_compression` if beta kept it, in the api
   configuration of the environment, after the end of a batch
   (`End of batch in ... s`), then restart the api.
4. Check the api log:
   `Clean reindex: index <new> created with the lean mapping` (at a later
   restart: `lean mapping put on the existing index <new>`), then
   `Clean reindex: product writes go to <new> too`. An ERROR
   `index <new> or alias products-next not created` stops the procedure: remove
   the property and restart. An ERROR `Clean reindex refused: verticals [...]`
   names the verticals missing from `product-index.vertical-indexes`: remove the
   property and restart (the batch stays frozen while it is set), and start again
   once "Before starting" is met. If `<new>` exists already (a release added a
   vertical during the reindex), its double writes go on but its mapping is not
   updated: do not switch, add the vertical to the list and restart the api. An
   ERROR `lean mapping not put`: see "Fields added during the reindex" in step 2.
5. Check Elasticsearch:

   ```bash
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/_alias/products-next
   # Expected: {"<new>":{"aliases":{"products-next":{}}}}
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/products-next-replay/_count
   ```

`<new>` now receives the products written by the ingestion.

### 4. Copy

First start the disk guard, in a terminal kept open. `_cat/allocation` is
refused to the index admin account: the guard of beta used it, read an empty
value each time and would never have fired. Read with the read-only account,
and **test it before the copy**:

```bash
disk_percent() {
  curl -s -m 20 -K /etc/open4goods/ops-es-readonly.curlrc \
    'http://<es>:9200/_cat/allocation?h=disk.percent' | grep -Eo '^ *[0-9]+ *$' | sort -n | tail -n 1
}
disk_percent   # Expected: a number. Nothing: do not start the copy
while true; do
  p=$(disk_percent)
  if [ -z "$p" ]; then echo "$(date -Is) DISK NOT READ: check the guard"
  elif [ "$p" -ge 80 ]; then
    echo "$(date -Is) disk $p %: copy stopped"
    curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
      -X PUT 'http://<es>:9200/<new>/_settings' -d '{"index.blocks.write":true}'
    break
  else echo "$(date -Is) disk $p %"; fi
  sleep 300
done
```

At 80 %, the guard blocks the writes of `<new>`, which stops the copy: finish
with "Stopping the copy" below.

Stop the refresh of `<new>` during the copy:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X PUT 'http://<es>:9200/<new>/_settings' -d '{"index":{"refresh_interval":"-1"}}'
```

Start the copy, sliced (one slice per shard) and throttled:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST 'http://<es>:9200/_reindex?slices=auto&requests_per_second=6000&wait_for_completion=false' \
  -d '{"conflicts":"proceed",
       "source":{"index":"<old>","size":1000},
       "dest":{"index":"<new>","op_type":"create"}}'
# Answer: {"task":"<node>:<id>"}: keep it
```

- `op_type: create` with `conflicts: proceed`: a product already written by
  the double write is newer than the copy and is kept; its conflict is counted
  in `version_conflicts`, not in `failures`.
- `requests_per_second` is in documents per second, for all the slices. **It is
  fixed at the launch**: `_rethrottle` needs `manage` on the cluster, which the
  index admin account does not have (403). 6000 gave 5,177 docs/s on beta
  without slowing the search (page 0.50 to 0.60 s, as before the copy); without
  throttle (`-1`), the pages took about 1.6 times longer. The role is not
  widened for this (GOU-4938): to go back on it, add the privilege in
  `scripts/deploy/infra-secrets-remote.sh`.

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

#### Stopping the copy

`_cancel` is refused too (403). **Deleting `<new>` alone does not stop the
copy**: the task creates it again at its next batch, with a dynamic mapping, and
goes on to the end (checked on Elasticsearch 9.5.1 with the rights of the two
accounts). Block its writes first, in this order:

1. Remove `product-index.reindex-target` and `product-index.reindex-codec` from
   the api configuration, **without restarting**: a restart from now on does not
   create `<new>` again.
2. Block the writes of `<new>`. The copy stops at its next batch:

   ```bash
   curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
     -X PUT 'http://<es>:9200/<new>/_settings' -d '{"index.blocks.write":true}'
   ```

3. Wait until the task answers `completed: true` (command above), with
   `index write (api)` in `response.failures`.
4. Check that `products` is on `<old>`, then delete the incomplete `<new>`; its
   alias `products-next` goes with it, and the space is freed:

   ```bash
   curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/_alias/products
   # Expected: {"<old>":{"aliases":{"products":{}}}}
   curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -X DELETE 'http://<es>:9200/<new>'
   ```

5. Restart the api: the double write stops and the batch is back. Check that
   `<new>` is still absent (`GET <new>` answers 404), then delete
   `products-next-replay`.

Between steps 2 and 5, the double writes are refused and logged; the writes to
`products` are kept. The reindex starts again from step 1.

#### End of the copy

Put the refresh back (value of `product-settings.json`):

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
  (`lastChange`), read in both indexes with
  `GET <index>/_doc/<id>?_source_exclude_vectors=false`: same `_source`, except
  a product written between the two reads. Without this parameter, `<old>` hides
  `embedding` and `<new>` shows it: a false difference.
- Fields: `ProductIndexMappingRunner.fieldCount` is the count of the api log;
  by hand, the number of leaf `type` in `GET <new>/_mapping` is a few hundred,
  against ~1,550 in `<old>`.
- A search and a category page of beta answer from `<new>` once the alias
  moves; on beta, check them right after step 7.
- Prod only: an agent (CTO, Dev or QA) checks that `list_indices` with
  `target: prod` lists `products`; otherwise the agents read a frozen copy from
  step 7 on.

Any doubt stops the procedure here: remove the property, restart the api, and
`<old>` stays the index, untouched.

### 7. Switch

Run the replay once more and wait for its log line, then read what remains
recorded:

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/products-next-replay/_search?size=0&track_total_hits=true' | jq '.hits.total.value'
```

Above 10,000, run the replay again: the residual deletes below read 10,000 ids at
most, and the replay is no longer possible after the switch. Otherwise switch at
once, in one atomic request, and note the time:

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
`front-api`. The agents read the alias `products` through their connector
("Elasticsearch lecture"), never `<old>` by name: `<old>` gets no write after
the switch (see [elasticsearch-read-access.md](elasticsearch-read-access.md)).

Until step 8, the api still sends its writes to `products-next`,
now absent: they are refused (`require_alias`, WARN `Index products-next
missing`), the writes to `products` are kept.

Do not restart the api between steps 7 and 8 with the property still set: the
startup puts `products-next` back on `<new>`, which `products` now points to
as well, and every write goes twice to the same index. On beta, any backend
merge on `main` deploys and restarts the api, and merges are not held for a
reindex: run step 8 right after step 7. If it happens (crash, deployment),
remove that alias at once, then do step 8:

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST http://<es>:9200/_aliases -d '{"actions":[
    {"remove":{"index":"<new>","alias":"products-next"}}]}'
```

Residual deletes: a product deleted between the last replay and the switch is
still in `<new>`. Its id is in `products-next-replay`; delete from `<new>` the
ids that `<old>` no longer holds. Read `hits.total` first, again: above 10,000,
the search below would leave ids out without saying so. In that case, raise the
limit on this temporary index
(`PUT products-next-replay/_settings {"index":{"max_result_window":100000}}`,
index admin account) and the `size` with it.

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc \
  'http://<es>:9200/products-next-replay/_search?size=0&track_total_hits=true' | jq '.hits.total.value'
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

A product deleted before the switch and created again after it is absent from
`<old>` but alive in `<new>`: this bulk deletes it by mistake. Keep
`/tmp/deletes.ndjson`; the ingestion must write these products again. After the
next full cycle of the feeds, check that the ids still on sale are back in
`products`, and have the feed of a missing one read again.

### 8. Property removed, batch back

1. Remove `product-index.reindex-target` and `product-index.reindex-codec`
   from the api configuration, restart the api.
2. Check the api log: `Products index mapping: index products, action
   MAPPING_UPDATED` (`ProductIndexMappingRunner` puts the lean mapping on a
   lean index), no `Clean reindex` line.
3. The next batch runs at 13:00; the backfills can start again. At its end,
   check in the api log that each vertical has `rejected=0`, **and** search
   `Error while dequeing`: a bulk lost as a whole is only there (3 on beta during
   the first batch, before GOU-4852 and GOU-4860).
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
