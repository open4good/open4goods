---
title: "ADR 0022: Public Nudger MCP server"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0022: Public Nudger MCP server

## Context

AI assistants (Claude, ChatGPT, Mistral...) now answer "which product should I buy"
questions themselves. Nudger holds what they lack for the eco side of the answer: the
ImpactScore out of 20 with its position in the category, EPREL energy labels, used and
refurbished offers, price history. The Model Context Protocol (MCP) lets an assistant call
such data as tools.

Constraints known on 2026-11-28:

- Directories exclude software that "exists primarily as an advertising or promotional
  vehicle" (Anthropic Software Directory Policy) or that serves ads (OpenAI apps
  guidelines). The server must be an eco comparison service whose merchant links are
  secondary and disclosed.
- The Anthropic policy forbids collecting conversation data beyond what the function needs,
  "even for logging purposes".
- Whether affiliate clicks coming from an assistant are attributed by the networks is not
  known. It must be measured before investing further.
- front-api has an out-of-memory history under load; agent traffic is unpredictable.
- A later alert service will let an agent manage the alerts of a signed-in user, which
  needs OAuth. The first version must not wait for it.

## Decision

1. A dedicated Spring Boot module, `mcp-server`, deployed and scaled on its own. It has no
   dependency on open4goods internal modules: it reads the front-api JSON contract over
   HTTP with the frontend shared token (`X-Shared-Token`). front-api stays the only owner of
   the data and of its rules (offer freshness, affiliation tokens, unrated products).
2. Spring AI MCP server, stateless streamable HTTP transport, endpoint `/mcp`. Version 1 is
   read-only and anonymous; OAuth comes with the alert tools.
3. Seven tools: `list_categories`, `search_products`, `get_product`, `compare_products`,
   `find_used_alternatives`, `price_advice`, `explain_impact_score`. Each declares
   `readOnlyHint` and a title. Names are English identifiers, texts are French (descriptions in
   French and in English since the amendment of 2026-12-29).
4. Ranking is the ImpactScore (descending) or the price (ascending), never anything tied to
   a commission. A product without ImpactScore (outside the enabled categories, or
   `NOT_RATED`) is never ranked as an eco choice; outside the enabled categories the tools
   say so instead of scoring.
5. Merchant links are only `/contrib/<token>?from=/mcp/<client>` links on the public site,
   with an affiliation disclosure in each result, built like the site's links (stored token,
   else front-api's `/contrib/` path in `url`); a raw merchant URL is never handed out and the
   `compensation` field is not even mapped. `<client>` comes from the `client` query
   parameter of the install URL, restricted to `mcp.known-clients` (otherwise `autre`):
   the stateless transport carries no client identity per call. front-api accepts the
   `/mcp/` prefix as the click `contentPath`, so agent clicks are their own origin in the
   affiliation statistics.
6. Logs carry the tool name and the GTIN or category, never the text typed by the user; the
   MCP SDK loggers stay at `WARN`.
7. Throttling in `mcp-server`, per client address and in total
   (`mcp.rate-limit.requests-per-minute`, `global-requests-per-minute`): front-api sees every
   agent call through one token and one address.

## Consequences

- Deployment (2026-11-28): a JVM like the other Spring services, `mcp-server`, on port
  8090 bound to `127.0.0.1`, started by open4goods-config's `publish-jars.sh` and supervised by
  fleet's `nudger-jvm@mcp-server` unit; public names `mcp.nudger.fr` and `beta.mcp.nudger.fr`
  behind fleet's Caddy. The token is `O4G_MACHINE_TOKEN`, rendered as `mcp.shared-token`
  (a coupled secret with front-api and the frontend).
- Throttling keys on the address Caddy saw (`X-Real-Ip`), or on `CF-Connecting-IP` when that
  address is a Cloudflare edge; `X-Forwarded-For` is never trusted. Hosted connectors call
  from their vendor's servers, so the per address limit is generous and a global limit
  protects front-api.
- Directory listing goes ahead without a prior attribution measure (amendment on directory
  channels); each directory's review still applies.
- Each new agent-facing behaviour that changes an order must be reflected on the ranking
  page ([ranking and listing disclosure](../business/ranking-and-listing-disclosure.md)).
- Clients that drop the query string of the install URL record their clicks as `autre`.

