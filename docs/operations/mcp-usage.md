# MCP server usage: Plausible, Spring Boot Admin, Kibana

How to read the usage of the public Nudger MCP server (`mcp-server`), what is measured and what is
never collected. Rules: [ADR 0022](../adr/0022-public-mcp-server.md), amendments of 2026-11-28,
2026-12-28 (tool call budget) and 2026-12-30 (edition).
Code: `ObservedServerTransport`, `McpUsageRecorder`, `ToolOutcome`, `PlausibleEventSender` and
`FrontApiMetricsInterceptor` in `mcp-server`.

| Question | Where | Source |
|---|---|---|
| Which assistants connect, and which tools they use | Plausible, dedicated site `mcp.nudger.fr`, goals `MCP init` and `MCP call` | Events API, sent by `mcp-server` (prod only) |
| Errors, latency, front-api load | Spring Boot Admin, `open4goods-mcp-server` instance, Metrics | Micrometer |
| Visits from the product and category links handed to assistants | Plausible, site `nudger.fr`, filter `utm_medium` = `mcp` | UTM tags of the links (`LinkService`) |
| Clicks on the merchant links handed to assistants | Kibana, index `affiliation-clicks` | front-api `/contrib/` redirect |

## What is measured

### `MCP call`: one event per `tools/call`

| Property | Values |
|---|---|
| `tool` | Name of a registered tool, else `unknown` |
| `client` | Install channel, the `?client=` value of the URL: an assistant or directory slug of `mcp.known-clients`, or `autre` |
| `clientName` | Client family read from the `User-Agent` header: `claude`, `chatgpt`, `mistral`, `gemini`, `copilot`, `cursor`, `vscode`, `codex`, a directory slug whose app calls the server itself (`cline`, `raycast`, `docker`...), `inspector` (MCP Inspector, tests) or `other` |
| `outcome` | `ok`; `input_error` (invalid input, unknown product, category or tool); `unavailable` (front-api unreachable, unavailable or refusing the token, or its bulkhead full); `rate_limited` (budget of the address spent, the tool did not run); `internal_error` (failure of the server) |
| `edition` | Edition the tool answered for, among the open ones (`fr-FR` for a call without the argument), or `uncovered` for a closed or unknown one |
| `category` | Covered category of the result (`washing-machine`...), `uncovered` for a category Nudger does not cover, absent otherwise |
| `results` | Count bucket: `0`, `1`, `2-5`, `6-10`, `11-20`, `>20` (products, categories, filters, used offers or better rated alternatives; `1` for a single answer). `search_products` counts its rated categories' `products` only: a search that finds `notCovered` products alone is `0`, although it gives their prices |
| `links` | `true` when the result holds at least one `/contrib/` merchant link; the offers of `notCovered` have none |

The outcome follows the class of the tool's failure (`NudgerTools.guard`), never its text. The
stateless transport has no session: a `tools/call` does not know the `clientInfo` of an earlier
`initialize`, so `clientName` comes from the `User-Agent` there.

### `MCP init`: one event per `initialize`

| Property | Values |
|---|---|
| `clientName` | Family of `clientInfo.name`, same list as above |
| `clientVersion` | `clientInfo.version` when it is one to four dot-separated numbers (`1.2.3`), else `unknown` |
| `client` | Install channel, as above |

### Internal agents

Calls received by the internal listener (the Question pages agent, ADR 0023) are not product usage:
they send no event, and their metrics carry `channel=internal`. The listener is told apart by the
local port of the connection, never by a header.

### Never collected

- No tool argument: not the text typed by the user (`query`), no GTIN, no filter, not the raw
  `categoryId` (an unknown category is echoed in some results: it becomes `uncovered`), not the raw
  `edition` (a value that is not an open edition becomes `uncovered`).
- No address of the client, no raw `User-Agent`, no raw `clientInfo`: only the families above, and
  a version only when it is plain numbers.
