# Offer expiry by feed read: read the measure, decide on `on` (GOU-4803)

`api.offer-expiry.by-feed-read` makes an offer expire once every feed of its
merchant was validly read again without it, in one feed pass, instead of after
48 hours. The feeds of a merchant, its group, share a datasource configuration
name: ManoMano has 36 of them and moves its products between them every night
(GOU-4952). It has three modes:

- `off` (default): the 48-hour rule, nothing else runs.
- `dry-run`: the display after a feed pass is unchanged. After each complete pass
  over a group, the api counts the offers of the group that would expire and
  writes nothing.
- `on`: the same sweep removes those offers from the products and recomputes
  their prices.

Reading one feed again between two passes (`POST /feeds/by-key`...) needs at
least `dry-run` (GOU-5438). There, the new price replaces the one of the same
feed, up or down, and the cheaper offers of the other feeds of the merchant stay.
In `off`, the read counts as a new pass: a price rise stays hidden for 12 hours
after the pass, and later than that the other feeds lose their offers.

With `feed.indexation.line-registry: on` (GOU-5708), an offer whose unchanged feed
line is skipped keeps the date of its last write: for it the feed line registry,
not that date, tells whether the pass still gives it. The sweep of a group then
waits for the registry to merge the pass. See
[feed-line-registry.md](feed-line-registry.md).

The rule, the complete pass, the valid read and the settings are described in the
"Expiration des offres par lecture de flux" section of
[api/AGENTS.md](../../api/AGENTS.md). This page covers reading the measure and
deciding when to switch to `on`. It only reads.

## Where the measure is

The api writes one INFO line per group and complete pass, logger `FeedReadSweepService`
(kept at INFO in beta and prod by the `logging.level` keys of the api
`application.yml`, although `org.open4goods` is at WARN there):

```text
Sweep of group <datasourceConfigName> (DRY_RUN, offers before <epoch ms>): 1200 products, 1180 offers (1100 shown),
35 expired (20 shown), 12 moved shown, 0 updated, 0 noop, 0 failed, 3 of 41 previously expired came back in 850 ms
```

The time in this line and `durationMs` leave out the pauses during a batch
(GOU-5871). Each pause has two INFO lines, logger `BatchPause`:

```text
Sweep of group <datasourceConfigName> paused: scheduled full batch in progress
Sweep of group <datasourceConfigName> resumed after a pause of 5315 s
```

`Sweep of the offers by feed read paused` is the pause before a group. The api
checks for a batch before each group, so this line can appear when no group is due.

`GET /feeds/expiry` on the api returns the last sweep of each group and its
incomplete passes, sorted by name. It needs the admin role, like the other
`FeedController` routes. It returns an empty list in `off`. A group never swept
only has `datasourceConfigName` and `incompletePasses`.

The measure survives a restart (GOU-4953): the last sweep of each group and the
products remembered for `cameBack` are written after each sweep to
`offer-expiry-measure.json`, in the folder of the feed read journal
(`<rootFolder>/batch-reports` by default). A missing file starts an empty
measure. So does an unreadable one, renamed
`offer-expiry-measure.json.corrupt-<epoch ms>` with an `ERROR` line
(`JsonStateFile`): the api starts anyway. To start the measure again, stop the
api and move the file away.

| Field | Meaning |
|---|---|
| `datasourceConfigName` | the group: every feed with this datasource configuration name |
| `incompletePasses` | passes that made nothing expire, by cause, among the last 5 passes of the group (see below) |
| `expiredBefore` | start of the complete pass swept, epoch ms; for a group of one feed, start of its valid read |
| `products` | products holding an offer of a feed of the group (`price.offerFeedKeys`) |
| `offers` | offers of the group seen within 48 hours, shown (`price.offers`) or kept apart (`price.feedOffers`) |
| `offersShown` | among them, the offers in `price.offers`, so shown on the site |
| `expired` | among them, offers seen before `expiredBefore`: they would expire (`dry-run`) or did (`on`) |
| `expiredShown` | the expired offers that are in `price.offers`, so shown on the site |
| `movedShown` | shown offers the group still gives, but that a rule judging each feed alone would have made disappear: the product moved to a feed read after its old one |
| `updated`, `noop`, `failed` | `on` only: products written; left as they were because they changed since the sweep read them, or because their newer state still waits in the indexation queue (the next aggregation applies the same rule), or were deleted; updates that failed |
| `durationMs` | duration of the sweep, without its pauses during a batch |
| `previousExpired` | products that the previous sweep left without any fresh offer of the group (at most 10 000 remembered per group) |
| `cameBack` | among them, products to which the new pass gave an offer of the group again |

## How to read it

- `expiredShown / offersShown` is the share of the shown offers of the merchant
  that a complete pass no longer gives. Its expected value is the merchant's
  catalogue turnover between two passes. `expired / offers` adds the offers kept
  apart (`price.feedOffers`), among them the old copy of each moved product.
- `movedShown / offersShown` tells whether a merchant moves its products between
  its feeds: about 0 when it does not, or when it has one feed. A product moved
  to a feed read before its old one is not counted, so it is a lower bound of
  the moves.
