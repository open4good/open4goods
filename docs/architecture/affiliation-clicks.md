# Outbound affiliation clicks

How a click on an offer button (`/contrib/<token>`) is recorded and reported in
Metriks, without personal data (GOU-1188).

## Flow

1. The product page links to `/contrib/<token>`. The token is the compressed
   JSON of a `ContributionVote`: merchant (`datasourceName`), target URL and,
   since GOU-1188, the product `gtin` (tokens without `gtin` stay valid).
   The partners page links to it too, only for a partner with an affiliation
   link: without one, `affiliationLink` is null and the card opens `portalUrl`,
   or is not a link when there is none (GOU-5265). The link belongs to the home
   market of the merchant: on a second market it is null too (GOU-5367).
2. The Nuxt route (`frontend/server/routes/contrib/[...token].ts`) refuses
   robots and requests without the `nudger_nav` navigation cookie (a site
   `Referer` alone is refused since GOU-1520), then calls front-api
   `GET /affiliations/redirect`, forwarding the optional
   `X-Affiliation-Origin` header (path of the originating page, read from the
   same-site `Referer`) and, since GOU-1828, the optional
   `X-Affiliation-Content` header (article or guide the offer was reached from,
   read from the `from` query parameter of the link, see below).
3. front-api checks the target of the token (see "Target control" below), then
   `AffiliationService.trackRedirect` writes one `AffiliationClick`
   document and the legacy `ContributionVote` (without IP nor user agent), both
   fail-open: a persistence failure never blocks the redirect.
4. front-api answers `302` with `Cache-Control: no-store` (a `301` could be
   cached by the browser, and a cached click never reaches the server). The
   Nuxt route forwards that status to the browser; it also accepts `301` from
   an older front-api.
5. api `GET /api/metriks/affiliation` aggregates the `affiliation-clicks` index.

## Target control (GOU-5221)

A `/contrib/` link only leads to a merchant or an affiliation network known by
Nudger. `AffiliationTargetService` (front-api) checks the URL sent to the browser
before anything is written, for a visitor and for a verified crawler. A refused
target gets the `400` "Invalid affiliation token", without click nor vote. The token
format is unchanged: every link already distributed towards a known domain still works.

- **Target**: a valid `http` or `https` URL, without user info, whose registrable
  domain is known. An IP address is refused.
- **Nested URLs**: an absolute URL found in the path, the query or the fragment
  (`ued`, `redir`, `url`, `u`, `r`...), percent-encoded or not, must be on a known
  domain too. Beyond 5 levels of nesting or encoding, the target is refused.
- **Known domains**: `front.merchant-domains.excluded-domains` (the networks) and
  `datasource-domains`, the `front.amazon-search-link` template, the affiliation
  partners loaded from the api (portal URL, affiliate link, name when it is a
  domain) and `front.affiliation-target.allowed-domains`. Nothing read in the token
  counts, its merchant name included.
- **Recorded merchant**: the name as written in the same sources plus
  `front.affiliation-target.merchants`, compared trimmed and case insensitive. Any
  other name is recorded as `unknown`; the redirect is not refused for it.
- **Partners not loaded** (api unreachable at startup): the control stays active on
  the configuration alone.
- **Log**: one `WARN` per minute at most, `N /contrib/ redirect(s) refused: target
  host not known, e.g. '<host>'`. A real merchant showing up there is missing from
  the reference: add its domain to `allowed-domains`.
- **Switch**: `front.affiliation-target.enabled`
  (`FRONT_AFFILIATION_TARGET_ENABLED`, default `true`). Off, an unknown target is
  redirected, recorded and logged (`let through`); the merchant name is still
  checked, and a target that is not a valid `http(s)` URL is still refused.

## Verified Google crawlers (GOU-4563)

Google Shopping (CSS) checks the headline offer link of a product, our
`/contrib/` link, at the merchant. `NUXT_AFFILIATION_VERIFIED_CRAWLERS`
(comma separated user-agent tokens, `Storebot-Google` by default, empty closes
`/contrib/` to every crawler) lists the crawlers that may follow it:

- `robots.txt` adds one group per listed crawler, with every rule of `*` but
  `Disallow: /contrib/` (a crawler follows only the most specific group naming
  it). Googlebot and the other robots stay disallowed.
- `server/utils/google-crawler.ts` verifies the client IP: reverse DNS on
  `googlebot.com` or `google.com`, confirmed by the forward lookup (c-ares
  `resolve4`/`resolve6`) of that host, cached per IP (one day verified, one hour not, five minutes on DNS failure).
  The user agent alone never passes.