- No content of a result: only the counts and flags above.
- Metric tags and event properties take values from closed lists only.

### Micrometer metrics

| Metric | Type | Tags |
|---|---|---|
| `mcp.tool.calls` | Timer (percentiles 0.5 and 0.95) | `tool`, `channel` (install channel, or `internal`), `outcome` |
| `mcp.frontapi.calls` | Timer (percentiles 0.5 and 0.95), until the response headers | `operation` (`product`, `searchProducts`, `categories`..., `other`), `outcome` (`ok`, `not_found`, `bad_request`, `auth_error`, `unavailable`, `io_error`) |
| `mcp.initialize` | Counter | `client_name` (families above), `channel` |
| `mcp.analytics.events` | Counter | `result`: `sent`, `rejected` (Plausible answered `x-plausible-dropped: 1`), `failed`, `overflow` (queue full, event dropped) |
| `mcp.ratelimit.refusals` | Counter | `period`: `minute` or `day`, the budget that refused a tool call |
| `mcp.ratelimit.openai.ranges.age` | Gauge, seconds | none; time since the last valid reading of OpenAI's ranges, or since the publication of the copy of the JAR before the first one |
| `cache.gets` | Counter (Caffeine stats) | `cache`, `result` (`hit`, `miss`) |

Every metric also carries `service=mcp-server`. A call refused by the front-api bulkhead makes no
HTTP call: it shows in `mcp.tool.calls` with `outcome=unavailable`, not in `mcp.frontapi.calls`.
Requests refused by the HTTP filter (429) never reach a tool and are not measured.

### Limits

| Limit | Applies to | Over it | Measured |
|---|---|---|---|
| 30 `tools/call` per minute, 300 per day (Paris) | One address, Claude and ChatGPT exempt | Tool error "Limite atteinte" | `outcome=rate_limited`, `mcp.ratelimit.refusals` |
| 300 HTTP requests per minute | One address, exempt or not | HTTP 429 | no |
| 1,200 HTTP requests per minute, 900 of them for the addresses that are not exempt | All addresses together | HTTP 429 | no |

An IPv6 address counts for its /64. Exempt addresses are the ranges published by Anthropic (setting) and OpenAI (list
read every 12 hours). Each limit reached logs one WARN per window, without the address. The counters are in memory: they
restart with the server.

## Plausible

