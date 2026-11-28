# MCP server usage: Plausible, Spring Boot Admin, Kibana

How to read the usage of the public Nudger MCP server (`mcp-server`), what is measured and what is
never collected. Rules: [ADR 0022](../adr/0022-public-mcp-server.md), amendment of 2026-11-28.
Code: `ObservedServerTransport`, `McpUsageRecorder`, `PlausibleEventSender` and
`FrontApiMetricsInterceptor` in `mcp-server`.

| Question | Where | Source |
|---|---|---|
| Which assistants connect, and which tools they use | Plausible, site `nudger.fr`, goals `MCP init` and `MCP call` | Events API, sent by `mcp-server` |
| Errors, latency, front-api load | Spring Boot Admin, `open4goods-mcp-server` instance, Metrics | Micrometer |
| Clicks on the links handed to assistants | Kibana, index `affiliation-clicks` | front-api `/contrib/` redirect |

## What is measured

### `MCP call`: one event per `tools/call`

| Property | Values |
|---|---|
| `tool` | Name of a registered tool, else `unknown` |
| `client` | Install channel, the `?client=` value of the URL: `mcp.known-clients` or `autre` |
| `clientName` | Client family read from the `User-Agent` header: `claude`, `chatgpt`, `mistral`, `gemini`, `copilot`, `cursor`, `vscode`, `codex`, `inspector` (MCP Inspector, tests) or `other` |
| `outcome` | `ok`; `tool_error` (invalid input, unknown product or tool); `frontapi_error` (front-api unreachable, unavailable or refusing the token during the call) |
| `category` | Covered category of the result (`washing-machine`...), `uncovered` for a category Nudger does not cover, absent otherwise |
| `results` | Count bucket: `0`, `1`, `2-5`, `6-10`, `11-20`, `>20` (products, categories, filters or used offers; `1` for a single answer) |
| `links` | `true` when the result holds at least one `/contrib/` merchant link |
| `latency` | `<200ms`, `200ms-1s`, `1-5s`, `>5s` |
| `frontApiCalls` | front-api HTTP calls made by the call, `0` to `9`, then `10+` (cache hits make none) |

The stateless transport has no session: a `tools/call` does not know the `clientInfo` of an earlier
`initialize`, so `clientName` comes from the `User-Agent` there.

### `MCP init`: one event per `initialize`

| Property | Values |
|---|---|
| `clientName` | Family of `clientInfo.name`, same list as above |
| `clientVersion` | `clientInfo.version`, letters, digits and `.+-` only, 32 characters at most, else `unknown` |
| `client` | Install channel, as above |

### Never collected

- No tool argument: not the text typed by the user (`query`), no GTIN, no filter, not the raw
  `categoryId` (an unknown category is echoed in some results: it becomes `uncovered`).
- No address of the client, no raw `User-Agent`, no raw `clientInfo`: only the families above.
- No content of a result: only the counts and flags above.
- Metric tags take values from closed lists only.

### Micrometer metrics

| Metric | Type | Tags |
|---|---|---|
| `mcp.tool.calls` | Timer (percentiles 0.5 and 0.95) | `tool`, `channel`, `outcome` |
| `mcp.frontapi.calls` | Timer (percentiles 0.5 and 0.95), until the response headers | `operation` (`product`, `searchProducts`, `categories`..., `other`), `outcome` (`ok`, `not_found`, `bad_request`, `auth_error`, `unavailable`, `io_error`) |
| `mcp.tool.frontapi.calls` | Distribution summary | `tool` |
| `mcp.initialize` | Counter | `client_name` (families above) |
| `mcp.analytics.events` | Counter | `result`: `sent`, `rejected` (Plausible answered `x-plausible-dropped: 1`), `failed`, `overflow` (queue full, event dropped) |
| `cache.gets` | Counter (Caffeine stats) | `cache`, `result` (`hit`, `miss`) |

Every metric also carries `service=mcp-server`. Rate limiting (429) and the front-api bulkhead are not
measured yet: they come after the hardening of the module.

## Plausible