- In prod, that IP cannot be forged (`resolveTrustedClientIp`, same rule as
  mcp-server's `ClientIpResolver`, ADR 0022): start from the socket peer; a
  loopback peer is the reverse proxy, whose `X-Real-Ip` replaces it;
  `CF-Connecting-IP` counts only when that address is in Cloudflare's ranges
  (`affiliationCloudflareRanges`, override `NUXT_AFFILIATION_CLOUDFLARE_RANGES`,
  comma separated CIDR; an entry whose prefix exceeds 32 in IPv4 or 128 in IPv6
  is ignored with a warning; empty never trusts the header); `X-Forwarded-For`
  never counts. Without `X-Real-Ip` behind the proxy the check fails closed.
  Other uses of `resolveClientIp` (blocked IPs, questions) are unchanged.
- The loopback rule holds in prod only. There, Caddy overwrites the header
  (fleet `roles/caddy/templates/nudger-prod.Caddyfile.j2`,
  `header_up X-Real-IP {remote_host}`). Beta's frontend site
  (`nudger-beta.Caddyfile.j2`) imports `hdr2` only and passes the client's
  `X-Real-Ip` through, so on beta a client past the beta gate can pass for a
  verified Google crawler. Decision (Goulven, 2026-12-19): beta sets
  `NUXT_AFFILIATION_VERIFIED_CRAWLERS` empty (open4goods-config,
  `configs/beta/frontend/.env`), so `/contrib/` stays closed to all robots
  there and its `robots.txt` has no Storebot-Google group. Fleet is unchanged.
- A verified listed crawler skips the robot and cookie checks. Its redirect is
  not a click: no `X-Affiliation-Origin` nor `X-Affiliation-Content`, and
  `X-Affiliation-Crawler: <token>` tells front-api, which must then record no
  `AffiliationClick` (front-api part tracked separately). The plain `302` never
  loads Plausible.
- Every `403` served on `/contrib/` to an IP verified as Google's, whatever its
  user agent, logs a warning with the reason, the Google host and the user
  agent: a Google agent other than the listed ones shows in the logs. The check
  runs after the answer, at most 50 lookups at a time.

Adding Googlebot is a configuration change
(`NUXT_AFFILIATION_VERIFIED_CRAWLERS=Storebot-Google,Googlebot`), on Goulven's
decision only.

## Amazon search link (GOU-1396)

A product page **without any offer** shows a text link "Rechercher sur Amazon"
towards `https://www.amazon.fr/s?k={EAN}&tag=nudger-21`, through `/contrib/`
like any offer, so the click is an `AffiliationClick` (merchant `amazon.fr`,
target host `www.amazon.fr`). Compliance conditions come from the Amazon
Associates review in GOU-1389.

- front-api: `AmazonSearchLinkService` builds `offers.amazonSearchLink`
  (`/contrib/<token>`) only when the product has no **fresh** offer (the
  mapped `offersCount`, best price and `offersByCondition` all empty, see
  `OfferFreshnessService`: a product whose offers are all stale gets the link,
  exactly when the price block is empty) and its GTIN is digits only,
  has at least 8 significant digits and a valid GS1 check digit (normalised to
  GTIN-8, EAN-13 or GTIN-14). Configuration (not secret):
  `front.amazon-search-link.{enabled,tag,url-template,merchant}` in
  `front-api/src/main/resources/application.yml`. Amazon is never called: no
  price, no image. The link is not an offer: `offersCount`, ranking and the
  JSON-LD `offers` are unchanged.
- frontend: `ProductAmazonSearchLink.vue` renders the link (text only, no
  Amazon logo, `rel="sponsored nofollow noopener"`,
  `referrerpolicy="same-origin"`, new tab, plain anchor without prefetch) with
  the verbatim disclosure underneath: "En tant que Partenaire Amazon, je
  réalise un bénéfice sur les achats remplissant les conditions requises."
  It sits in the empty hero pricing panel, or in the price section when the
  hero panel is hidden (uncategorised product without offer), never both. The
  same disclosure is on the partners page (affiliation section) and in the
  legal notice.
- `/contrib/` (`frontend/server/routes/contrib/[...token].ts`): the redirect
  answers `Referrer-Policy: strict-origin-when-cross-origin` when the target
  is the https Amazon store of a market (`AMAZON_MARKETPLACES` of
  `frontend/shared/utils/amazon-marketplaces.ts`: `amazon.fr`, `amazon.de`) or one of its
  sub-domains (`server/utils/contrib-referrer-policy.ts`), so Amazon receives the
  origin (`https://nudger.fr/`) and never the page path. Reason: the Associates
  agreement §6(v) forbids hiding the site a click comes from, including
  through redirect links. Every other target keeps `no-referrer` (GOU-1184).
  The navigation-signal and robot guards of `/contrib/` are unchanged.

Prerequisite for production, outside the code: nudger.fr must be declared in
the Associates account with the `nudger-21` tag.

The `amazon` network in Metriks is handled by `AffiliationNetwork`, not here.

## `affiliation-clicks` index

Document `org.open4goods.services.contribution.model.AffiliationClick`, shared
by front-api (writer, `AffiliationClickRepository`, which creates the index)
and api (reader, `AffiliationClickStatsService`).

| Field        | Type      | Content                                                    |
|--------------|-----------|------------------------------------------------------------|
| `id`         | keyword   | Random UUID                                                |
| `ts`         | date      | Click time, epoch milliseconds                             |
| `network`    | keyword   | `awin`, `effiliation`, `kwanko`, `tradetracker`, `materielnet`, `amazon` or `other` |
| `merchant`   | keyword   | Datasource name of the offer, `unknown` if not known       |
| `gtin`       | keyword   | Product GTIN, `null` for tokens without it                 |
| `originPath` | keyword   | Originating path, `null` when absent or invalid            |
| `contentPath`| keyword   | Article or guide path (`/blog/...`, `/guides/...`) or MCP agent channel (`/mcp/<client>`, ADR 0022), `null` when absent or invalid (GOU-1828) |
| `targetHost` | keyword   | Host of the target URL (never the full URL)                |

No IP, no user agent, no full URL. `network` is deduced from the target host by
`AffiliationNetwork.fromUrl`: `awin1.com` and its sub-domains are `awin`;
`effiliation.com`, `effinity.fr` and their sub-domains are `effiliation`;
`metaffiliation.com`, `kwanko.com` and their sub-domains are `kwanko`;
`tradetracker.net`, `tradetracker.com` and their sub-domains are
`tradetracker`; `materiel.net` and its sub-domains with an `a_aid` parameter are
`materielnet`; `amazon.fr` and its sub-domains, `amzn.to` and `amzn.eu` are
`amazon` (not `amazon.com`); anything else (including an unreadable URL) is `other`.

TradeTracker links on a merchant's own domain (e.g. `partner.aosom.fr`) are
recognised by their signature, read on the full URL: query parameters `c`, `m`
and `a` all numeric and `u` present. Only the host is stored. A direct merchant
link without this signature stays `other`.

Kwanko links on a merchant's own tracking domain (e.g. `qby.mda-electromenager.com`)
are recognised the same way: the whole query string, or the value of `mclic`,
has the form `P<hex>S<digit>U<alphanumeric>V<digit>` (GOU-2319). Clicks already
stored keep their network.

Materiel.net runs its own Post Affiliate Pro programme (`affiliation.materiel.net`,
GOU-3453): an affiliate link is a plain `materiel.net` URL carrying the affiliate
id, `https://www.materiel.net/<page>?a_aid=<id>` (tracking format shown by the
affiliate panel on 2026-12-05), or `#a_aid=<id>` in the fragment (Post Affiliate
Pro anchor links). A non-empty `a_aid`, in the query or the fragment, on
`materiel.net` or a sub-domain makes the click `materielnet`; without it the link
is a direct, untracked one and stays `other`.

Clicks stored before this classification (since 2026-10-26) keep `network =
other`: they are not rewritten, so Kwanko and TradeTracker counts start at the
deployment date.

`X-Affiliation-Origin` is kept only when it is a bare path: it starts with a
single `/`, has no `?`, `#`, whitespace or control character, and is at most
200 characters long. Otherwise it is ignored (`null`).

### Article or guide of the click (GOU-1828)

`/contrib/` links only exist on product pages, so a visit coming from an
article (`/blog/...`) or a guide (`/guides/...`) is recorded with the product page
as `originPath`. The frontend therefore adds the article of context to the
offer link, and only when there is one: `/contrib/<token>?from=<path>`. The
Nuxt route forwards it to front-api as `X-Affiliation-Content: <path>`
(`X-Affiliation-Origin` is unchanged).

The article is kept in memory only, so it survives SPA navigations, not a page
reload (GOU-3785). The body of a blog article is HTML (`v-html`): a click on one
of its internal links is opened with the router instead of reloading the page,
and its `/contrib/` links get their `from` once mounted. The state is written by
a global route middleware (`app/middleware/affiliation-content.global.ts`) on the
server and before each client navigation, ahead of the page render: on the
article page itself, the server HTML and the hydration read the same value from
the payload, so every offer link of the article (product widget included) has
its `from`, whatever the moment an async child hydrates (GOU-3795). Elsewhere the
middleware keeps the last article. Never a cookie nor web storage; product pages
rendered by the server never carry `from` (fresh state per request).

front-api (`AffiliationService.sanitiseContentPath`) keeps the value only when
it follows the `X-Affiliation-Origin` rules above **and** starts with `/blog/`,
`/guides/` or `/mcp/`; anything else is ignored (`null`) and never blocks the
redirect, which stays a `302`.

Links handed to AI assistants by the `mcp-server` module carry
`from=/mcp/<client>` (`claude`, `chatgpt`, ..., or `autre`, see
[ADR 0022](../adr/0022-public-mcp-server.md)). The click has no `originPath`
(the visitor comes from the assistant, not from a nudger.fr page), so the
channel is the origin shown in the statistics.

Such a visitor usually has no `nudger_nav` cookie. For a `GET` whose `from`
is a valid `/mcp/<client>` value, the page route answers a gateway page
instead of the 403 (`server/utils/contrib-navigation-gateway.ts`): `200`,
`no-store`, `noindex`, `no-referrer`, a constant French page that echoes
nothing from the request. Its static script (`app/public/contrib-gateway.js`,
no inline script) writes the cookie of the navigation-signal plugin and
reloads the same URL once; the click is recorded on that reload, through the
usual `302`. When cookies or `sessionStorage` are unavailable, or the reload
comes back without the cookie, it shows a fallback with a link to the home
page instead of looping. Robot and blocked-IP refusals still come first and
stay `403`, gateway pages are not counted in the refusal log, `/api/contrib/`
keeps the plain 403, and the kill switch
`NUXT_AFFILIATION_REQUIRE_NAVIGATION_SIGNAL=false` bypasses both.

The field was added to an existing index: `createIndex = true` only maps a new
index, and the dynamic mapping would turn the first value into `text` plus
`.keyword`. front-api therefore runs `AffiliationClickMappingService` at
startup (`AffiliationClicksMappingRunner`, background thread after
`ApplicationReadyEvent`): it writes the `AffiliationClick` mapping onto the
existing index (additive, idempotent; creates the index when it is missing)
and checks that `contentPath` is a `keyword`. It is fail-open: an error (for
example Elasticsearch unreachable, or `contentPath` already mapped with
another type) is one `ERROR` line starting with `affiliation-clicks mapping`
and the next startup retries; neither the startup nor the redirects are
affected. Toggle: `front.affiliation-clicks-mapping.enabled` (default `true`,
`FRONT_AFFILIATION_CLICKS_MAPPING_ENABLED`; `false` in the `local` profile).
Existing documents are not rewritten: clicks stored before have no
`contentPath`.

```bash
grep 'affiliation-clicks mapping' front-api.log
```

If `contentPath` was ever mapped dynamically (a click with the header written
before the update ran), the update keeps failing: the index must then be
reindexed with the right mapping, which is a separate, approved operation.

The documents already stored in `contribution-votes` with IP and user agent
were not touched by this change. Their purge (board approval 2f4935d1) runs in
front-api at startup, see `ContributionVoteIpUaPurgeService` and the front-api
README, "Contribution votes ip/ua purge" (GOU-1230).

## Click reference in the redirect (GOU-2522)

To join a sale reported by a network to its click, `AffiliationService.trackRedirect`
can write the `id` of the `AffiliationClick` (a random UUID, no personal data) into
the publisher reference parameter of the target network
(`AffiliationClickRefService`). The id is written even when the click could not be
saved; the legacy `ContributionVote` keeps the URL of the token.

| Network | Parameter | Source of the name |
|---|---|---|
| Awin | `clickref` | Awin Link Builder API and "Click appends" docs; reported as `clickRef` (feedservice) |
| TradeTracker | `r` | TradeTracker FAQ (reference / sub-id, name not public); built by `TradeTrackerFeedService`, reported as `reference` (`ConversionTransaction` of the affiliate SOAP WSDL, read by Metriks since GOU-4244) |
| Effiliation | `effi_id` | No public doc for the link parameter; reported as `effiId` ("Custom click ID", schema `ConversionApiDto` of the Effinity API v3) |
| Kwanko | `argsite`, `mclic` and bare token links | Reported in `websites_per_language[].argsites.argsite` by `GET /publishers/conversions` (developers.kwanko.com, only with `columns` including `argsites`; read by Metriks since GOU-4244). On a bare token link of a merchant domain (`?P...V4`) it follows the token (GOU-5436): not documented by Kwanko, checked on 2026-12-28 on `lzm.boulanger.com`, `qby.mda-electromenager.com` and `mqs.centrale-brico.com` (same destination, id in base64 at the end of `kwkuniv`). Its return in the sales report for these links is not proven yet (GOU-4234) |
| Materiel.net | `data1`, links with `a_aid` in the query only | Post Affiliate Pro default extra data parameter (support.qualityunit.com, "Track subID dynamically"); reported as `lastclickdata1` by the affiliate transactions grid. An anchor link (`#a_aid=`) is unchanged |
| Amazon, other | none | No sub-id per click: URL unchanged |

Only that parameter changes: other query pairs, the fragment and the encoding of
the destination (`ued`, `p` on `cread.php`, `u`, `url`) are kept byte for byte.
An existing reference is replaced; the reference never goes after the destination
parameter.

Awin is switched on by default since 2026-11-21 (GOU-2526), Effiliation since 2026-12-14
(GOU-4245, `effiId` read back by the Metriks report since GOU-4243), Kwanko and TradeTracker
since 2026-12-14 too (GOU-4259, `argsite` and `reference` read back since GOU-4244);
Materiel.net is switched off by default
(`front.affiliation-click-ref.<awin|tradetracker|effiliation|kwanko|materielnet>-enabled`,
env `FRONT_AFFILIATION_CLICK_REF_<NETWORK>_ENABLED`): the redirect is then exactly
the token URL (`FRONT_AFFILIATION_CLICK_REF_<NETWORK>_ENABLED=false` switches a network off again). A network is switched on by a separate change, after a test click
on a real link in beta and a test sale showing the reference in its report.

## Verified Google crawlers, front-api contract (GOU-4599)

Companion of the frontend section "Verified Google crawlers" (GOU-4563): the
frontend lets a crawler it verified follow `/contrib/` and tells front-api so
that the visit is not counted as a click. This section is the front-api side.

Contract, `GET` and `POST /affiliations/redirect`:

- Optional header `X-Affiliation-Crawler: <robot token>` (e.g. `Storebot-Google`),
  documented in the OpenAPI of both operations.
- The header is honoured only for a call authenticated by the frontend machine
  token (the authentication `SharedTokenFilter` sets from `X-Shared-Token`). On
  any other authentication, such as an editor session (bearer token, whatever
  its roles), a valid header is ignored with a `WARN` and the click is counted
  (click, vote and click reference).
- The value is trimmed and must match `^[A-Za-z0-9._-]{1,64}$`. An empty value
  is treated as absent. A malformed value is ignored with a truncated `WARN`
  and the click is counted as today, so a malformed header opens no uncounted
  path.
- With a valid value the controller calls `AffiliationService.resolveCrawlerRedirect`
  instead of `trackRedirect`. It decrypts the token and checks its target
  ("Target control" above), nothing more: no `AffiliationClick`,
  no `ContributionVote`, no call to `AffiliationClickRefService` (the target URL
  is returned as is, with no click reference for the network), and
  `X-Affiliation-Origin` and `X-Affiliation-Content` are ignored. One `INFO`
  line per visit gives the robot, the datasource and the target host (no token,
  no full URL).
- The answer is the same: `302`, `Location` = target, `Cache-Control: no-store`.
  An invalid token gives the same `400` as before.
- Without the header, `trackRedirect` is unchanged.

Trust invariants, to check in the review of any change to this controller or to
the frontend server routes:

- front-api honours the header only for the machine token, never for a bearer
  token (contract above, `AffiliationCrawlerHeaderTest`).
- In the frontend, only the calls of `useAffiliationService` may set the
  header, and only from the crawler the frontend verified itself (reverse then
  forward DNS of the client IP, GOU-4563).
- A frontend server route must not relay the client request headers to
  `apiUrl`: it calls a fixed upstream path with an explicit list of headers.
- The IP of a verified crawler must come from a source the client cannot forge
  (GOU-4563).

## Metriks events

Added after the commission events of `/api/metriks/affiliation`:

- `affiliation.<awin|effiliation|kwanko|tradetracker|materielnet|amazon|other|total>.clicks.<7d|28d|prev7d|prev28d>`, unit `count`,
  windows `[D-7, D-1]`, `[D-28, D-1]`, `[D-14, D-8]` (`prev7d`) and `[D-56, D-29]` (`prev28d`) in Europe/Paris by
  click time, with the same window `params` as the commission events (no `currency`) and names suffixed
  " (7 j préc.) " / " (28 j préc.) " for the previous windows (GOU-1975);
- `affiliation.clicks.top_merchants.28d`: `value` is the number of rows,
  `params.rows` lists `merchant`, `network` and `clicks`, top 20, most clicked
  first (ties ordered by merchant);
- `affiliation.clicks.top_origins.28d` (GOU-1828), window `[D-28, D-1]`:
  `value` is the number of rows, `params.rows` lists `origin` and `clicks`,
  top 50, most clicked first (ties ordered by `origin`).

Attribution rule of `top_origins`: the `origin` of a click is its
`contentPath` when it has one, otherwise its `originPath`, otherwise
`(none)`. It is read without script, by a `terms` aggregation on
`contentPath` (size 50) and a `filter` aggregation (`must_not exists
contentPath`) holding a `terms` aggregation on `originPath` (size 50,
`missing: "(none)"`), merged in Java. Both sets of clicks are disjoint, so the
top 50 of their union is exact; a path present in both (a `/blog/` page as the
`originPath` of a click without `contentPath`) is summed. On an index whose
mapping does not hold `contentPath` yet, every click counts by `originPath`.

One Elasticsearch request (date range query, `terms`, `multi_terms` and
`filter` aggregations, no document fetched) feeds the `7d` and `28d` events and the tops; one more request
(`AffiliationClickStatsService.count`, a `terms` aggregation) feeds each previous window. A network without click
reports `0`. When Elasticsearch cannot answer (unreachable, missing index), all
click events are in `error`, never `0`; the commission events are unaffected.

api and front-api must use the same Elasticsearch cluster
(`spring.elasticsearch.uris` in open4goods-config: `localhost:9200` on the beta
box for both, the same production node for both).

### Event contract of `/api/metriks/affiliation` (GOU-1975)

Windows (D = today, Europe/Paris): `7d` = `[D-7, D-1]`, `28d` = `[D-28, D-1]`,
`prev7d` = `[D-14, D-8]`, `prev28d` = `[D-56, D-29]`. The previous windows are
read fresh at each call, never from an old run: statuses (pending, validated,
declined) change with time.

| Events | Ids | Count |
|---|---|---|
| Commissions and sales | `affiliation.<awin\|effiliation\|kwanko\|tradetracker\|total>.<commission.validated\|commission.pending\|sales>.<7d\|28d\|prev7d\|prev28d>` | 5 x 3 x 4 = 60 |
| Clicks | `affiliation.<awin\|effiliation\|kwanko\|tradetracker\|materielnet\|amazon\|other\|total>.clicks.<window>` | 8 x 4 = 32 |
| Tops | `affiliation.clicks.top_merchants.28d`, `affiliation.clicks.top_origins.28d` | 2 |
| Merchants | `affiliation.merchants.sales` | 1 |
| Sales by origin | `affiliation.sales.by_origin.28d` | 1 |

When `metriks.affiliation.materielnet.enabled` is on, `materielnet` is a sixth
commission network: 6 x 3 x 4 = 72 commission and sales events; with
`metriks.affiliation.timeone.enabled` too, `timeone` is a seventh (84).

Each commission network is read once, over the 56 days `[D-56, D-1]`, and the
four windows are derived from that single read. The Awin transactions API
accepts 31 days at most per request: `AwinReportClient` splits the range into
consecutive chunks of 31 days (each chunk ends one second before the next
starts: no gap, no duplicate at the bounds). Effiliation (90 days), Kwanko and
TradeTracker (paginated) read 56 days in one go. Error rules are unchanged: a
failing network (or a failing chunk) puts all its windows in `error`, a total
is in `error` as soon as one network is, a missing figure is never `0`.

### Sales and commissions per merchant (GOU-2521)

`affiliation.merchants.sales` (window `[D-28, D-1]`, `unit` `count`, `value` = number of rows) lists, in
`params.rows`, one row per merchant with at least one sale (validated or pending) or one click over 28 days, most
sales first then most clicks. A row holds `merchant`, `network`, `status` (`ok`), `advertiserId` (network
identifier, `null` when unknown or when several advertisers share the datasource), `datasource` (`true` when
`merchant` is a datasource name), `salesMeasured` and `clicksMeasured`, then one object per window (`7d`, `28d`,
`prev7d`, `prev28d`) with `sales`, `commissionValidated`, `commissionPending` (EUR), `clicks` and `salesPerClick`
(sales / clicks, 4 decimals, `null` unless both are measured and clicks > 0).

- Sales come from the network transactions grouped by advertiser (`AffiliationReportTransaction.advertiserId`):
  Awin `advertiserId` (name from `GET /publishers/{id}/programmes`, left empty when that call fails), Kwanko
  `campaign.id` / `campaign.name` when present, TradeTracker `campaign/ID` / `campaign/name` (GOU-4244),
  Materiel.net `materielnet` / `Materiel.net` (a single advertiser),
  Effiliation `programId` / `programName` (`merchantName` when the programme name is absent, GOU-4243).
  A transaction without advertiser falls on a single `(annonceur non fourni)` row, its merchant's clicks are not
  measured. `clickRef` is read for the sale-to-click matching, not reported yet: Awin `clickRefs.clickRef`, Effiliation
  `effiId`, Kwanko `websites_per_language[].argsites.argsite` (requested by listing `argsites` in `columns`, not a
  default column), TradeTracker `reference` (GOU-4244), Materiel.net `lastclickdata1`.
- Clicks come from `AffiliationClickStatsService.countByMerchant` (merchant = datasource name).
- Advertiser to datasource: `DatasourceMerchantResolver`, exact match of the Awin programme id over the YAML
  datasources and the volatile datasources of the Awin feed (`AwinFeedService`, the only source of the Awin
  merchants in production). The id is the datasource `affiliationProgramId` (catalogue "Advertiser ID", or declared
  in the YAML), otherwise the `awinmid` / `mid` of an `awin1.com` link in `affiliationLinkPrefix` or
  `affiliatedPortalUrl`. The index is rebuilt when the Awin feed reloads; a programme claimed by
  two datasources matches none; no name matching. Effiliation advertisers are not resolved: the Effiliation feed
  datasources keep no programme id (`EffiliationFeedService` reads the `merchantId` of the feed but does not store
  it), so their sales keep the network programme name and `clicksMeasured: false`. An advertiser without datasource keeps its network name and
  `clicksMeasured: false` (`clicks` and `salesPerClick` `null`).
- Sales not measured (`salesMeasured: false`, all sales fields `null`, never 0): merchants of a network without
  transactions reading (Amazon, other) or whose datasource has no known programme. A click-only merchant of a
  known programme has a real 0.
- A network in error is one row `{merchant: null, network, status: "error", error}`, never partial rows; when the
  clicks cannot be read the event has no row. The event is then in `error` (`value` `null`), the rows of the
  healthy networks stay under `params.rows`.

### Sales attached to their click (GOU-2523)

`affiliation.sales.by_origin.28d` (window `[D-28, D-1]`, `unit` `count`, `value` = number of rows) attaches each sale
to the click it comes from, through the `clickRef` of the transaction (the id of an `AffiliationClick`, injected in
the tracking link by `AffiliationClickRefService`, GOU-2522). Rows are in `params.rows`:

- one row per origin with at least one attached sale, most sales first: `origin` (`contentPath` of the click,
  otherwise its `originPath`, otherwise `(none)`), `attributed` (`true`), `sales`, `commissionValidated`,
  `commissionPending` (EUR), `clicks` (clicks of the same origin over the same 28 days, `AffiliationClickStatsService.countByOrigin`)
  and `gtins` (the 10 most sold products of the origin, `{gtin, sales}`; a click without gtin adds none);
- one last row `{origin: null, attributed: false}` with the sales that cannot be attached (no `clickRef`, or no click
  with that id in `affiliation-clicks`, read by ids in batches of 500): counted, never spread over the origins; its
  `clicks` is `null`.

Declined sales are ignored. A network in error is left out and puts the event in `error` (`value` `null`, rows of the
healthy networks kept); when the clicks cannot be read the event is in `error` with no row (message with the
exception type only). A network that does not echo the click reference sends all its sales to the unattached row.

### Clicks per day for `/api/metriks/live` (GOU-4573)

`AffiliationClickStatsService.countByDay(first, last, zone)`: one `date_histogram` request (calendar day,
`time_zone` = the Metriks zone, Europe/Paris) with the per-network `terms` under each day, one entry per day of
`[first, last]` (a day without click counts 0; the day of the clock change lasts 23 or 25 hours). Proof on a real
Elasticsearch: `AffiliationClickStatsServiceIT.countByDay_cutsTheDaysInTheZoneAcrossTheClockChange`.

`AffiliationClickStatsService.breakdownByDay(first, last, zone)` feeds `merchantDays` and `originClicks`: the same
`date_histogram`, with under each day every (merchant, network) pair and every origin (same aggregations and same
"never truncated" rule as `countByMerchant` and `countByOrigin`), only the days with a click. The sales of `/live` are
attached to their click by `findByIds`, with the origin rule of `affiliation.sales.by_origin`. Proof on a real
Elasticsearch: `AffiliationClickStatsServiceIT.breakdownByDay_givesTheMerchantsAndOriginsOfEachDayInTheZone`.

## Kwanko revenues (GOU-1379)

`KwankoReportClient` (api, `services/metriks/affiliation`) reads
`GET https://api.kwanko.com/publishers/conversions?completion_date_from=...&completion_date_to=...`
(bearer token, dates as UTC ISO with `+00:00`) and feeds
`affiliation.kwanko.commission.{validated,pending}.{7d,28d}` and
`affiliation.kwanko.sales.*`, included in the totals. Kwanko documents three
states (`approved`, `pending_approval`, `rejected`); `state` maps to validated
(`approved`, `validated`, `accepted`), pending (`pending_approval`, `pending`,
`waiting`, `ongoing`) or declined (`rejected`, `declined`, `refused`,
`cancelled`); any other value, a missing commission or a non-EUR currency is a network error.
Further pages are read (`page=N`) only when the response announces
`pagination.total_pages` or `last_page`.

The token is `metriks.affiliation.kwanko.api-token`, which defaults to
`${affiliation-config.kwanko-token:}` in `api/src/main/resources/application.yml`:
the feed secret `API_KWANKO_TOKEN`, no dedicated secret. Without it the Kwanko
events are in `error` (missing credential).

## TradeTracker revenues (GOU-1381)

`TradeTrackerReportClient` (api, `services/metriks/affiliation`) calls the SOAP
API `https://ws.tradetracker.com/soap/affiliate`: `authenticate(customerID,
passphrase)` (the session is a cookie kept between the calls of a run),
`getAffiliateSites`, then `getConversionTransactions` for every affiliate site
(`registrationDate` window, `limit`/`offset` pages). It feeds
`affiliation.tradetracker.commission.{validated,pending}.{7d,28d}` and
`affiliation.tradetracker.sales.*`, included in the totals. `transactionStatus`
maps to validated (`accepted`), pending (`pending`, `onhold`) or declined
(`rejected`, `declined`); any other value, a missing commission, a SOAP fault or
a non-EUR currency is a network error (the fault text is never quoted).

The credentials are `metriks.affiliation.tradetracker.customer-id` and
`metriks.affiliation.tradetracker.passphrase`, defaulting to
`${affiliation-config.tradetracker-customer-id:}` and
`${affiliation-config.tradetracker-api-key:}` in
`api/src/main/resources/application.yml`: the feed secret
`API_TRADETRACKER_API_KEY`, no dedicated secret. Without them the TradeTracker
events are in `error` (missing credential).

## Materiel.net revenues (GOU-3453)

Materiel.net runs its own Post Affiliate Pro 5 platform (`affiliation.materiel.net`,
5.6.16.3 on 2026-12-05), with no reporting API published for affiliates.
`MaterielNetReportClient` (api, `services/metriks/affiliation`) uses the platform's
JSON-RPC endpoint `https://affiliation.materiel.net/scripts/server.php` (form field
`D`), as the affiliate panel does:

1. `Pap_Api_AuthService.authenticate` with the affiliate login and password and
   `roleType` `A`; the answer carries the session id `S`;
2. `Pap_Affiliates_Reports_TransactionsGrid.getRows`, the grid of the panel's
   "Vos commissions" page, filtered on `dateinserted` (`D>=` / `D<=`, one day
   wider on each side, then filtered locally), pages of 500.

The grid shape (columns `id`, `commission`, `totalcost`, `dateinserted`,
`rstatus`, `rtype`, `lastclickdata1`..., read by header name) and the acceptance
of the date filters were checked in the logged-in panel on 2026-12-05; the
programme had no commission yet. The login call follows the Post Affiliate Pro
API documentation (support.qualityunit.com, "Data model (JSON) description") and
is checked at the first run with the real login.

It feeds `affiliation.materielnet.commission.{validated,pending}.<window>` and
`affiliation.materielnet.sales.<window>`, included in the totals. `rstatus` maps
to validated (`A`), pending (`P`) or declined (`D`); only sales (`rtype` `S`) and
actions (`A`) are read, and any other status or type (refund, chargeback...), a
missing column, a refused login or an error answer (`e`) is a network error (the
platform's messages are never quoted). `dateinserted` is a local date-time of the
platform, read as Europe/Paris. Commissions are in EUR, the programme currency
shown by the panel. The advertiser is Materiel.net itself (`materielnet`), and
`lastclickdata1` is the `clickRef` (the `data1` written by front-api when
`front.affiliation-click-ref.materielnet-enabled` is on).

The client is registered only when `metriks.affiliation.materielnet.enabled` is
`true` (`METRIKS_AFFILIATION_MATERIELNET_ENABLED`, default `false`): an enabled
network without credentials puts every total in `error`. The credentials are
`metriks.affiliation.materielnet.login` and `metriks.affiliation.materielnet.password`,
rendered in the api config tree from `API_METRIKS_MATERIELNET_LOGIN` and
`API_METRIKS_MATERIELNET_PASSWORD` (the affiliate panel login: the platform has no
API key for affiliates). It is switched on by its own change once the login works
in beta.

## TimeOne revenues (GOU-4387)

`TimeOneReportClient` (api, `services/metriks/affiliation`) reads the TimeOne "API SubID":
`GET https://api.performance.timeone.io/subid.php?p=<partnerId>&k=<apiKey>&dd=YYYY-MM-DD&df=YYYY-MM-DD`
(XML by default). It feeds `affiliation.timeone.commission.{validated,pending}.<window>` and
`affiliation.timeone.sales.<window>`, included in the totals, with the sales per merchant by programme id.

- **Rate limit: 3 calls per 15 minutes.** One `fetchTransactions` makes exactly one HTTP call over the whole
  56-day range; the service splits per day, month and merchant locally. A successful response covering the
  requested range is reused for 5 minutes. When 3 calls were made in the last 15 minutes, the last successful
  response is served again if it covers the range and is under 1 hour old; otherwise the network is in `error`
  ("TimeOne : limite de 3 appels par 15 min atteinte"). It is never reported as an empty list (that would be 0 EUR).
- **Authentication refused** (HTTP 401/403, or a body signalling a key or partner error) gives the single event
  "TimeOne : authentification refusée", without retry, and empties the cache: no response read before a refusal is
  served again, even over the rate limit (GOU-4399). An error about another parameter ("Incorrect parameter dd for
  partner 12345") stays a readable API error: between the wrong word and the credential noun, a digit, an end of
  sentence or a context word (`for`, `pour`, a word starting with `param`) breaks the match.
- **The response schema is not published by TimeOne**: the parser is defensive and its field names (date, status,
  commission, currency, programme id and name, SubID as click reference) are assumptions listed in the Javadoc of
  the class, to confirm at the beta activation. AnyTrack and Strackr only suggest a numeric status (`status 1`),
  an action type (`type 3` = sale, `type 4` = form / lead) and the SubID in `cb`: the client reads the SubID from
  `cb` too and guesses no numeric status. An unknown status is a readable error listing the distinct (status,
  `type`) pairs and their number of lines, e.g. "TimeOne : statuts inconnus : 1/type 3 (12), 2/type 3 (4)", without
  amount, SubID nor key, so that the first real call is enough to write the mapping (GOU-4399); `type` (aliases
  `type`, `typeaction`, `type_action`, `action_type`, `actiontype`) is read for this diagnostic only (a lead would be
  counted as a sale until validated). Statuses are mapped from their text only; a missing mandatory field is a
  readable error. An error element saying there is no data ("Aucune donnée", "Pas de données", "No data", case and
  accents ignored) is an empty list. The currency defaults to EUR when absent. The body is read as bytes: the
  encoding declared in the XML prolog (or a byte order mark) applies; without one, the `charset` of the
  `Content-Type` header (ISO-8859-1 notably), then UTF-8. Only precise forms (`authentification`, `unauthorized`, `forbidden`,
  `access denied`, `accès refusé`, invalid / unknown key, clé, partner or partenaire, `INVALID_API_KEY` style codes
  included; a bare "api" is not enough) count as an authentication refusal, searched as UTF-8 and as Latin-1.
- The key travels in the query string: the URL is never logged nor quoted in an error.
- Registered only when `metriks.affiliation.timeone.enabled` is `true`
  (`METRIKS_AFFILIATION_TIMEONE_ENABLED`, default `false`). Credentials:
  `metriks.affiliation.timeone.partner-id` and `metriks.affiliation.timeone.api-key`, rendered in the api config
  tree from `API_TIMEONE_PARTNER_ID` and `API_TIMEONE_API_KEY` (not the `API_METRIKS_<NETWORK>_` convention).
  `metriks.affiliation.timeone.base-url` overrides the host. Switched on by its own change once it works in beta.

## Tests

- `AffiliationNetworkTest` (network deduction),
  `AffiliationClickStatsServiceIT` (real Elasticsearch through Testcontainers:
  mapping, window bounds, counts, top merchants, top origins, missing index)
  and `AffiliationClickMappingServiceIT` (`contentPath` added as `keyword` to
  an index created without it, idempotence, conflict) in
  `services/contribution`. failsafe runs these ITs (profile `it`, PR job
  "Integration tests"); run them with
  `mvn -Pit verify -pl services/contribution -am -Dit.test='AffiliationClick*IT' -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false`.
- `AffiliationTargetServiceTest` (GOU-5221, shipped `application.yml`),
  `AffiliationServiceTest`, `AffiliationControllerTest`,
  `AffiliationCrawlerHeaderTest` (GOU-4599, real security chain),
  `AffiliationClicksMappingRunnerTest` and `AmazonSearchLinkServiceTest` in
  front-api.
- `server/routes/contrib/[...token].spec.ts` and
  `server/utils/contrib-referrer-policy.spec.ts` (Referrer-Policy per target)
  in the frontend.
- `AffiliationClickMetriksTest` and `MetriksControllerTest` in api.