## Amendments

- 2026-11-28: an optional internal listener (`mcp.internal-listener.*`, off by default) serves the
  same `/mcp` endpoint on a second port without throttling, for internal agents such as the
  Question pages agent (ADR 0023). It is never exposed by Caddy; a firewall rule opens it to the
  agents' network only.
- 2026-11-28: two more read-only tools for the Question pages agent (ADR 0023),
  `get_category_stats` and `list_category_filters`; `list_categories` lists the sub-categories,
  `search_products` takes `subcategoryId`, technical `filters`, `minImpactScore`, `activeOffersOnly`
  and `includeLinks` (up to 20 products), `get_product` gives the technical attributes. Filters
  narrow a list and never change its order.
- 2026-11-28: hardening after the audit of the public server.
  - Throttling counts every request of the public port, whatever its path. Only the internal
    listener port and `/actuator` (never proxied by Caddy, never calling front-api) are exempt. A
    filter never compares the raw request URI, which the router decodes (`/%6Dcp` is `/mcp`).
  - A client is its address, and an IPv6 client its /64. The global limit stays a hard cap that
    protects front-api (owner decision): its counter lives outside the per client cache, and a
    request rejected by one limit consumes neither budget. A throttled request gets HTTP 429, a
    JSON-RPC error body and `Retry-After` set to the seconds left in the window.
  - Bulkhead: at most `mcp.bulkhead.max-concurrent-calls` front-api calls run at once, public and
    internal listeners together. A call that waits longer than `mcp.bulkhead.acquire-timeout` for a
    permit fails at once as unavailable.
  - Origin validation, as the MCP transport requires: a request whose `Origin` header is outside
    `mcp.allowed-origins` gets HTTP 403. Configured and received origins are compared once
    normalized (case, trailing slash, default port). A refused origin is logged at WARN, one line
    per minute at most with the count of the others. A request without `Origin` passes: hosted
    connectors and internal agents call server to server.
  - `price_advice` gives no commercial events (owner decision): the server no longer reads the
    commercial calendar of front-api.
  - Error mapping. A front-api 413 or 414 is an input error that the agent must fix (too large),
    not an outage. A 400 or 422 is a contract bug of mcp-server, which builds every parameter
    front-api validates: it is logged at ERROR and shown as an internal error. A 404 is "not
    found". A 401 or 403 is a configuration error, logged at ERROR and shown to the agent as
    unavailable. A 429, a 5xx, an I/O error or a timeout is unavailable.
  - Tool errors are French, actionable and said once. An unknown category id is told apart from a
    category that is not rated, with the valid ids and the closest one. Agent text repeated in an
    error is bounded.
  - Free text is bounded before any front-api call: `query`, identifiers, filter keys and values,
    the GTIN list. A transport error body (HTTP 400) carries the JSON-RPC error object only, never a
    stack trace.
  - Logs never carry the message of a front-api failure, since the request URI holds the query.
    The SDK transport logger (`WebMvcStatelessServerTransport`) is off: it wrote malformed client
    messages, user text included. This also hides its lines for the 5xx it answers; tool
    failures are still logged by the tool layer.
  - A cache keyed on agent input uses a normalized key. A front-api failure is never cached, nor
    an empty category list, an unknown category or filter field set, or empty catalogue counts. A
    computed result (category figures, filters) is cached one hour even when front-api answered
    without data, for example a filter list without aggregations.