Usage events go to a Plausible site of their own, `mcp.nudger.fr`, on the instance of the site
(`https://plausible.nudger.fr`), through the Events API (`POST /api/event`,
<https://plausible.io/docs/events-api>). They never go to the `nudger.fr` site: Plausible counts a
non-interactive event as a bounced visit, one per gap of 30 minutes, so they would distort its
visits, bounce rate and visit duration, and the weekly reporting.

### Reading the dedicated site

- **The figures are the goals and their properties.** Visits, visitors, bounce rate, visit duration
  and the locations, devices and sources of the `mcp.nudger.fr` site mean nothing: every event
  carries the same `User-Agent: Nudger-MCP-Server/<version>` and `X-Forwarded-For: 127.0.0.1`, so that
  no client address or User-Agent ever reaches Plausible.
- Dashboard of `mcp.nudger.fr`, Goal Conversions: `MCP call` and `MCP init`. Click a goal, then a
  property (`tool`, `client`, `clientName`, `outcome`, `edition`...) for its breakdown. Use the event counts
  ("Total conversions"), not the visitor counts.
- Read adoption without the `registry` channel (directory probes: 9,766 of the 10,716 connections from
  2026-11-28 to 2026-12-25) and without the calls that carry no known channel (`client` = `autre`,
  mostly price-tracking scripts).
- Read usage without `outcome` = `rate_limited`: those calls got no data.
- Filters combine: `Goal is MCP call` and `outcome is unavailable` gives the calls Nudger could not
  answer; `links is true` the calls that handed out merchant links.
- The Pages report lists the event URLs (`https://mcp.nudger.fr/<tool>`, `/initialize`): another
  per tool count.
- Stats API v2 (`POST /api/v2/query`), calls per tool over 7 days:

```json
{
  "site_id": "mcp.nudger.fr",
  "metrics": ["events"],
  "date_range": "7d",
  "dimensions": ["event:props:tool"],
  "filters": [["is", "event:goal", ["MCP call"]]]
}
```

### Reading the visits on `nudger.fr`

The product, category and sub-category links of the tool results end with
`utm_source=mcp&utm_medium=mcp` (`LinkService.VISIT_TAGS`). A person who opens one is a normal visit of
the `nudger.fr` site, not of `mcp.nudger.fr`: this is a page view of the site, not a usage event.

- Dashboard of `nudger.fr`, filter `UTM medium` is `mcp`. Stats API v2: `site_id` `nudger.fr`, filter
  `["is", "visit:utm_medium", ["mcp"]]`.
- Filter on the medium, not on the source. The source shown is normally `mcp`, but an assistant can
  rewrite `utm_source`: ChatGPT adds `utm_source=chatgpt.com` to its links. Its effect on a link that is
  already tagged is not verified; it could move visits between the sources `chatgpt.com` and `mcp`.
- The tags do not name the client: the category list is cached and shared by all clients. Use the
  `client` property of `MCP call` for that.
- The methodology, open data and contact links carry no tag. Merchant links (`/contrib/`) keep
  `from=/mcp/<client>` only, and are read in Kibana.

### One-time setup (owner)

Plausible shows a custom event only once its goal exists, and a property only once it is added to
the site (<https://plausible.io/docs/custom-event-goals>,
<https://plausible.io/docs/custom-props/props-dashboard>). On `https://plausible.nudger.fr`:

1. Add a website, domain `mcp.nudger.fr`. Skip the script snippet: nothing loads it.
2. In its settings, Goals, `+ Add goal`, `Custom event`: `MCP call`. Again: `MCP init`.
3. Custom Properties: `tool`, `client`, `clientName`, `outcome`, `category`, `results`, `links`,
   `clientVersion`, `edition`.
   Declare a property added later the same way, else the dashboard does not show it.
4. Optional check from the host that runs `mcp-server`, with a debug request (not recorded):

```bash
curl -s -i -X POST https://plausible.nudger.fr/api/event \
  -H 'Content-Type: application/json' -H 'User-Agent: Nudger-MCP-Server/0.1.0' \
  -H 'X-Forwarded-For: 127.0.0.1' -H 'X-Debug-Request: true' \
  -d '{"name":"MCP call","domain":"mcp.nudger.fr","url":"https://mcp.nudger.fr/debug","interactive":false}'
```

The answer (HTTP 200) gives the address Plausible uses. Plausible's docs say that it reads
`CF-Connecting-IP` before `X-Forwarded-For` and that its bot filtering drops events from data center
addresses, answering 202 with `x-plausible-dropped: 1` (<https://plausible.io/docs/bot-traffic-filtering>).
Those pages describe the cloud service; this self-hosted instance decides. If events are dropped,
`mcp.analytics.events{result=rejected}` grows and `mcp-server` logs `Plausible dropped the event` at
WARN, at most once a minute.

Then enable the events in open4goods-config, prod (last section).

### Production only

Events are sent only when `mcp.analytics.plausible.enabled` is true **and** the JVM runs with the
`prod` profile. `jvm-launch.sh` (open4goods-config) starts every Spring service with
`spring.profiles.active=nudger,<env>`, from the host's environment and not from a YAML file. So beta
cannot send, even with a copy of the prod settings, and a renamed profile stops the events instead of
mixing environments. A property such as an allowed domain would live in the same YAML file as the
domain and travel with such a copy.

## Spring Boot Admin

The instance is `open4goods-mcp-server`, once open4goods-config enables the client (last section).
Its Metrics tab lists the metrics above; pick a tag to split (for example `mcp.tool.calls`, tag
`outcome`). The actuator listens on the loopback only: Caddy proxies `/mcp` only, the internal
listener answers 404 to `/actuator`, and the rate limit leaves `/actuator` alone (SBA polls it).
On the host:

```bash
curl -s 'http://127.0.0.1:8090/actuator/metrics/mcp.tool.calls?tag=outcome:unavailable'
curl -s 'http://127.0.0.1:8090/actuator/metrics/mcp.analytics.events?tag=result:rejected'
```

Worth watching: the share of `unavailable` and `internal_error` in `mcp.tool.calls`, the p95 of
`mcp.tool.calls` per tool, `mcp.frontapi.calls` with `unavailable` or `io_error`, the `miss` share of
`cache.gets`, `overflow` or `rejected` in `mcp.analytics.events`, and `mcp.ratelimit.openai.ranges.age`
above a day (86,400): two readings in a row failed, and new ChatGPT addresses get the budget. The log says why
(`OpenAI ranges not read`, WARN).

## Kibana: clicks

Clicks on the links handed to assistants are `AffiliationClick` documents of the `affiliation-clicks`
index, with `contentPath` = `/mcp/<client>` (keyword) and the click time in `ts`
([affiliation clicks](../architecture/affiliation-clicks.md)). In Discover, KQL:

```text
contentPath : /mcp/*
```

Grouped by client (Lens: bar chart, `Top values of contentPath`), or in Dev Tools:

```json
GET affiliation-clicks/_search
{
  "size": 0,
  "query": {
    "bool": {
      "filter": [
        { "prefix": { "contentPath": "/mcp/" } },
        { "range": { "ts": { "gte": "now-30d" } } }
      ]
    }
  },
  "aggs": {
    "by_client": {
      "terms": { "field": "contentPath", "size": 20 },
      "aggs": { "by_network": { "terms": { "field": "network", "size": 10 } } }
    }
  }
}
```

## The funnel

| Step | Measure | Where |
|---|---|---|
| 1. Adoption | `MCP init` events by `clientName`; `mcp.initialize` | Plausible; SBA |
| 2. Usage | `MCP call` events by `tool`, `client`, `outcome` | Plausible |
| 3. Links handed out | `MCP call` with `links is true` | Plausible |
| 4. Visits to Nudger pages | Visits with `utm_medium` = `mcp` | Plausible, site `nudger.fr` |
| 5. Merchant clicks | `affiliation-clicks` with `contentPath : /mcp/*`, by client | Kibana |
| 6. Sales | Attributed by the networks, joined on the click reference | Affiliation reports |

Steps 2, 3 and 5 share the channel: `client` of the events is the `<client>` of `/mcp/<client>`. Step 4
has no channel, and a merchant link skips it: it goes straight to the merchant. There is no per call
join, by design, and a click does not record its edition: compare the same period. A client that drops the `?client=` of its install URL is
`autre` in both.

## Enabling (open4goods-config)

Prod, `configs/prod/mcp-server/application-active.yml`:

```yaml
spring:
  boot:
    admin:
      client:
        enabled: true
        url: https://sb-admin.nudger.fr
        username: o4g
        # password: config tree (O4G_SBA_PASSWORD), docs/operations/prod-service-secrets.md

mcp:
  analytics:
    plausible:
      enabled: true
      # Defaults, shown for clarity: host https://plausible.nudger.fr, domain mcp.nudger.fr.
```

Beta, `configs/beta/mcp-server/application-active.yml`: the Spring Boot Admin block only, with
`url: https://beta.sb-admin.nudger.fr`. No `mcp.analytics` block (it would be ignored anyway).

`O4G_SBA_PASSWORD` reaches `mcp-server` at its next render (deploy, release or
`serviceSecrets.yml`). Until then, or without the block, the client stays off.
