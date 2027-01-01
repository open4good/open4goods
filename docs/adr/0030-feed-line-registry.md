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
confirms the Elasticsearch writes, off everywhere. Lot 3b (GOU-5708) removes the absent offers, which makes `on`
available; each environment turns it on by its own change.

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
   measures, offers unchanged), `on` (decisions 9 and 10). `measure` is set on beta only; production needs its own
   card. Runbook: `docs/operations/feed-line-registry.md`.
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
10. **Removal of the absent offers (`on`, GOU-5708).** One rule: an offer keeps its `expiresAt` as long as the registry
    holds its GTIN in its group. When the registry lets the GTIN go, its offers lose their `expiresAt` and come back to
    the rules of every offer: 2 days after they were seen, and the read of their feed where
    `api.offer-expiry.by-feed-read` is `on`. While the registry is `on`, no offer is thus removed faster than without
    it. One can be hidden for a pass, though: the offer of a skipped line, when a second line of the same condition
    appears for its product ("Left open after lot 3b"). Going back to `off` is another matter, see below.
    - **A pass must be proven.** The read journal alone proves no pass: `VOLUME_DROP`, `NO_REFERENCE` and
      `NOT_EXHAUSTIVE` are judged later, and never with `by-feed-read` at `off`. A run whose writes have ended asks
      `OfferExpiryByFeedRead.verdict`: complete only when the pass is the last complete and valid one of its group by
      the rules of the expiry by feed read, each feed read by the pass itself, in mode `on`. It waits for this verdict
      up to 15 minutes (`VERDICT_WAIT`), then is merged as incomplete. A run that did not record every line it sent
      (`recordLost`, pass resumed after a stop) is never complete. Neither is a run that did not read itself each feed
      of its pass (`FeedReadJournalService.feedsToRead`): a run opened again under the id of its pass after its merge
      (api stopped right after it, pass resumed at its last file), after a reset of its group or the loss of its files
      holds the feeds read since alone, although the journal still proves the pass. In every other case, feed cut or
      failed included, an entry goes 48 h after it was last seen.
    - **A group no longer read** (feed down before its read starts, frozen, out of the configuration) is merged by the
      clock, without any read (`NO_READ`), once its oldest entry was not seen for 48 h. The header of a state keeps that
      date.
    - **Overlapping runs.** A merge made while another run of the group goes on, or left on disk, removes nothing: the
      other run may have skipped a line this one did not see. The pass is then reported `PASS_INCOMPLETE`.
    - **Hand-over.** The GTINs a merge leaves without any entry are written to `<group>.<run>.<merge>.absent`, moved
      in place before the new state: after a stop between the two, the GTINs are handed over all the same and the
      observations left are merged again.
      `FeedLineAbsentOffers` reads these files every minute, 20,000 products at most: it takes the `expiresAt` away
      from the offers of the group seen before the merge, computes the prices again (`refreshPrices`) and writes
      `price` and `offersCount` by the script of the expired price sweep, guarded by `lastChange`. A product changed
      since it was read is left as it is and tried again the next minute, for 24 h at most; the file is kept until
      every product is done, across restarts.
      While a batch runs, complete or of one vertical, nothing is read nor written (GOU-5871): the batch computes
      prices again without always moving `lastChange`, and a product read before it would pass the guard and overwrite
      them. The call of the minute is skipped, not held, as it runs on a thread of the shared scheduler. The batch is
      asked for before each page is read, never between its read and its write; after it, the index is refreshed
      before the first read. The time skipped is left out of the 24 h. `BatchService`, built from the feed reads that
      hold the registry, is asked for at each check only (`ObjectProvider`), and never outside `on`.
    - **By line.** A fragment aggregated for a product brings the `expiresAt` of the older offers of its group on that
      product back to 2 days after its read (`PriceAggregationService.shortenFormerOffers`): the line that goes out of
      stock with a new URL, changes condition, leaves the main language, or loses its price on the same URL without
      saying it is out of stock, no longer keeps its former offer 8 days.
      The `expiresAt` is not taken away: the fragment may also be a second line of the product, used or out of stock,
      while the first one, unchanged and skipped, is still on sale. Nothing tells the two cases apart at the
      aggregation, and dropping the former offer at once removed an offer on sale until the next pass. Cost: where
      `by-feed-read` is `on`, the former offer of a changed line stays up to 2 days after the read, instead of leaving
      with the sweep of the pass.
    - **The registry decides, not the date.** In `by-feed-read: on`, an offer that carries an `expiresAt` is older than
      the passes that skip its line. `OfferExpiryByFeedRead.isExpired` and `FeedReadSweepService` ask the registry
      instead of comparing its date: the offer has expired when its GTIN is no longer in the state and it was seen
      before the start of the last complete pass merged into that state (kept in the header). The state is mapped
      read-only after each merge, and at startup. The sweep of a group waits for the merge of its runs.
    - **Lost registry.** A state lost, reset or unreadable starts from nothing, without a complete pass: nothing has
      expired. The first proven complete pass merged afterwards sets the date, and the older offers whose GTIN it did
      not see expire, by the sweep of that pass and at their next aggregation. Without `by-feed-read: on`, no pass is
      proven: these offers leave at their `expiresAt`, 8 days at most after their last write.
    - **One setting.** `OfferExpiryByFeedRead.honoursExpiresAt` is true only while the registry skips lines
      (`follow`, called by `ApiConfig` in `on`). The realtime aggregation, the batch and the sweeps read it:
      `api.price-expiry-sweep.honour-expires-at` no longer exists. Back to `off` or `measure`, after a restart, the 2
      days apply to every offer again, and the files of `on`, `.absent` included, are deleted. Where `by-feed-read` is
      `on`, the date of an offer decides again as well: an offer skipped by the last complete pass, even once, is older
      than that pass and goes at the next aggregation of its product, until a pass writes it again. A pass has to
      follow the restart at once.
    - **Measures.** In `on`, a report also gives `skipped` (lines skipped), `identicalSent` (lines known and sent all the
      same) and `unfollowed` (GTINs handed over). They are absent from the reports of `measure`. Of the `NO_READ`
      reports of a group, only the last one is kept: a group no longer read is merged once per file.