- 2026-11-28: usage is measured (reading guide:
  [MCP server usage](../operations/mcp-usage.md)). Normative:
  - One place observes the protocol: a decorator of the stateless transport sees each `initialize`
    and each `tools/call` with its outcome and latency. Tool methods carry no measuring code; the tool
    layer only records the class of a failure (`NudgerTools.guard`), from which the outcome follows:
    `ok`, `input_error`, `unavailable` (front-api down or its bulkhead full), `internal_error`.
  - Operations: Micrometer metrics (`mcp.tool.calls`, `mcp.frontapi.calls`, `mcp.initialize`,
    `mcp.analytics.events`) and Spring Boot Admin, like the other JVMs. The actuator exposes `health`,
    `info` and `metrics` only, on the loopback port; the internal listener refuses it, and `loggers`
    is never exposed.
  - Product: one Plausible event per `initialize` (`MCP init`) and per `tools/call` (`MCP call`), sent
    through the Events API to a dedicated site, `mcp.nudger.fr`, never to the `nudger.fr` site:
    Plausible counts these non-interactive events as bounced visits, which would distort the site's
    figures. Sent asynchronously, through a bounded queue of small events that drops on overflow: a
    call never waits for Plausible. Off by default, and sent only by a JVM started with the `prod`
    profile, which the launcher sets from the host's environment: beta never sends.
  - The figures of the dedicated site are its goals and their properties. Every event carries the
    same `User-Agent` and `X-Forwarded-For`, so no client address or User-Agent reaches Plausible;
    its visits and visitors mean nothing.
  - What is recorded: the tool (a registered name, else `unknown`), the install channel, a client
    family (`mcp.known-clients`, `inspector` or `other`) read from `clientInfo.name` or the
    `User-Agent`, `clientInfo.version` when it is plain numbers, the outcome, the covered category of
    the result (`uncovered` otherwise), a bucket of the result count, whether merchant links were
    handed out; the latency in metrics only.
  - Calls received by the internal listener are not product usage: no event, metrics under
    `channel=internal`.
  - Never collected, in events, metrics or logs: the arguments of a tool (the user's text, GTINs,
    filters, the raw `categoryId`), the client's IP address, its raw `User-Agent` or `clientInfo`, the
    content of a result. Metric tags and event properties take values from closed lists only.
  - Clicks stay in the `affiliation-clicks` index (`contentPath` `/mcp/<client>`), read in Kibana;
    `mcp-server` still writes to no index.
- 2026-11-28: directory channels. Owner decision: the server is listed in directories without
  waiting for an attribution measure on custom connectors. Normative:
  - `mcp.known-clients` also holds one slug per directory that publishes the install URL
    (`registry`, `mcpso`, `mcpservers`, `lobehub`, `awesome`, `docker`, `raycast`, `cline`), so the
    clicks of each directory are their own channel. It stays a closed list.
  - Assistant slugs come first: the same list gives the client families matched in
    `clientInfo.name`, first match wins, so a real client keeps its family.
  - A catalogue that copies the official registry carries the registry's URL: they all share
    `registry`.
- 2026-11-28: what agents repeat as facts. Normative:
  - A product without category is not rated with `notRatedReason: UNCLASSIFIED`: front-api has not
    matched it to a category yet, which says nothing about whether its category is rated.
    `CATEGORY_NOT_COVERED` stays for a known category that is not enabled.
  - The criteria of a product are its category's ImpactScore matrix only, each with its score out of
    20 (`relativ.value × 4`) and its weight, as the api weights them: in methodology 2 the weight is
    spread over the measured criteria the product fills in, so that an agent can explain the score; in
    methodology 1 every criterion keeps its weight in the whole matrix and an imputed score counts,
    flagged `imputed`. Composite display scores are not criteria. The three tools that show criteria
    share their ids.
  - A rated product without position says why (`noPositionReason`: methodology 1, or no offer at the
    last scoring run). Its rank population is `rankedAmong`, the last scoring run, told apart from
    `get_category_stats.ratedCount`, the rated products with an offer now.
  - Prices keep their cents. The high price mark is the usual price of the price history, which starts at
    `historySince`: since GOU-3000, the median of the shown offer's merchant when it has 3 entries and does not
    exceed the median of all entries, else that median (`medianMerchant` names the merchant). Since GOU-3205, no usual
    price when that merchant has fewer than 3 entries (`mcp.usual-price-merchant-only`). Since GOU-3215, that
    merchant's median is first read in the history of each merchant (`newMerchantHistory`), uncapped, when it has
    3 entries there. front-api's average of the history is not shown.
  - The best offer is the cheapest offer with a tracked link, equal prices by merchant name, then new
    before used: never front-api's order, which changed between calls.
  - Search results give the product's `capacity` (place settings, kg, litres, inches), read from its
    category's sizing attribute. It is shown so that an agent sees a countertop dishwasher at the top
    of a ranking that counts consumption per cycle; it never changes an order.
  - The energy label is the one the site shows. Keyword filter values follow their configured order.
