---
title: "ADR 0030: Feed line registry, in measure first"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0030: Feed line registry, in measure first

## Context

Each feed pass reads every line of every feed again and writes the offers it finds, even when nothing changed since the
previous pass. Plan GOU-5542 (owner decision of 2026-12-29, GOU-5531) wants the api to skip the lines it already knows,
and to remove an offer only when its line is gone. Before a line is skipped, we measure how many lines repeat and what
changes in the others. Lot 1 (GOU-5704) builds the registry and the measures only. Lot 3a (GOU-5707) skips the lines and
confirms the Elasticsearch writes, off everywhere; removing the absent offers is lot 3b.

## Decision

1. **One registry per group.** A group is one `datasourceConfigName`: networks give several datasources and several
   files under one configuration, a product can move from one file of the group to another. The registry lives in the
   `api` (`FeedLineRegistryService`), one file per group under `feed-line-registry` of the work folder, outside the
   Java heap. `feedservice` only knows the interface `FeedLineRegistry`, told by the worker of each line it reads.
2. **Key and entry.** The key is the normalised GTIN (`BarcodeValidationService`). An entry is a GTIN, the 64 bit
   fingerprint of one of its lines and the date the line was last seen. A GTIN with two different lines has two
   entries. A refused line, or a line without a valid GTIN, has no entry.
3. **Fingerprint.** `FeedLineFingerprint` hashes the raw line as read, before `parseCsvLine`: every column name and
   value, then a seed made of the feed configuration (sorted JSON, without dates, keys, crons nor URLs), the reader
   version (`READ_VERSION`) and `stockProvesNothing`. A change of header, configuration or reader therefore changes
   every line. Each column also has its own hash, kept for a sample of 1,000 GTINs to tell which columns change.
4. **Runs and removal.** A run is the reads of a group by one pass, or one read outside a pass. It is committed when the
   read journal says the pass ended (`FeedReadJournalService.passEnded`), else at the end of the read outside a pass.
   - Complete and valid pass (the read journal gives it no cause of incompleteness): the entries it did not see are
     removed.
   - Incomplete pass (a read failed, or the api stopped and the pass was resumed): an entry not seen is kept until
     48 h after it was last seen.
   - Read outside a pass: removes nothing.
   - Two files of a group read at the same time write to the same run; the commit takes the group lock once.
5. **Files.** Fixed records of 24 bytes sorted by GTIN then fingerprint, a header with a version and a CRC32C. A run
   writes its lines to an observation file, sorted in chunks of 262,144 records and merged with the state at the
   commit; the new state is written to a temporary file then moved in place. A file missing, unreadable, truncated or
   of another version starts the group from nothing: every line is then new, so lot 3 writes everything again. A run
   cut by a stop is committed as incomplete by the next pass. The heap does not grow with the number of lines.
6. **Reset.** `DatasourcePurgeService` resets the groups of the datasource it purges; `DELETE
   /feeds/line-registry/{datasourceConfigName}` resets one group. `datasourceCodes` of ADR 0021 is not reused.
7. **Setting.** `feed.indexation.line-registry`: `off` (default, no file, no fingerprint), `measure` (fingerprints and
   measures, offers unchanged), `on` (decision 9). Until lot 3b, `on` stops the api at startup with a clear message: a
   skipped offer lives 8 days, so one withdrawn by its merchant would stay as long. `measure` is set on beta only; production needs its own card.