## Left open after lot 3b

- **Immediate removal needs `by-feed-read: on`.** Elsewhere the registry only knows the 48 h rule, and a lost registry
  leaves its absent offers until their `expiresAt`. Turn `line-registry: on` where `by-feed-read` is `on`.
- **Back to `off`.** The expired price sweep selects a product on its best offer: a second offer skipped for more than
  2 days stays in the document until the next aggregation of its product, and the public site reads its `expiresAt`.
  The first pass after the restart writes every line again; start one right after.
- **After a restart**, a group whose state file is unreadable tells nothing until its next merge.
- **A group whose passes are never proven** (feed always cut at its cap, `by-feed-read` not `on`) and whose registry
  is lost keeps the offers absent since before the loss until their `expiresAt`, 8 days at most: no entry is left to
  age 48 h, and no pass sets the date.
- **Second line of the same condition.** A second line appears for a product whose first line, unchanged, is skipped,
  and both are of the same condition (new at 20 EUR skipped, new at 30 EUR read). The aggregation keeps one offer per
  datasource and condition among those of the latest run (`PriceAggregationService.FEED_RUN_WINDOW`, 12 h): the
  skipped offer, older, is set aside, and the product shows the new line alone, at 30 EUR, until the next pass, which
  skips no line of a product with several and writes both. Without the registry both lines are read by the same pass,
  and the product never shows the dearer one alone. Not corrected in lot 3b; fixed by the tests
  `FeedLineSkippingTest.aSecondLineOfTheSameCondition...`. To be counted in beta before prod.
- **Former offer of a changed line.** Up to 2 days after the read of the changed line (decision 10, "By line"): out of
  stock with a new URL, other condition, other language, or price gone on the same URL with no out of stock said. To take
  it away at the merge, which knows whether the former line was replaced or is still skipped, the merge would hand
  over the GTINs that lost an entry and had no line skipped, with the start of the run as the date; left out, as the
  hand-over of every changed line is a read of the index per price change.
- **A feed read less often than every 48 h** loses its entries between two reads: its lines are never skipped, and its
  offers live 2 days, as without the registry.
- **Margin of `expiresAt`.** A line can wait 7 days for its weekly reread. If the pass of that day is missed, the next one
  comes 8 days after the last read, when the offer expires: no margin is left. To be decided with the CTO.
- **`presumed-stock`.** The setting is not in the fingerprint: when it changes, the stock of a skipped offer follows
  within 7 days only.
- **Reopening the rule of the several lines** takes more than `severalLines`: `skips` decides line by line, without the
  other lines of the GTIN, and the replacement of an entry (`replaced`) supposes a single line. If the noise is the
  `feedId` of the Awin images, build the fingerprint from the column hash without `feedId`, already computed
  (`awinImageHashes`), rather than ignore the whole image column with `IGNORED_COLUMNS`.

## Consequences

- In `measure`, the fragments and offers are the same as in `off`: the tests compare them.
- Disk: a group of 5 M lines holds a state of about 114 MB, and up to 4 times that during a commit. The commit of such a
  group takes about 7 s, on the worker that ends the last read of the pass. In `on`, a line sent writes two records, the
  second for its confirmed write: when every line is sent, up to 6 times the state during a commit, plus 1 to 2 times
  for the table of the lines to skip.
- In `off` and `measure`, the skip changes nothing: no fragment carries `expiresAt` nor a callback, no line is skipped,
  no offer is followed, nothing is merged by the clock, and the files of `measure` are byte for byte those of lot 1 (the
  two dates of the header are zero).
- A second line that appears for a GTIN whose first line is skipped, in its group or in another one of the datasource,
  takes the place of its offer until the next pass, which sends both.
- One case stays up to 7 days: an offer shared by two groups appears in one after the other was merged, takes the place of
  its offer, and is gone at the next pass before the other group is read. The other group never knew it had to send its
  line again. A state lost or reset alone counts as such an appearance, for the GTINs its group shared.
- A product that enters a category between the start of a file and its write keeps `expiresAt` until its next read.
- Precedents: ADR 0021 for the projection, `JsonStateFile` for atomic writes.