- 2026-11-28: tool contract for the directories. Normative:
  - Every tool publishes the schema of its result (`outputSchema`) and returns it as
    `structuredContent`, with the same JSON as text for the clients that do not read it. An absent
    value is left out, and the schema makes optional every field that can be absent.
  - The `inputSchema` publishes the bounds of every argument (lengths, enumerations, number ranges,
    GTIN pattern, list sizes), which the SDK enforces before the tool runs, with its own message in the
    JVM's language. Accepted spellings: `impact`, `prix`, `price` for `sortBy`; `neuf`, `occasion`,
    `reconditionné`, `new`, `used`, `refurbished` for `condition`. `limit` has no maximum: the server
    brings it down to `mcp.max-results` and says so in the note.
  - A tool call that fails after the tool returned is the SDK rejecting the result against the
    `outputSchema`: it is measured as an internal error, not as an input error.
  - GTINs are strings, padded to 13 digits as in the product URL.
  - Answers stay small: no SEO text, and the best offer is not repeated in the offer lists, which give
    the next offers after it.
  - The capabilities `prompts` and `resources` stay announced: the next lot adds prompts.
- 2026-11-29: `impactScore.level` becomes `positionLevel` (owner decision). Its value (`excellent`, `good`, `fair`,
  `poor`) is the product's position in its category, `betterThanPercent` against the thresholds of
  `explain_impact_score.positionLevels`, not a grade of the score out of 20: on beta a TV at 10.9/20 was `excellent`
  and an OLED TV of energy class F at 9.6/20 `good`, and assistants repeated "excellent" as an absolute grade. The
  field is renamed without alias, and its schema description says what it is. `positionLevels[].level` keeps its
  name: inside `positionLevels` it is unambiguous.
- 2026-11-29: better rated alternatives, prompts and neutral texts. Normative:
  - A read-only tool, `find_better_alternatives` (title "Alternatives mieux notées"), lists for a product (GTIN) the
    products of its category whose ImpactScore is strictly higher, comparable in use, with their gain in points,
    their capacity and their best new offer. Its input is the GTIN, an optional `maxPrice` (euros, it replaces the
    default ceiling: users state budgets in euros), `limit` and `includeLinks`.
  - Comparable in use is a capacity band around the product's value: dishwasher ±1 place setting, washing machine
    ±1 kg, refrigerator and oven ±15 % of the litres, TV ±10 % of the diagonal (`ProductViewMapper.CAPACITIES`,
    read on beta). A product without a plausible capacity (none, 0 or less, above ten times the category's typical
    maximum) is compared within the whole category, and the answer says the capacity was not compared.
  - Comparable price is a best new offer at most 120 % of the product's best new offer, or at most `maxPrice`. A
    product without new offer has no ceiling, and the answer says so. The index holds the cheapest offer of any
    condition only: front-api keeps the products with a new offer whose cheapest offer is under the ceiling, and the
    best new offer is checked afterwards.
  - Ranking stays the ImpactScore, highest first, as in decision 4: the capacity band, the price ceiling and the
    strictly higher score are filters that narrow front-api's order and never reorder it. The answer echoes them
    (`appliedFilters`) so that the agent can explain the comparison.
  - A product without ImpactScore (`UNCLASSIFIED`, `CATEGORY_NOT_COVERED`, not rated) gets no alternative: without a
    reference score, no product is called better. A product already at the top of its category, or at the
    `excellent` `positionLevel`, is said to be among the best when nothing comparable beats it.
  - Cost: four front-api calls at most, through the bulkhead: the product, then up to three pages of the category's
    product cards, read until the limit is met or a page comes back short. When three full pages leave the limit
    unmet, the answer says the list is partial rather than that nothing better exists. Links are
    `LinkService.offerLink` only, with the disclosure whenever the answer holds one.
  - Three prompts, in French: `choisir-un-appareil-sobre`, `comparer-avant-achat`, `neuf-ou-reconditionne`. Each
    returns one user message naming the tools in order: the covered categories first, no score outside them, the
    used and refurbished offers, the affiliate links said. They are SDK prompt specifications, so a wrong argument is
    a JSON-RPC error with a French message only. `resources` stays announced without resources.
  - The server instructions, the tool descriptions, the prompt descriptions and the affiliation disclosure of the
    results state facts (coverage, affiliate links, ranking independent of commissions, where used offers are), with
    no instruction to the assistant beyond which tool gives what: directories refuse text that steers the assistant
    or promotes products (owner decision for the disclosure).
  - Methodology 1 criteria carry no weight, in `get_product`, `compare_products` and `explain_impact_score`: the
    api's fallback for a missing criterion is not exposed, so the matrix weights did not reproduce the score (an air
    conditioner shown at 12.5 gave 11.67 or 12.71). This replaces the methodology 1 weights of the amendment "what
    agents repeat as facts".