8. **Measures.** At each commit, per group: identical, changed, new, absent, removed and kept lines, lines refused or
   without GTIN, share of lines in one of our categories, columns that change most (sample), GTINs with several lines
   in the group and GTINs shared with another group of the datasource, files not imported again by the network, time
   spent and state size. They are served by `GET /feeds/line-registry` (admin key; last 5 runs per group, newest
   first, kept across restarts). `FeedLineRegistryService` also logs them at `INFO`, but beta and production set
   `org.open4goods` to `warn` (GOU-1815): they are not in `nohup-api.log`. To read them without the admin key, run
   the `📸 Reference datasets snapshot` workflow with `route=feeds/line-registry` (GOU-5715,
   `docs/operations/reference-datasets-snapshot.md`).
   - **Volatile changes (GOU-5714).** To tell whether a line changed for its price alone, `feedservice` gives each
     column a kind when it fingerprints the line (`FeedLineColumns`): price, stock, URL (product or affiliated link),
     date (update, import), image or other, from the columns the CSV configuration of the feed, or the default columns
     of the parsing, read for these fields. An image column holding an `images2.productserve.com` address keeps a
     second hash without its `feedId` (GOU-5710: Awin changes it, the image stays the same). The fingerprint does not
     change. In the same sample, for each changed line of a GTIN with one line: `volatileOnly` when only price, stock,
     URL or date columns differ (the `feedId` of an image aside), `awinImageFeedIdOnly` when only that `feedId`
     differs. Over all lines, the merge counts `singleLineChanged` and `multiLineChangedLines` (changed or new lines
     of a known GTIN with several lines; never sampled, so never counted twice). Each count is also given for the
     products in one of our categories. The report gives the estimated share
     `(multiLineChangedLines + volatileOnly / sampledChanged × singleLineChanged) / (multiLineChangedLines +
     singleLineChanged)`, in a category and out of it; it counts the multi-line lines as volatile, an upper bound for
     them. It decides whether lot 3 stops computing a product again for a price alone (threshold 30 %, backlog 1.1.1).
9. **Skipping (`on`, GOU-5707).** Right after its fingerprint, before `parseCsvLine`, the worker asks the registry
   whether the line can be skipped. A skipped line is recorded as seen, gives no fragment, and counts as an offer indexed,
   in the stock values and in the activity of the datasource. Whatever is in doubt is sent.
   - **Confirmed write.** An entry can be skipped only once Elasticsearch wrote its product **with the offer of that
     line**. A product shows one offer per merchant and condition, the cheapest of those seen within 12 h
     (`PriceAggregationService.currentOffer`): a line can be aggregated without being shown, as a price raised between two
     reads of the same day. The fragment carries a callback. Once the last fragment of its batch is aggregated,
     `DataFragmentStoreService` keeps it only if the product shows this very offer (`showsFragment`: merchant, condition,
     feed, URL, price, date); for a line without an offer, only if the product shows none of its merchant in its condition.
     It goes with the write of the product, full or partial; the indexation queue calls it for an element written, never
     for one refused by Elasticsearch (alone in its bulk or not), lost with its batch or dropped by a stop. The run is merged once these writes have ended (positions of the queues, checked every
     minute), not at the end of its last read. An observed line without confirmation is sent again.
   - **Never skipped**: the products of our categories (list read at the start of each file; unknown list: nothing is
     skipped), the GTINs with several lines at the merchant, all groups of one `datasourceName` together
     (`FeedLineSkipIndex.severalLines`), and the GTINs whose day it is: one seventh per UTC day, from the hash of the GTIN
     and the day of the start of the pass. A day without a pass is caught up by the next one, from the day of the last
     confirmed write.
   - **Several lines, at the merge.** The same `severalLines` leaves the lines of such a GTIN without a confirmed write:
     when the others go, the line left is sent once more, and its offer takes the place of theirs, before it can be
     skipped. The entries counted are those of the new state.
   - **Former lines.** The index can no longer hold a line replaced by another: in `on`, the only line of a GTIN replaces
     its only entry in every kind of run. After a run cut by a stop, or whose lines could not all be recorded, the
     entries it did not see are sent again. A run skips nothing when it goes on after a stop, or while another run of its
     group is not merged. When two runs overlap and see two lines, neither write is trusted.
   - **`expiresAt`** = date of the read + 8 days (7, plus one of margin), only for the offers out of our categories.
   - **Files.** The third field of a record also holds the day of the confirmed write and whether the line carries an
     offer (`FeedLineStamp`), in version 2 of the format. `measure` and `on` never read the files of each other; those
     of `on` are deleted when the api starts in another mode, since the offers then change without the registry. A failed
     merge deletes the state: everything is sent again. The lines to skip are found by fingerprint in a temporary hash
     table, mapped outside the heap (16 bytes per slot, 1.5 to 3 slots per entry), built when a run starts. Above about
     44.7 M lines the table does not fit: the run skips nothing and says so in a `WARN`.
   - **Columns left out of the fingerprint**: `FeedLineFingerprint.IGNORED_COLUMNS`, empty until the measure proves a
     noise.

## Lot 3b must add

