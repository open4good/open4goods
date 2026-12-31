# Feedservice

Provides utilities to load product feed definitions from affiliation providers such as Awin and Effiliation. It relies on remote file caching and serialisation services.

## Configuration

Feed parameters are supplied via `FeedConfiguration` instances in your application properties.

### Download of the next file (GOU-5247)

`feed.indexation.download-ahead` (default `false`): while the worker processes the file of a feed, the file of the next
URL is downloaded: the next URL of the datasource, then the first datasource of the queue, since networks give one
datasource per feed. Feeds are still read in the order of the queue, by the single worker. With several workers
(`concurrent-fetcher-task`), only the URLs of one datasource are covered.

- One file ahead at most. A gzip file is also decompressed ahead, a zip file only downloaded; a local file is left out.
- The read starts (`readStarted`, `startedAt`) for the listener when the worker takes the feed, but is dated from the
  start of its download, even made ahead: this is the date of the picture of the feed. The offers are dated when they
  are processed, so always later. A file can be older when it is processed, at most by the time the previous file took.
- A download that fails for a passing reason is tried again, ahead or not (GOU-5870, `remote-file-caching.*`, see the
  [remotefilecaching README](../remotefilecaching/README.md#new-attempts-gou-5870)): 3 attempts at most by default, one
  WARN per new attempt in the main log. After several downloads in a row that used up their attempts on one host, a
  single attempt until it answers. The read keeps the date of its first attempt. After the last one, the read of that
  feed, and of no other, ends `FAILED`.
- As soon as the context closes the downloads stop, ahead or not, and their files are deleted; the feed of a download
  ahead was never started for the listener. The file is also deleted when its feed is not read.
- With the setting on, once the api stops, the remaining URLs of the datasource are not started.

Each feed URL logs, in the log of its feed and with the setting on or off,
`Feed timings: download=...ms wait=...ms processing=...ms ahead=... - <feed label>` (WARN). `download` is the time
taken by the download, its new attempts and their pauses, and the decompression made with it, `wait` the time the worker
waited for the file, `processing` the rest. With the setting off, `wait` equals `download`.

### Excluded feeds (GOU-5308)

`exclude-feed-key-contains` lists feeds that are never read. Despite its name, it compares the whole feed name
(`DataSourceProperties.feedKey`: the `feedName` of Effiliation), case included, not a fragment.

- `feed.exclude-feed-key-contains` applies to every network, `feed.providers.<network>.exclude-feed-key-contains` to one
  network; the two lists add up.
- Each excluded feed gives one INFO line per load of its network, with its name and never its URL.
- A name that excludes no feed of any network (misspelled, or feed renamed or removed by the network) is given in one
  WARN at startup and at each full feed pass. Nothing is said while a network has never been loaded.
- To exclude one Awin feed and keep the others of its merchant, use its `Feed ID` (see "Awin excluded feeds" below).
- The offers already stored are not removed: they expire 2 days after their last read, and the products stay.

### Empty feed list (GOU-5092)

When a network is loaded (startup, then its cron), its feed list replaces the one in memory. An empty list, or a load that
fails, keeps the former list and logs one ERROR, `Feed list of provider <network> ...`, with the number of feeds kept. At
the first load there is no former list: the network has no feed, with an ERROR too. An empty list is normal, without
ERROR, for Webgains, read for its promotions only, and for a network disabled by configuration
(`feed.providers.<network>.<network>.enabled`, or `feed.<network>.enabled` when `feed.providers.<network>` is not
defined), see `AbstractFeedService.expectsDatasources()`. A network enabled without its credentials is an ERROR. A list
whose feeds are all excluded by `exclude-feed-key-contains` is not an empty list.

## Secrets in feed URLs

The Awin catalog key is a secret, not configuration:
`feed.providers.awin.catalog-url` ends with
`apikey/${affiliation-config.awin-datafeed-key:}` and the key is rendered in the
api config tree from `API_AWIN_DATAFEED_KEY` (see
`docs/operations/prod-service-secrets.md`).

Catalog and feed URLs can carry API keys: Awin as a path segment of the catalog
and feed URLs (`.../apikey/{key}/...`), Effinity as a path segment of every API
v3 URL (`apiv3/{key}/...`), and some endpoints as query values (`accessToken=`,
`key=`). Logs, exception messages and health details therefore never
contain a full feed or catalog URL:

- the catalog is logged as its scheme and host
  (`RemoteFileCachingService.loggableUrl`), with the provider name;
- `FeedIndexingWorker` labels each feed URL with `loggableFeedUrl(url)`: scheme,
  host and port, then the first 12 hexadecimal characters of the SHA-256 of the
  URL (`https://productdata.awin.com/<redacted> #4c0cf312e02d`), also used in
  the `invalid_csv_files` health detail;
- the `feed_url` attribute added to each `DataFragment` (debug) holds this same
  label, never the URL, so no API key is persisted with the fragments;
- the feed key of each fragment, kept by its offer (`DataFragment.feedKey`,
  `AggregatedPrice.feedKey`, GOU-4802), is `FeedKeys.fromLabel`: the
  datasource configuration name and this label, never the URL;
- Awin catalog lines are logged by advertiser ID and column names, never by
  their values;
- API endpoints are logged with `HttpUtils.safeEndpointForLogs`, which masks
  the `key=` and, for Awin, `accessToken=` values;
- download failures come without the JDK message, which quotes the URL (see the
  [remotefilecaching README](../remotefilecaching/README.md)).

New logs and exceptions follow the same rule; tests capture the logs with a URL
carrying `secret-key` and check it never appears (`FeedIndexingWorkerTest`,
`AwinFeedServiceTest`, `EffiliationFeedServiceTest`).

## Offer condition, currency and region rules (GOU-4364)

- **Condition.** `ProductConditionParser.classify` reads the condition of a line (candidate columns, then
  `key:value` attributes such as TradeTracker `additional`). A recognised label wins; an absent value, or a value
  from another column (number, yes/no, stock word, filler, two-letter code), keeps the datasource
  `default-item-condition`; a genuine but unknown label (grade "A", exotic wording) skips the offer at ingestion. It
  is counted per feed and summarized in one WARN (`skipped_unknown_condition` in the `Done:` line), at ERROR when it
  concerns more than 100 lines and 20 % of the feed (vocabulary gap). Used goods are `REFURBISHED` when the label says
  so ("Reconditionné", "Refurbished", "Remis à neuf", also in "Occasion reconditionné" or "Neuf - reconditionné") and
  `OCCASION` otherwise (used, grades, "comme neuf", open box, "seconde vie", and "Occasion / Reconditionné", which does
  not choose).
- **Condition from the name (GOU-4580).** Without any condition on the line, an offer name that announces a refurbished
  item gives `REFURBISHED`, whatever the datasource default (`refurbished_from_name` in the `Done:` line, counted only
  for valid offers). `ProductConditionParser.announcesRefurbished` is strict, as feeds also hold books, parts and
  tools: the whole adjective ("reconditionné", "refurbished"), not "reconditionneur" nor "reconditionnement", not
  denied ("non reconditionné"), not a noun ("le guide du reconditionné"); "renewed" and "reconditioned" only between
  brackets ("(Renewed)"). "Reconditioné" and "recondit." also count. Two indicators need a second word (GOU-5200): "remis à
  neuf" only with a phone or a computer, "Reborn" (a brand of refurbished phones, but also dolls and books) only with a
  phone word or a Reborn reference ("IP1164W"); neither counts on an accessory, a care product, a toy or a book. "Comme
  neuf" and "occasion" in a name change nothing.
- **Name over a NEW condition (GOU-4804).** A condition read on the line as `NEW` (column or `key:value` attribute) does
  not hold against a name that announces a refurbished item (same `announcesRefurbished`, so "Neuf ou reconditionné" and
  "non reconditionné" stay `NEW`): fnac.com and darty.com give "neuf" on lines named "... Reconditionné". The offer becomes
  `REFURBISHED`, counted in `refurbished_over_new_state` in the `Done:` line (valid offers only, distinct from
  `refurbished_from_name`). A line read `OCCASION` or `REFURBISHED` is left as it is.
- **Condition from the campaign.** Without any condition nor such a name, and with a NEW default,
  on TradeTracker feeds only, the `utm_campaign` of the offer url (every occurrence; for a tracking link, its `u` / `url` target decoded up to twice) is matched against the used-goods keywords (`occasion_from_utm_campaign`, counted only for valid offers).
- **Market (GOU-4370, ADR 0025).** `market` of the datasource (`FR` by default, `AT`) goes to every offer read from it;
  it is never guessed from the offer. The debug attribute `feed_url` carries the `language` of the datasource.
- **TradeTracker market (GOU-5615).** The account has one affiliate site per country, and the API gives no country. The
  sources of a site take the market declared for the host of its URL in
  `feed.providers.tradetracker.tradetracker.site-markets` (default `nudger.fr: FR`, an entry of the configuration is
  added to it; lower case, without `www.`). An undeclared site gives no source and a WARN, so that adding a site at
  TradeTracker opens no market. The only site of an account takes `...tradetracker.market` instead (default `FR`), with a
  WARN; this setting is also the locale of the SOAP account (`fr_FR`, `de_AT`). The API gives no feed language either:
  outside France a source takes the main language of its market, so a Dutch feed of a Belgian site would be read as
  French.
- **Currency.** The price takes the currency stated by its text (`12.99 EUR`, `12€99`, `$12.99`), otherwise the
  `currency` of `csvDatasource`, otherwise `defaultCurrency`, otherwise the currency of the market. An offer whose price
  is not in the currency of its market is skipped (`skipped_foreign_currency`): no conversion exists. So is a row whose
  `currency` / `currency_code` / `devise` column holds another valid ISO 4217 code. A blank or invalid value, a code
  without fraction digits (XXX, XTS, XAU...) or a historic code replaced by the euro (FRF, DEM...) in that column
  changes nothing; XPF, XOF, XAF and XCD are real foreign currencies.
- **Shopify exports (GOU-4853).** `Variant Price` and `Variant Barcode(s)` are default price and GTIN columns. The
  export has no currency column: the price takes the datasource currency (EUR for Kwanko). A row without price is
  reported by its column names, cut at 500 characters, never by its values.
  The export has no usual name column: the offer name is read in `Metafield: title_tag [string]` (GOU-5020), the last
  default name column, so a feed that already names its offers keeps its names. A row where it is empty keeps a valid
  offer without name: neither `Handle` (the slug of the product page) nor `Metafield: title_tag [multi_line_text_field]`
  is read instead.
- **German labels (GOU-5095).** Stock ("auf Lager", "ausverkauft"), condition ("neuwertig", "generalüberholt") and
  shipping cost ("versandkostenfrei") labels are read in German as in French, whatever the market of the source. An
  unknown stock label still leaves the stock `UNKNOWN`. `ShippingTimeParser` does not read German delays yet: no delay.
- **Contradicted stock (GOU-5189).** When the first recognised stock column says in stock and another stock column of the
  same row says out of stock (Boulanger: `availability` 1, `in_stock` 0), the stock state is `UNKNOWN`: the offer is
  kept, as it may still be ordered, but not announced in stock. The quantity columns do not count in this rule.
- **Pre-order (GOU-4950).** A true `pre_order` column (`1`, `true`, `yes`), or a delay that says "pré-commande", gives
  the offer the stock state `UNKNOWN`, as a back order does, even with `in_stock` at 1 or a quantity: the offer is kept.
  Its quantity is kept too, and the JSON-LD of the product page reads only the quantity: with one, such an offer is still
  `InStock` there. A shortage (`in_stock` or quantity at 0) stays `OUTOFSTOCK`. An availability `PREORDER` is still read
  `OUTOFSTOCK`. The `pre_order` column never becomes a product attribute.
- **Presumed stock (GOU-5306).** A stock column with the same value on every line of a feed proves nothing: see
  "Presumed stock" below.
- **Delay (GOU-4950).** `ShippingTimeParser` gives days from the unit of the number: hours (rounded up to a day), days
  (`j`), weeks (`sem.`) or months (30 days). A range gives its upper bound ("3 à 6 semaines": 42). A number without any
  unit in a sentence gives no delay, nor do opening days ("7j/7") and hours ("9h-18h") or the time to return an item: an
  unknown delay is better than a wrong one that looks right.
- **TradeTracker used goods.** `feed.providers.tradetracker.tradetracker.used-keywords` (default: occasion,
  reconditionné, seconde main, refurbished, pre owned...) is matched, accent and case insensitive on whole words,
  against the campaign and feed names; a match sets the datasource default condition to OCCASION. The `utm_campaign`
  hint uses the default list.
- **Awin market (GOU-5095, ADR 0025).** A feed is kept when the region of its programme (feed list column
  `datasource-region-attribute`, then the merchant metadata `primaryRegion.countryCode`) is a market of
  `feed.providers.awin.awin.active-markets` (default `FR`) and its language (feed list column
  `datasource-language-attribute`, Awin `Language` when not set; `fr_FR`, `French`, `Français` read as `fr`) is one of
  the languages of that market (`Market`: `FR` + `fr`, `AT` + `de`, `BE` + `fr` or `nl`). An unknown region or language
  is skipped (WARN). The datasource takes this market and the language of the feed. No market
  other than `FR` is active before the prices per market (GOU-4375) are in production (ADR 0025): its offers would
  enter the French best price.
  `filter-attributes` (prod: `Membership Status: active`) selects the feed list lines; when empty,
  `Membership Status = Active` applies.
- **Awin second market (GOU-5237, ADR 0025 section 4).** `feed.providers.awin.awin.second-markets` lists the feeds whose
  merchant also delivers to another market. Their offers are given on both markets, with one read of the feed. Empty by
  default: nothing in a feed or in the feed list gives a second market. Example (not active):

  ```yaml
  feed.providers.awin.awin.second-markets:
    - program-id: "12345"         # Awin "Advertiser ID"
      market: BE                  # never FR
      feed-ids: ["67890"]         # Awin "Feed ID": the feeds not listed give no offer there
      verticals: [smartphones]    # a product of another vertical, or without vertical, gets none
      evidence-url: https://merchant.example/delivery
      evidence-date: 2026-12-26   # day the page was read
  ```

  All keys are required: a declaration without one of them is ignored with an ERROR line, and the feed is read for its
  home market only. The offer of the second market has no delivery cost or time, an unknown stock, and `homeMarket`.
  A withdrawn declaration gives no new offer; those in place expire (48 hours) or leave with the feed. This list does
  not depend on `active-markets`. Do not declare a source before the prices per market (GOU-4375) are in production.
- **Awin import date (GOU-5190).** The feed list column `Last Imported` (UTC) says when Awin last imported the file of the
  merchant. It is kept as `importedAt` with the read (feed read journal) and with each offer, beside the read date, and
  the product page dates the price by it. An absent, unreadable or future date is unknown and changes nothing. The feed
  list in memory dates from its last load (01:43, or a slot of GOU-5439), so the date can be older than the file that was read: use it to judge a feed over days,
  never for the 48 hours of an offer.
  Each load of the list logs (`AwinImportAges`, INFO) the feeds imported more than 48 hours, 7 days and 30 days ago with
  their number of products, then one line per feed older than 48 hours.
  `feed.providers.awin.awin.max-import-age` (or `feed.awin.max-import-age` when `feed.providers.awin` is not defined),
  for example `30d`, leaves out the feeds imported before that age. The default `0` leaves out none. A feed left out is
  not read and not expected by the pass of its merchant. Its offers expire with the next complete pass of the merchant,
  at the latest after 48 hours. A feed without a known date is always read. Beta (GOU-5376) and prod (GOU-5695) set `30d`.
- **Awin excluded feeds (GOU-5257).** `feed.providers.awin.awin.exclude-feed-ids` (or `feed.awin.exclude-feed-ids` when
  `feed.providers.awin` is not defined) lists the `Feed ID` of feeds that are never read; it is empty by default. The
  other feeds of the merchant are read, and the pass of the merchant does not expect the excluded one, as for a frozen
  feed. Each excluded feed gives one INFO line per load of the list, without its URL. An id absent from the Awin list is
  named in a WARN: remove it. Beta and prod exclude `88329` (Cdiscount "Top 500K"), whose offers are all in the feed
  `38753`: keep that one read.
- **Awin feeds read again (GOU-5439).** Awin imports some feeds several times a day. At each slot of
  `feed.indexation.reread.cron` (Paris time, `-` by default), the api (`FeedRereadService`) downloads the feed list again
  (`AbstractFeedService.reloadDatasources()`, which keeps the former list on a failure or an empty list) and queues,
  outside a feed pass, each feed of `feed.indexation.reread.feed-ids` whose `Last Imported` is newer than the one of its
  last `OK` read. The list of ids is empty by default. Beta reads 7 Darty and 6 Cdiscount feeds again at 11:30 and 18:30;
  prod reads none. The feed of a merchant with one single feed is refused, as its reread would make offers expire. Each
  slot logs one WARN: feeds read again, unchanged and skipped with the reason. See `api/AGENTS.md`. Rollback: empty the
  list.
- `feed.indexation.resume-pass` (GOU-5539): `enabled` (`false` by default, `true` in beta), `max-age` (16 h) and
  `max-resumes` (3). At startup the api queues again the feeds that its last full pass had not finished, with the
  original start of the pass. Rules, limits and rollback: `api/AGENTS.md`.
- `feed.indexation.line-registry` (GOU-5704, ADR 0030): `off` by default, `on` in beta; `on` skips the unchanged
  lines and lets the registry of the api decide when their offers go (GOU-5708), `measure` only records them. See
  [Feed line registry](#feed-line-registry-gou-5704-adr-0030) and `docs/operations/feed-line-registry.md`.

## Interrupted imports

A feed holds the api deployment marker (`FeedIndexingActivityListener`, wired to
`BatchRunningMarker` in the api) from its entry in the queue to the end of its
import, so a deployment defers the api restart instead of cutting the import
(GOU-3118). If the api stops anyway, the worker leaves its file as soon as the
context closes and logs `Feed import interrupted by the api shutdown` in the main
log and in the feed log, instead of the `Done` line (GOU-5092).
A download in progress, or the pause before its next attempt, stops at the same time, with the same line;
`FeedIndexingService.destroy()` logs it for a worker still blocked on a silent server, and the
number of queued feeds left. An `Error` (`OutOfMemoryError`...)
during an import is logged as a `Critical exception` in the feed log, the run
ends with its `Done` line and the worker keeps importing the next feeds.

## Feed read journal (GOU-4801)

`FeedIndexingService.setReadListener` registers a `FeedReadListener`, told by the worker when the read of each feed
URL starts and ends. A feed is identified by its `FeedKeys` key (datasource configuration and URL label), never by its
URL. The outcome (`FeedReadOutcome`) is:

- `OK`: the file was downloaded and read to its end without any reader error, with at least one offer;
- `FAILED`: download failure, missing or empty file, an exception of the reader itself (an unclosed quote ends the
  reading of a CSV file before its end), an exception or `Error` that stopped the read, or no offer at all (a header
  alone, an error page served with HTTP 200); errors on single lines do not fail the read, the feed log says why
  (`Read FAILED in the feed read journal: ...`);
- `INTERRUPTED`: the read in progress when the api stops, reported once: by the worker when it leaves the file, or by
  `FeedIndexingService.destroy()`. Once the context closes, any read that ends is `INTERRUPTED`. Once `destroy()` ran,
  the feeds left in the queue are removed and ended without being read (they release the deployment marker), no feed
  is queued any more and the workers stop.

The api keeps the journal in a file (`FeedReadJournalService`, see `api/AGENTS.md`) and queues the feeds of each
pass from the oldest last `OK` read of a pass to the most recent.

`FeedIndexingService.start(datasource, name, passStartedAt)` queues a datasource for a feed pass: the start of the pass is
given back to the listener with each read (`readStarted`), so the api knows which reads belong to one pass (GOU-4952). It
is `null` for a datasource queued by hand or read again between two passes (GOU-5439), and a datasource already queued keeps the pass that queued it. The fragments of
such a read carry its start (`DataFragment.offPassReadStartedAt`), for the api to replace the offers of that feed only
(GOU-5438).

Before it reads or downloads ahead the URLs of a datasource, the worker asks `FeedReadListener.readBeforeResume` which ones
a resumed pass had read before the api stopped, and leaves them out (GOU-5539).

`FeedIndexingService.start` does not queue a datasource already queued or being read (INFO log, returns `false`).
The queue key is the configuration name and the `FeedKeys` keys of its URLs: networks give one datasource per feed
of a merchant under the same configuration name.

The queue is served by `FeedIndexingService.queuedFeeds()` (`QueuedFeedSummary`: configuration name, `FeedKeys` keys
and queue date, GOU-4819), never by the queued `DataSourceProperties`, whose URLs carry API keys. The service never
gives the queued datasources; `isQueueEmpty()` tells whether feeds are waiting, `isBusy()` whether one is waiting or being
read. It keeps no statistics of the reads: the
read journal above does (`GET /feeds/reads` of the api).

## Feed line registry (GOU-5704, ADR 0030)

`FeedIndexingService.setLineRegistry` registers a `FeedLineRegistry`, kept by the api
(`FeedLineRegistryService`). For each feed URL the worker opens a `FeedLineRead` (`readStarted`), then tells it each
line: `accepted(gtin, line)` for a line that gave a fragment (the GTIN may be `null`), `refused()` for a line the reader
refused, and `ended(outcome, fingerprintNanos)` once the read ends. The fingerprint (`FeedLineFingerprint`) is taken
from the raw columns, before `parseCsvLine`, with a seed of the feed configuration, the reader version
(`READ_VERSION`, to raise when the reading of a line changes) and `stockProvesNothing`.

Each column of the line also gets a kind (`FeedLineColumns`, GOU-5714): price, stock, URL, date, image or other,
from the columns the CSV configuration of the feed gives to these fields, then the default columns the parsing reads
(`DEFAULT_*_COLUMNS` of the worker), then a fixed list of date columns (`last_updated`...). An image column holding an
`images2.productserve.com` address keeps a second hash of its value without the values of `feedId`. Neither changes
the fingerprint; the api uses them in its sample of lines only.

Without a registry (`FeedLineRegistry.NONE`, setting `off`) no fingerprint is computed. An exception of the registry
never stops a read: it is logged once, the registry is told (`abandoned()`) and the read goes on without it. The
fragments are the same with and without a registry, except in mode `on`.

In mode `on` (GOU-5707), the worker first asks `skips(line, market)`. A skipped line is
neither parsed nor sent; it counts in `offersIndexed` and in the stock values like a line read, so that the volume of the
feed does not seem to drop. The other counters of the feed log (presumed stock, refurbished...) only count the lines
parsed. Before a line is sent, `sending(fragment, line)` lets the registry set `expiresAt` and a callback run once the
product is written with the offer of that line. A column of noise would leave the fingerprint in one place, `FeedLineFingerprint.IGNORED_COLUMNS`,
empty today.

## Presumed stock (GOU-5306)

Some feeds say in stock on all their lines (`in_stock` = 1 everywhere, no quantity). Their offers can be given the stock
state `PRESUMED` instead of `INSTOCK`: the feed says in stock, without proof.

- **Reference**: the previous `OK` read of the same feed, never the read in progress, nor a failed or interrupted one.
  Each read gives the journal a summary of its raw stock values (`FeedStockValues`, `stockValues` in the journal), in
  every mode: lines with a stock value, number of different values (counted up to 100), share of the most frequent. The
  value of a line is its availability and quantity columns together, so a quantity that varies remains a proof.
- **Constant**: one single value over at least 1 000 filled lines. Fewer lines, or no previous `OK` read with a summary:
  the offers stay `INSTOCK`.
- **Effect**: only an offer in stock becomes `PRESUMED`. It is kept and ranked as before; only
  `front.css.require-confirmed-stock` of front-api leaves it out. A feed cannot give this state itself: the text
  `PRESUMED` in a stock column is not recognised (`UNKNOWN`).
- **Setting**: `feed.indexation.presumed-stock`, `off` by default, `on` in beta (GOU-5441).
  - `off`: nothing changes.
  - `dry-run`: the offers do not change. Each read logs one WARN line in the api log:
    `Presumed stock (DRY_RUN) of <feed key>: <n> offers would be presumed; read OK: <n> filled lines, <n> distinct values,
    most frequent <n>%, constant <true|false>; previous OK read: <constant|not constant|unknown>`. The first read after
    the deployment has no reference (`unknown`, 0 offers): the number of offers comes with the second one.
  - `on`: the offers are written `PRESUMED`, with the same log line.

**Deploy order before `on`.** A front-api or ui built before GOU-5306 cannot read `PRESUMED`: the read of the whole
product fails. Every front-api and ui of the environment, and any other service that reads the product index, must run a
version with GOU-5306 before the api writes the first `PRESUMED` offer. `off` and `dry-run` write none.

**Rollback once `on` ran.** Keep front-api and ui on a version with GOU-5306. First set `off` (or `dry-run`) and restart
the api: each offer is `INSTOCK` again at the next read of its feed, and an offer no longer in its feed expires after 2
days. An older front-api, ui or api may come back only when no product holds the value, in any offer: `price.offers` and
`price.feedOffers` are not all searchable, a count on `price.minPrice.stockStatus` at 0 is needed but not sufficient, so
also wait for a complete pass of the feeds and for these 2 days.

## Build & Test

```bash
mvn clean install
mvn test
```

See the [main project](../../README.md) for details.

### Effiliation scheduler

Effiliation refresh is controlled by `feed.effiliation.*` properties:

- `cron`: refresh schedule
- `enabled`: enables/disables all Effiliation retrieval methods
- `cache-ttl-days`: remote cache TTL
- `max-jitter-seconds`: random delay applied before scheduled execution

### Effiliation API

`EffiliationFeedService` reads the Effinity (ex-Effiliation) publisher API v3
(`https://api.effinity.fr/apiv3/{apikey}/...`, OpenAPI description at
<https://api.effinity.fr/apiv3/docs>). The API v2 is shut down on 11/01/2027
(dd/MM/yyyy). The publisher key is the same as for the API v2.

| Data | API v3 resource | Former API v2 resource |
|------|-----------------|------------------------|
| Programs | `publisher/programs?status=active&status=inactive` | `programs.json?filter=mines` |
| Product feeds | `publisher/links/productfeeds` | `productfeeds.json?filter=mines` |
| Promotions | `publisher/links?linkType=voucherOrDeal` | `commercialtrades.json` |
| Transactions | `publisher/conversions` (90-day windows) | `transaction.json` |

- Every resource is paginated (`page`, `perPage=1000`) and read until
  `pagination.lastPage`, with a 50-page guard.
- The program identifier exposed to callers is the `merchantId` (advertiser),
  as the v2 `id_affilieur` was. A feed is named after its `feedName` and points
  to its `feedUrl` (array `feeds`); feeds of `frozen` or `closed` programs are skipped.
- Values the API v3 no longer provides (program click, sale, lead and display
  commissions, EPC, conversion rate, signup URL) stay `null`.
- The key is a path segment, so request URLs are never logged: logs and the
  remote file cache use the `{apikey}` placeholder.

### Tracked offer URLs

A CSV datasource can require a tracked url for every offer
(`CsvDataSourceProperties`):

- `trackedUrlPattern`: regular expression searched in the final offer url
  (after `enforceAffiliatedUrl`). An url that does not match is untracked;
- `trackingLinkTemplate`: click template whose `{XXX}` placeholder is replaced
  by the URL-encoded untracked url.

An untracked url is rewritten with the template, or the line is rejected when
no template contains `{XXX}`: such an offer is never published with a direct
merchant link. The `Done:` line of the feed log counts both cases
(`tracking_rewritten`, `untracked_rejected`; rejected lines are also counted in
`not_validable`).

`KwankoFeedService` sets both on every Kwanko product feed, unless the
datasource YAML already does:

- the pattern accepts Kwanko tracking hosts (`metaffiliation.com`,
  `netaffiliation.com`, `kwanko.com` and their sub-domains) and Kwanko click
  tokens (`P...S1U...V4`), also used by merchant first-party tracking domains
  (`qby.mda-electromenager.com/?P...V4`);
- the template is the `tracked_material_per_websites[].urls.click` of the
  campaign `deeplink` ad, read once per refresh
  (`GET /publishers/ads?ad_types=deeplink`). A feed whose campaign has none is
  logged at WARN, and its untracked rows are rejected.

Kwanko feeds (`product page URL` column, no tracking column) carry a tracked
link on most rows but a direct merchant link on some: in November 2026,
"Carrefour - marketplace" offers pointed to `www.carrefour.fr` without
commission (GOU-2320).

### XML product feeds

A datasource reads its files as XML when `csvDatasource.feedFormat` is `XML`
(default `CSV`). `XmlFeedReader` streams the file with StAX and turns each
product element into a row, so the CSV column mapping, the tracked url rules and
the `Done:` counters apply unchanged:

- product elements: `csvDatasource.xml.itemElements` (default `product`,
  `produit`, `item`, `entry`, `offer`, case-insensitive), wherever they are in
  the document;
- a child element gives a column named after its local name, without prefix
  (`<g:gtin>` gives `gtin`); a nested element joins the names with `_`
  (`shipping_price`); an attribute adds `_` and its name (`price_currency`); a
  repeated element gives `name`, `name_2`, `name_3`...;
- the column names of the first product are logged at WARN (`XML columns:`),
  as the CSV header is.

Security: DTDs, entity references (other than the five predefined XML entities
and character references) and external resources are refused before anything
is resolved: no local file is read, no network call is made, the feed is
reported broken (`invalid_csv_files`). The JDK parser is used whatever the
classpath holds. Limits (`csvDatasource.xml.*`): `maxFileSize` (2 GiB),
`maxDepth` (32), `maxValueLength` (1,000,000 characters, longer values are
truncated), `maxColumns` (500, extra columns are dropped). A malformed document
stops the reading: the products already read stay indexed.

### Kwanko XML-only feeds

Kwanko product feeds only available in XML (`xml_only`: no CSV ad with the same
campaign and feed name, nor a single CSV ad in the campaign) are indexed as XML
datasources only when `feed.kwanko.xml.enabled` is `true` (default `false`).
They then get the Kwanko CSV defaults, the element names of XML feeds (`nom`,
`prix`, `image_link`, `marque`...) and the same tracked url pattern and campaign
deeplink template as the CSV feeds. In November 2026, 16 of the 36 Kwanko
product feeds were XML-only, among them Boulanger (GOU-2883, GOU-2901).

The `Kwanko product-feed classification` line is logged at WARN when
`xml_only > 0` or `ambiguous > 0`, so that it shows in production; with the
flag off, a second WARN line lists the XML-only feeds left aside.