- 2026-11-29: search criteria on the offer shown. Normative:
  - front-api filters and sorts on the index, which keeps offers older than two days while it shows the offers of the
    last two days only: on beta, `search_products` listed products whose shown offers broke `maxPrice`, `condition` or
    the active offer, and a price order that was not ascending.
  - `search_products` checks `maxPrice`, `condition` and the active offer on the offer it shows (the best offer of the
    condition, else of any condition, `OFFER_ORDER`), whatever `activeOffersOnly`; front-api's filters are a first cut.
    The indexed price is the minimum over every offer at aggregation time and the offer shown one of them, so the cut
    never drops a product that passes.
  - The price order of decision 4 is the price of the offer shown, ascending, equal prices by GTIN. It is given only up
    to a price that no product left unread can undercut, measured by one count of the products indexed below it.
  - Up to three pages and that count. When they leave the limit unmet, the answer says the list is partial, never that
    nothing else exists. The ImpactScore order stays front-api's: the checks only remove products.
  - `search_products.filters` accepts the keys `list_category_filters` lists and no other.
- 2026-12-28: tool call budget per address (owner decision, GOU-5410). Normative:
  - An address makes at most 30 `tools/call` per minute and 300 per calendar day in Paris on the public port. The
    figures are the owner's. Every accepted call counts, even one that fails; a refused call uses neither counter.
    `initialize`, `tools/list`, notifications and prompts do not count, and the internal listener has no budget.
  - Claude and ChatGPT are exempt, since one of their addresses carries many users: they keep the limit of 300 HTTP
    requests per minute. Only the address exempts, among the ranges their vendors publish, resolved as for the other
    limits (`ClientIpResolver`); never the `User-Agent` nor `?client=`, which any script can copy.
  - Anthropic's ranges are a setting. OpenAI's list is read every 12 hours, off the request threads, and taken whole or
    not at all: an unreachable, invalid, empty or too large list, or a prefix wider than /16 (IPv4) or /32 (IPv6), keeps
    the last valid one. The JAR holds a copy, so a start does not depend on OpenAI.
  - A refusal is a tool error (`isError`), not an HTTP 429, so that the assistant can read it: the limit, when the next
    call is possible, the open data and the contact page, as facts. It is applied where usage is measured
    (`ObservedServerTransport`), before the tool and front-api, and measured as `rate_limited`.
  - The global limit is no longer shared without distinction, which revises "The global limit stays a hard cap" of the
    first amendment of 2026-11-28: of its 1,200 requests per minute, the addresses that are not exempt use at most 900
    together, so that scripts never shut the assistants out. The cap itself does not move.
  - The counters stay in memory. No address is written, logged, measured nor sent.
  - Accepted: a client that changes address escapes the budget, a restart clears it, and the users of a hosted service
    that is not exempt share the budget of its address.
- 2026-12-29: prices of the products without category, descriptions in two languages (GOU-5513). Normative:
  - A product of `search_products.notCovered` gives its number of offers and its best offer: merchant, condition and
    price, those of `get_product` (or of the `condition` asked for; the number counts every condition). The two may
    differ for a while, as front-api caches a search one hour. The offers come with the hits of the same front-api
    call, on the French market, so no call is added; an agent no longer calls `get_product` once per product.
  - The rule "no score, no link" of these products stands. A price and its merchant are facts that rank nothing, and
    the order stays front-api's relevance. A link is given by `get_product`, with the affiliation disclosure:
    `notCovered` has neither `link`, whatever `includeLinks`, nor `productUrl`.
  - The descriptions of the tools and of their arguments are in French, then in English, short, with the same facts:
    they name new, used and refurbished offers. The names of the tools do not change. Titles, results, errors, prompts,
    server instructions and `outputSchema` descriptions stay in French.
  - A price is "meilleur prix parmi les marchands suivis" / "best price among tracked merchants", never the best price
    alone: Nudger does not follow every merchant.
  - The search expects French words, and the descriptions say so with an example. The assistant words the query: the
    index gets no English synonym, and the same English query sent as is may still find nothing.