- The removal of the offers absent from a complete pass, or not seen for 48 h, from the last seen date of the entries.
  An entry whose offer is removed must go too, or a line that comes back would be skipped without an offer.
- `OfferExpiryByFeedRead.isExpired`: in `on`, a skipped offer is older than the pass. For a group followed here, the
  registry tells what is absent. `FeedReadSweepService` applies the same rule.
- Lost registry: after a state is lost, the offers older than the start of the first complete pass are removed.
- `honour-expires-at` of the price expiry sweep, `false` today, must be `true` with `on`: otherwise
  `PriceExpirySweepService` removes every skipped offer 2 days after its last read, whatever its `expiresAt`. Back to
  `off`, it must be `false` again, or offers withdrawn since stay up to 8 days. The two settings must not be able to
  disagree.
- **A complete pass is not proven complete.** `endedAs` reads the cause of incompleteness when the writes of the run have
  ended. `VOLUME_DROP`, `NO_REFERENCE` and `NOT_EXHAUSTIVE` are set later, by the 5-minute sweep (`FeedReadSweepService`),
  and never with `by-feed-read` at `off`, where that sweep does not run. A truncated file would remove valid offers.
- **Lines not recorded.** `recordLost` (observations not written, registry abandoned by a read) does not make the pass
  incomplete: its lines would pass for absent.
- **Line that changes and leaves its former offer.** The GTIN is still seen, so nothing says that the offer is gone, and
  its `expiresAt` keeps it up to 8 days instead of 2. Three cases: the line goes out of stock with a new URL
  (`dropOfferOutOfStock` compares the URL); it changes condition (one offer is kept per condition); on a market with
  several languages, the line in the main language goes, and its offer hides the one of the other language whatever its
  date (`currentOffer`). The removal must thus work by line, not only by GTIN.
- **Group out of the configuration.** It is never read again, so never merged: its absent offers are never removed. Its
  state also stays among the other groups of its datasource, whose shared GTINs are then never skipped.
- **Margin of `expiresAt`.** A line can wait 7 days for its weekly reread. If the pass of that day is missed, the next one
  comes 8 days after the last read, when the offer expires: no margin is left. To be decided with the CTO.
- **`presumed-stock`.** The setting is not in the fingerprint: when it changes, the stock of a skipped offer follows
  within 7 days only.
- **Reopening the rule of the several lines** takes more than `severalLines`: `skips` decides line by line, without the
  other lines of the GTIN, and the replacement of an entry (`replaced`) supposes a single line. If the noise is the
  `feedId` of the Awin images, build the fingerprint from the column hash without `feedId`, already computed
  (`awinImageHashes`), rather than ignore the whole image column with `IGNORED_COLUMNS`.
- **The gain must be visible.** `LineRegistryPassReport` counts neither the lines skipped nor the identical lines sent for
  want of a confirmation, and the total of a run is logged in `INFO`, which beta and production do not keep.
  Confirmations that no longer work would only show as a gain of zero that nobody reads. Add both counters to
  `GET /feeds/line-registry` before `on`.
- Then only, `FeedLineRegistryService.requireAvailable` accepts `on`.

## Consequences

- In `measure`, the fragments and offers are the same as in `off`: the tests compare them.
- Disk: a group of 5 M lines holds a state of about 114 MB, and up to 4 times that during a commit. The commit of such a
  group takes about 7 s, on the worker that ends the last read of the pass. In `on`, a line sent writes two records, the
  second for its confirmed write: when every line is sent, up to 6 times the state during a commit, plus 1 to 2 times
  for the table of the lines to skip.
- In `off` and `measure`, the skip changes nothing: no fragment carries `expiresAt` nor a callback, no line is skipped.
- A second line that appears for a GTIN whose first line is skipped, in its group or in another one of the datasource,
  takes the place of its offer until the next pass, which sends both.
- One case stays up to 7 days: an offer shared by two groups appears in one after the other was merged, takes the place of
  its offer, and is gone at the next pass before the other group is read. The other group never knew it had to send its
  line again. A state lost or reset alone counts as such an appearance, for the GTINs its group shared.
- A product that enters a category between the start of a file and its write keeps `expiresAt` until its next read.
- Precedents: ADR 0021 for the projection, `JsonStateFile` for atomic writes.
