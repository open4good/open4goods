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
changes in the others. Lot 1 (GOU-5704) builds the registry and the measures only; skipping a line, removing an offer
and confirming the Elasticsearch write are lots 3a and 3b (GOU-5707).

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
   measures, offers unchanged), `on` (lots 3a and 3b). Until those lots, `on` stops the api at startup with a clear
   message. `measure` is set on beta only; production needs its own card.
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

## Consequences

- In `measure`, the fragments and offers are the same as in `off`: the tests compare them.
- Disk: a group of 5 M lines holds a state of about 114 MB, and up to 4 times that during a commit. The commit of such a
  group takes about 7 s, on the worker that ends the last read of the pass.
- Multi-line GTINs are never skipped in V1 (lot 3). In an incomplete pass, the former fingerprint of a changed line is
  kept 48 h: lot 3 must not take a line that came back to that value for a known line.
- Offers expire 8 days after their read (`expiresAt`, lot 2), so a skipped line must still renew its offer.
- Precedents: ADR 0021 for the projection, `JsonStateFile` for atomic writes.