- 2026-12-30: edition of the user (GOU-5514, [ADR 0025](0025-market-and-edition.md)), in the code since GOU-5699 with
  `fr-FR` alone open. Normative:
  - Every tool takes one optional argument, `edition`, a tag of ADR 0025 (`fr-FR`, `fr-BE`, `de-AT`). Without it,
    `fr-FR`: nothing changes for the current clients, and one directory listing serves every country. The server never
    guesses the country, neither from the address nor from the language: a hosted connector calls from its vendor's
    servers.
  - The description of the argument says that without it, prices and merchants are those of France. An answer with a
    price names the market it is for (`market`: `FR`, `BE`), so that the assistant cannot repeat a French price as a
    local one. The field is not called `edition`, which already names the edition of a brand source in the criteria.
  - The `inputSchema` bounds the length of the argument and publishes no `enum`. The SDK refuses a value outside an
    `enum` with its own message, before the tool runs, and each opening would change the schema, hence a new directory
    review. The descriptions do not list the open editions either: `list_categories` and the error below give them.
  - An edition is available when its indexing is open (GOU-5243 for `fr-BE`, GOU-4386 for `de-AT`) **and** the server
    has its own texts in the language of the edition. The switch is the public address of the edition in the
    configuration of `mcp-server`: without address, the edition is closed. It is set with the switches of the site.
  - Any other tag, unknown or not open yet, gets a tool error, in French, before any front-api call: Nudger does not
    cover this country yet, the open editions, and that `fr-FR` gives the prices of France. Never a French price in
    place of the answer. A value that is not language-COUNTRY (`fr`, `fr_FR`) gets the expected form instead, and a
    covered country in another language that this language is not open. In an open edition, a product without offer on its market has none: the offers of France do
    not replace them.
  - Languages. The notes, errors, disclosure and names of a result are in the language of the edition (ADR 0025,
    section 5). `fr-BE` reads the texts of today. `de-AT` stays closed here until they exist in German, even once
    nudger.at is indexed. Titles, descriptions, server instructions, `outputSchema` descriptions and prompts are
    published once for every client: they belong to the server, not to an edition, and keep the rule of 2026-12-29. The
    error for a closed edition stays in French too.
  - Every tool, `explain_impact_score` included: its score, weights and thresholds are the same everywhere (ADR 0025,
    section 9), but it gives names and a category link. One rule for ten tools is also simpler for an assistant.
  - Product, category, method and `/contrib/` links are built on the domain of the edition. The `contentPath` stays
    `/mcp/<client>`: a click does not record its edition. The links of a refusal of the call budget, written before the
    tool runs, stay on nudger.fr.
  - An offer whose merchant is in another country says so (`homeMarket` of front-api, ADR 0025, section 4).
  - Every cache of front-api data or of a computed result has the edition in its key.
  - Lists, filters and counts of products for sale hold the products with an offer on the market of the edition.
    Unlike the site (ADR 0025, amendment of 2026-12-26 on GOU-4375), which also lists the products offered in France
    only, the server filters them out, in `get_category_stats` and `list_category_filters` too. `ratedCount` of a
    category stays that of the single cohort.
  - "French market" in the amendment of 2026-12-29 reads "market of the edition". The search still expects French words
    in `fr-FR` and `fr-BE`. For `de-AT` it is to be checked first: inside a category, front-api searches with its
    French rules whatever the edition.
  - Usage events carry the edition applied, from the closed list of the open editions, or `uncovered` for a refused
    tag. Never the tag sent by the client. The rule that no argument is collected stands for all the others.
  - The internal listener (ADR 0023) keeps the default: the question pages exist in `fr-FR` only.
  - The new argument and the new result fields change the tool contract: they ship together, once, since the
    directories that list the server and review such changes (Claude, ChatGPT) review it again. On 2026-12-30 the
    server is listed by Claude and not yet submitted to ChatGPT (GOU-2904).
  - They ship before the first opening, with `fr-FR` alone open: opening `fr-BE` is then configuration only, without
    a new review. They wait for the end of the public launch of the server (2027-01-06), and hold back the opening of
    no site.
  - Not decided: the German texts of the server.
