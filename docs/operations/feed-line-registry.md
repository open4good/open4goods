# Feed line registry: turn the skipping on and off, reset, read the measures (GOU-5708)

`feed.indexation.line-registry` (api, ADR 0030) has three modes:

- `off` (default): no file, no fingerprint, every line of every feed is read and written.
- `measure`: the registry records the lines and reports what repeats. No offer changes.
- `on`: a line that did not change since its offer was written is skipped. Its offer carries an `expiresAt`, 8 days
  after its last write, and stays as long as the registry holds its GTIN. When the registry lets the GTIN go, the
  offer loses its `expiresAt` and follows the rules of every offer again.

The rules are in the "Registre des lignes de flux" section of [api/AGENTS.md](../../api/AGENTS.md) and in
[ADR 0030](../adr/0030-feed-line-registry.md). This page covers the gestures.

## When an offer goes, in `on`

| What happened | The offer goes |
|---|---|
| Its GTIN is absent from a pass proven complete and valid, with `api.offer-expiry.by-feed-read: on` | at the merge of that pass, a few minutes after its last write |
| Its feed is cut by the network, falls in volume, fails, or the pass was resumed after a restart | 48 h after its line was last seen |
| Its group is no longer read at all | 48 h after its line was last seen |
| Its line changed and left it on the product (out of stock with a new URL, other condition, other language, price gone on the same URL with no out of stock said) | 2 days after the read of the changed line |
| A second line of its product, of another condition, appears while its own line is still skipped | it stays and is shown; the next pass writes both again |
| A second line of its product, of the same condition, appears while its own line is still skipped | it stays in the document but the product shows the new line alone, even dearer, until the next pass, which writes both again (known, ADR 0030 "Left open after lot 3b") |
| `by-feed-read` is `off` or `dry-run` | 48 h after its line was last seen, never at once |
| The registry of its group was lost or reset | with the first complete pass that follows, if `by-feed-read` is `on`; else at its `expiresAt` |
| The registry was lost and no pass of its group is ever proven (feed always cut) | at its `expiresAt`, 8 days at most |
| The api was stopped right after a merge and resumes the pass, or the group was reset during a pass | nothing goes at once: the run did not read every file of the pass |

A product of one of our categories, a GTIN with several lines at its merchant and one GTIN in seven each day are never
skipped: their offers are written at each pass, as in `off`.

## Turn on

1. Check that `api.offer-expiry.by-feed-read` is `on` in the environment (`GET /feeds/expiry` lists sweeps in mode
   `ON`). Without it nothing is removed at once, and a lost registry leaves its absent offers up to 8 days.
2. Check that `api.price-expiry-sweep.enabled` is `true`: it removes the offers that reach their `expiresAt`.
3. Set `feed.indexation.line-registry: on` in the configuration of the environment, then restart the api.
4. The first pass sends every line: `on` does not read the files of `measure`. Lines are skipped from the second pass.

## During a batch

While a batch runs, complete or of one vertical, the offers of the GTINs the registry no longer holds are neither read
nor written (GOU-5871). The batch computes prices again without always moving `lastChange`: a product read before it
would overwrite them. The runs are still merged, and their `*.absent` files wait. Each pause has two INFO lines,
logger `FeedLineAbsentOffers`:

```text
Offers of the GTINs the feed line registry no longer holds paused: scheduled full batch in progress
Offers of the GTINs the feed line registry no longer holds resumed after a pause of 5315 s
```

- The first check after the batch, one minute later at most, refreshes the products index, then goes on.
- An offer whose GTIN was let go during a batch keeps its `expiresAt` for the time of the batch. Where
  `api.offer-expiry.by-feed-read` is `on` and a complete pass let the GTIN go, the aggregation does not wait for it:
  it asks the registry, which no longer holds the GTIN.
- A batch that starts during a check stops it before its next page of 500 products: the page read is written.
- The 24 h after which a product is given up leave out the time skipped for a batch. The pauses are kept in memory: a
  restart forgets those before it.
- Outside the batches, 20,000 products a minute are handled, 1.2 million an hour. By default the pass of the night
  starts at 23:13 and the batch at 13:00; beta has a second batch at 20:00, from Sunday to Thursday. A merge made
  while a batch runs waits for its end. If the lines `resumed` are followed by files that never empty before the next
  `paused`, the batches leave too little time: `*.absent` files pile up in the `feed-line-registry` folder.

## Turn off

1. Set `feed.indexation.line-registry: off` (or `measure`), then restart the api. At startup it deletes the states of
   `on` and the GTINs still waiting (`*.absent`).
2. From then on the 2 days apply to every offer, whatever its `expiresAt`. An offer skipped for more than 2 days leaves:
   the best offer of a product within a few passes of the expired price sweep (20,000 products every 30 minutes), the
   others at the next aggregation of their product.
3. Where `api.offer-expiry.by-feed-read` is `on`, the date of an offer decides again too: an offer the last complete
   pass skipped, even once, is older than that pass. It leaves at the next aggregation of its product, although still on
   sale.
4. Start a full pass right after the restart (`POST /feeds`), without waiting for the nightly one where `by-feed-read`
   is `on`: it writes every offer still in the feeds again. Until it ends, products show fewer offers than the feeds
   hold.

Going back to `on` later starts from nothing: every line is sent once.

## Reset

- One group: `DELETE /feeds/line-registry/{datasourceConfigName}` (admin). Its state, its runs and its sample are
  deleted; its next pass sends every line. The GTINs already handed over (`*.absent`) are kept and still handled.
- A datasource purged by `DatasourcePurgeService` resets its groups.
- Everything: stop the api, delete the `feed-line-registry` folder of the work folder, start it again.

After a reset in `on`, the offers the feed no longer gives are removed by the first complete pass that follows.

## Read the measures

`GET /feeds/line-registry` (admin) gives the last 5 runs of each group, newest first. Without the admin key, run the
`Reference datasets snapshot` workflow with `route=feeds/line-registry`
([reference-datasets-snapshot.md](reference-datasets-snapshot.md)).

| Field | Reading |
|---|---|
| `kind` | `PASS_COMPLETE`: what the pass did not see was removed. `PASS_INCOMPLETE`: kept 48 h. `OFF_PASS`: a read by hand, nothing removed. `NO_READ`: a group merged by the clock, without any read; only the last one of a group is kept |
| `lines`, `identical` | lines recorded, and those already known |
| `skipped` | `on` only: lines not sent to the aggregation. The gain of the pass is `skipped / lines` |
| `identicalSent` | `on` only: lines known and sent all the same (write not confirmed yet, weekly reread, GTIN of several lines, category). Close to `identical` for several passes means the confirmations do not work: nothing is gained |
| `removed`, `keptAbsent` | entries removed, and entries not seen but kept for 48 h |
| `unfollowed` | `on` only: GTINs left without any entry, whose offers lose their `expiresAt` |
| `startedFrom` | `state`, or why the run started from nothing (`missing`, `checksum`, `version 1`...) |

Signs to look at:

- `kind` is `PASS_INCOMPLETE` for every pass of a group: nothing is removed at once there. `GET /feeds/expiry` gives the
  cause (`incompletePasses`). A group read while a former run was not merged is reported incomplete once.
- `unfollowed` close to `entries` of the previous run: the group lost its catalogue, or was not read for 48 h. Check the
  feed before its offers come back.
- `WARN` or `ERROR` lines of `FeedLineRegistryService` and `FeedLineAbsentOffers` in the api log: a state not read and
  started from nothing, a merge that failed (the state is deleted, every line is sent again), products that could not
  be written within 24 h, batches left out (their offers end with their `expiresAt`).