- The sweep reads each product from the index, then takes its newer offer
  state still waiting in the indexation queues (up to 5 000 products each): a
  read is settled once its products are handed to these queues, not once they
  are written. A product whose fresh offer is still queued is therefore neither
  counted as expired nor changed; in `on`, a product whose queued state still
  has an expired offer gives a `noop`, because the update carries the queued
  `lastChange`, which the index only gets once the queue writes it.
- A product already written but not yet visible to the search (`refresh_interval`
  of the products index, 80 s) is in neither place. The sweep of a group
  therefore waits `sweep-delay` (5 minutes by default) after the last read of
  its pass was settled (GOU-5311). Before this wait, `expired` could count fresh
  offers: do not compare with the measures of an api without it. In `on`, a
  product written after the refresh that starts the sweep gives a `noop`: the guarded update compares `lastChange` with the real
  document, not with the visible one.
- `cameBack / previousExpired` is the share of the products whose offer would
  have expired, or did, that came back at the next read. It is an upper bound
  of wrong expiries and mixes these causes:
  - a fragment skipped because the product could not be read: `product lookup
    failed, it may exist` (ERROR, `DataFragmentStoreService`);
  - products the indexation queue handed to Elasticsearch but that it
    rejected: `products rejected by Elasticsearch, not written` (ERROR,
    `FullProductIndexationWorker`);
  - an update lost because two aggregations of the same product read the index
    before the first write (`multiGetForAggregation`);
  - a merchant that removed an offer and listed it again.

  A failed aggregation batch (`Error while dequeing DataFragments : up to N
  datafragments lost`, ERROR, `DataFragmentStoreService`) is no longer one of
  them (GOU-4953): the reads it held fragments of are never settled, so their
  pass makes nothing expire and counts as `BATCH_FAILED`.

  The count is per product. A product whose fresh offer of the group is in
  another condition also counts.
- A sweep happens only once a pass is complete: each feed the group had when
  the pass started has a settled, valid read queued by this pass. A read is
  valid only when the journal holds an earlier `OK` read of the same feed to
  judge its volume against. `incompletePasses` counts the others by their first
  cause:

  | Cause | Meaning |
  |---|---|
  | `RESTART` | the api stopped during the pass: queued feeds, running reads and reads waiting to settle are lost. Removed when the pass is resumed (GOU-5539, below) |
  | `READ_FAILED` | a read ended `FAILED` |
  | `BATCH_FAILED` | an aggregation batch holding fragments of a read failed |
  | `SETTLE_TIMEOUT` | the fragments of a read were not aggregated within `settle-timeout` |
  | `VOLUME_DROP` | a read indexed fewer offers than `min-volume-ratio` of the median before it |
  | `NO_REFERENCE` | a read has no earlier `OK` read to be judged against |
  | `NOT_EXHAUSTIVE` | a read, or an `OK` read before it still in the journal, stopped at a round number of lines (a multiple of 10 000, or one less) or from 999 900 to 1 000 000 lines: the network cut the file (GOU-5035). The group keeps the 48-hour rule until the fifth `OK` pass read of the feed after the last cut one, or until five later rereads when the cut one was a reread (GOU-5439) |
  | `NO_URL` | the network gave a feed without URL |
  | `NOT_READ` | a newer pass started while a feed had no settled read of this one |

  An api older than GOU-5035 cannot read `NOT_EXHAUSTIVE`: after a rollback, it
  renames a journal that holds it `.corrupt-<epoch ms>` and starts an empty one.
  The 48-hour rule applies until the passes are complete again.

  The current pass counts only once a cause is known. Passes run in `off` never
  settle: after a switch to `dry-run`, they count as `RESTART` or `NOT_READ`.

  For the detail, look in `GET /feeds/reads` (admin role; a field without value is absent from the
  response): `passes` gives the start, the feeds and the cause
  (`incompleteBy`) of the last passes of the group. The feeds that block the last pass are those without a settled read
  whose `passStartedAt` is this start. A frozen Awin feed left out by
  `max-import-age` (GOU-5190), or excluded by its `Feed ID` (`exclude-feed-ids`,
  GOU-5257), is not among the feeds of the pass, as a feed taken out of the
  configuration. The `importedAt` of a read, when its network gives
  one, is the date the network imported the file: it is only information, no
  expiry rule uses it. For each blocking feed, check these causes:
  - the mode is `off`: no sweep runs, for any feed;
  - it is not read yet: absent from `GET /feeds/reads`, or its last read is the
    one of the night before;
  - it is being read: `lastRead` has no `outcome`;
  - its read ended `OK` but waits for its fragments to be aggregated:
    the read has no `settledAt`. The wait lasts up to `settle-timeout` (6
    hours by default) after the end of the read;
  - every read is settled, the last one less than `sweep-delay` ago (5 minutes
    by default): the sweep comes at the first check (`sweep-interval`, 5 minutes
    by default) after this delay;
  - it was still queued or being read by the previous pass when this one
    started: its read carries the `passStartedAt` of the previous pass, which it
    completes;
  - it was only read by hand (`POST /feeds/by-key`...) or read again between two
    passes (`feed.indexation.reread`, GOU-5439): its read has no
    `passStartedAt` and completes no pass, except for a group of one feed;
  - it is its first `OK` read in the journal: no WARN, `okReads` of the feed
    holds a single read and `okGapMs` is absent. If the journal starts empty,
    nothing is swept the first night: the first results come after the second
    one;
  - it is `<datasourceConfigName> | no URL`: the network gave a feed without
    URL;
  - its read was not settled within `settle-timeout` (`WARN ... deferred to the
    next read`), or the api restarted before it was;
  - a batch of its fragments failed (`WARN ... a batch of its fragments failed`);
  - its volume dropped, or the network cut its file (`NOT_EXHAUSTIVE`)
    (`WARN ... makes no offer expire`);
  - its read failed or was interrupted (`outcome` is `FAILED` or
    `INTERRUPTED`).

  When the pass is complete, the sweep itself may have failed (`ERROR Sweep of
  group ... failed: deferred to its next pass`), or still wait for the sweeps of
  other groups, which run one at a time, or for the end of a batch.