Usage events go to the existing site of nudger.fr (`https://plausible.nudger.fr`, domain
`nudger.fr`, as the frontend's `nuxt.config.ts`), through the Events API
(`POST /api/event`, <https://plausible.io/docs/events-api>).

### Keeping the site's figures clean

- **One visitor a day.** Plausible counts unique visitors with a daily hash of the IP address and
  the User-Agent; the hostname of the event URL takes part too
  (<https://plausible.io/docs/metrics-definitions>, <https://plausible.io/docs/events-api>, "How
  server-side events are attributed"). Every MCP event carries the same
  `User-Agent: Nudger-MCP-Server/<version>`, the same `X-Forwarded-For: 127.0.0.1` and the same
  hostname, so all MCP calls of a day are one visitor, whoever calls. It is not one visit: a visit
  ends when no event comes for 30 minutes, so the visit count of that visitor grows with the gaps
  between calls.
- **No bounce.** Events are sent with `interactive: false`: they do not count in the bounce rate.
- **A prefix of their own.** Event URLs are `https://nudger.fr/mcp-server/<tool>` and
  `https://nudger.fr/mcp-server/initialize`. No page of the site uses `/mcp-server/`. To see the site
  without MCP, filter `Page` `does not contain` `/mcp-server/` (save it as a segment where the
  instance offers segments). Never put `/mcp-server/*` in Shields: a shield drops the events at
  ingestion, it does not filter them.
- **Unverified until checked once.** Plausible's docs say that it reads `CF-Connecting-IP` before
  `X-Forwarded-For`, and that its bot filtering drops events coming from a data center address,
  answering HTTP 202 with `x-plausible-dropped: 1` (<https://plausible.io/docs/events-api>,
  <https://plausible.io/docs/bot-traffic-filtering>). These pages describe Plausible's cloud
  service; plausible.nudger.fr is self-hosted, so this instance decides. If a proxy in front of it
  replaces the constant address by the server's own, all MCP events are still one visitor a day,
  but they may be dropped: `mcp.analytics.events{result=rejected}` then grows and `mcp-server` logs
  `Plausible dropped the event` at WARN, at most once a minute. Check once, from the host that runs
  `mcp-server`, with a debug request (not recorded by Plausible):

```bash
curl -s -i -X POST https://plausible.nudger.fr/api/event \
  -H 'Content-Type: application/json' -H 'User-Agent: Nudger-MCP-Server/0.1.0' \
  -H 'X-Forwarded-For: 127.0.0.1' -H 'X-Debug-Request: true' \
  -d '{"name":"MCP call","domain":"nudger.fr","url":"https://nudger.fr/mcp-server/debug","interactive":false}'
```

The answer (HTTP 200) gives the address Plausible will use. `127.0.0.1` means the constant header
arrives. Any other address means a proxy replaced it: watch `rejected` after enabling.

### One-time setup (owner)

Plausible shows a custom event only once its goal exists, and a property only once it is added to
the site (<https://plausible.io/docs/custom-event-goals>,
<https://plausible.io/docs/custom-props/props-dashboard>). In the site settings of `nudger.fr`:

1. Goals, `+ Add goal`, `Custom event`: `MCP call`. Again: `MCP init`.
2. Custom Properties: `tool`, `client`, `clientName`, `outcome`, `category`, `results`, `links`,
   `latency`, `frontApiCalls`, `clientVersion`.
3. Run the debug request above.

Then enable the events in open4goods-config, prod only (next section). Beta must not send: its
`mcp.site-base-url` is `https://beta.nudger.fr`, and the server refuses a domain that is not that host.

### Reading

- Dashboard of `nudger.fr`, Goal Conversions: `MCP call` and `MCP init`. Click a goal, then a
  property (`tool`, `client`, `clientName`, `outcome`...) for its breakdown.
- Filters combine: `Goal is MCP call` and `outcome is frontapi_error` gives the calls that front-api
  failed; `links is true` the calls that handed out merchant links.
- Stats API v2 (`POST /api/v2/query`), calls per tool over 7 days:

```json
{
  "site_id": "nudger.fr",
  "metrics": ["events"],
  "date_range": "7d",
  "dimensions": ["event:props:tool"],
  "filters": [["is", "event:goal", ["MCP call"]]]
}
```

## Spring Boot Admin

The instance is `open4goods-mcp-server`, once open4goods-config enables the client (next section).
Its Metrics tab lists the metrics above; pick a tag to split (for example `mcp.tool.calls`, tag
`outcome`). The actuator listens on the loopback only: Caddy proxies `/mcp` only, and the internal
listener answers 404 to `/actuator`. On the host:

```bash
curl -s 'http://127.0.0.1:8090/actuator/metrics/mcp.tool.calls?tag=outcome:frontapi_error'
curl -s 'http://127.0.0.1:8090/actuator/metrics/mcp.analytics.events?tag=result:rejected'
```

Worth watching: the share of `tool_error` and `frontapi_error` in `mcp.tool.calls`, the p95 of
`mcp.tool.calls` per tool, `mcp.frontapi.calls` with `unavailable` or `io_error`, the `miss` share of
`cache.gets`, and `overflow` or `rejected` in `mcp.analytics.events`.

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
| 4. Clicks | `affiliation-clicks` with `contentPath : /mcp/*`, by client | Kibana |
| 5. Sales | Attributed by the networks, joined on the click reference | Affiliation reports |

Steps 2 to 4 share the channel: `client` of the events is the `<client>` of `/mcp/<client>`. There is
no per call join, by design: compare the same period. A client that drops the `?client=` of its
install URL is `autre` in both.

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
      host: https://plausible.nudger.fr
      domain: nudger.fr
```

Beta, `configs/beta/mcp-server/application-active.yml`: the Spring Boot Admin block only, with
`url: https://beta.sb-admin.nudger.fr`. No `mcp.analytics` block.

`O4G_SBA_PASSWORD` reaches `mcp-server` at its next render (deploy, release or
`serviceSecrets.yml`). Until then, or without the block, the client stays off.