## Deciding on `on`

A group gets a `cameBack` after two sweeps, whether the api restarted in between
or not. `on` therefore needs, per group:

- two nights of complete passes when the journal already holds an earlier `OK`
  read of each of its feeds;
- three nights when it does not: the first read is only the volume reference,
  the second gives the first sweep, the third the first `cameBack`.

The journal is a file, written in every mode (`off` included) and kept across
restarts, with the passes. Once the reference read has ended `OK`, a restart
before the next feed pass starts costs nothing. A restart between the start of a
pass and its last settled read costs the group that night (`RESTART`): a queued
feed is not read, a running read is `INTERRUPTED`, and an `OK` read not settled
yet never is: the wait for its queued fragments is not kept across a restart,
even when the stop had time to aggregate them (GOU-5092). Once the pass is complete, a
restart costs nothing more: a sweep not started, or cut before its end, runs
after it. In `on`, the products such a cut sweep had already written are missing
from the next `cameBack`.

With `feed.indexation.resume-pass.enabled` (GOU-5539: on in beta, off in prod), the
next start of the api resumes the last full pass instead: it reads the feeds the
pass had not finished, with the original start of the pass, and removes `RESTART`
from the groups whose missing feeds are all queued again. Those groups become
complete the same night. The api logs one WARN at startup, `Feed pass resumed:
...` or `Feed pass not resumed: <reason>`. A pass is resumed 3 times at most and
not after 16 hours. To stop a pass for good, set the property to `false`, then
restart the api. Do not compare the `RESTART` counts of beta and prod while the
property differs. Rules and limits: `api/AGENTS.md`.

`previousExpired = 0` means no previous sweep to compare with, or nothing expired
at that sweep, not a safe merchant.

Then, per group, compare `cameBack / previousExpired` with the ERROR lines
listed above over the same window:

- When `cameBack` stays low and does not follow aggregation errors, the
  expiries are real and `on` removes them a full cycle earlier than the 48-hour
  rule.
- When `cameBack` follows aggregation errors, fix them first: in `on`, each lost
  offer disappears until the next read. When `BATCH_FAILED` comes back every
  night, fix the failing batches: the group never expires by feed read.

The sweep has no cap on products per pass. It runs on its own thread
(`feed-read-sweep-1`), one group after the other, and holds no thread of the
shared `TaskScheduler`.

The groups due at the same check go from the fewest `offers` at their last sweep
to the most, then those never swept (GOU-5871).

No sweep reads a new page of products while a batch runs, complete or of one
vertical. A sweep due waits for the end of the batch. A running one finishes the
page it has started, its write included, stops before the next one, then goes on
from there. A feed read, a backup, the open data or the
resource cleanup pauses nothing. An api stopped during a pause records nothing: the
sweep runs again, from its first page, after the restart. The offers are still
counted as of the start of the sweep, so a pause does not change what is expired;
an offer the batch itself removed meanwhile is no longer counted.

In `on`, the api refreshes the products index before the first page of each group
it sweeps, even when it saw no batch (GOU-5892): a short batch can start and end
between two checks (`sweep-interval`, 5 minutes). When this refresh fails, the group
is not swept and the next check takes it again: `WARN Sweep of group ... not started,
index ... not refreshed`. In `dry-run`, only a pause refreshes the index.

Known limits of the order and of the pause:

- A group that becomes due once a large sweep has started waits for its end.
- A sweep cut by a write error (`on` only) records a partial `offers` count: at the
  next pass its group is swept earlier than its size calls for.

Switching modes needs a restart, which loses the reads waiting to settle. A pass
already swept in `dry-run` is not swept again in `on`. Reads
settled before the restart stay settled in the journal file (`dry-run` settles
reads like `on`, `off` never does): from `dry-run` to `on`, the aggregation
applies the last pass completed in `dry-run` at once, product by product,
without a sweep for it; from `off` to `on`, expiry starts with the first pass
completed after the restart.
