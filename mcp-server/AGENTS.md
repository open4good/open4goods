# mcp-server - AGENTS Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)
> Design and rules: [ADR 0022](../docs/adr/0022-public-mcp-server.md).

## Layout

| Package | Role |
|---|---|
| `tool` | `@McpTool` methods, the agent-facing equivalent of controllers (`NudgerTools`) |
| `service` | Tool logic (`EcoProductService`), views, links, client channel |
| `client` | front-api HTTP client and its JSON subset (`FrontApiDtos`) |
| `dto` | Tool results returned to agents (`ToolResults`): the public contract |
| `config` | Transport, HTTP client, throttling, `config.yml` properties |

Layering: `tool -> service -> client`.

## Rules

- Read front-api over HTTP only. Never add a dependency on an open4goods internal module,
  Elasticsearch or a database.
- Never map `compensation`, and never hand out a raw merchant URL. Links are
  `LinkService.offerLink` only (`/contrib/<token>?from=/mcp/<client>`): the stored
  `affiliationToken`, else the offer `url` only when it is front-api's `/contrib/` path, as the
  site does (`resolveOfferHref`). The token is already URL-encoded and is appended as is.
- Rank by ImpactScore or price only. A product that is not rated
  (`ImpactScoreView.rated == false`) is never ranked as an eco choice.
- Never log tool arguments that hold user text (`query`). Log the tool name and the GTIN or
  category.
- Tool results that hold merchant links carry `EcoProductService.DISCLOSURE`.
- Every tool declares `readOnlyHint = true` and a French title. A tool that writes (alerts)
  needs OAuth first: amend ADR 0022.
- Never expose `impactScoreConfig.yamlPrompt` nor `aiJsonResponse`.
- front-api does not validate filter fields. A filter sent to it comes from a fixed field of the
  code, a sub-category's `activatedFilters` or a `CategoryFilterService` key (indexed attributes and
  brand). Never pass an agent-given field through (`excludedCauses` would show moderated products).
- Filters and `minImpactScore` narrow a list; they never change its order.
- Every `@Cacheable` name is listed in `spring.cache.cache-names` (`McpServerApplicationTest` checks it).
- A change to an order seen by agents updates
  [ranking and listing disclosure](../docs/business/ranking-and-listing-disclosure.md).

## Build and test

```bash
mvn -o -pl mcp-server verify
```

Tests use `MockRestServiceServer` with front-api payloads in
`src/test/resources/fixtures/`. They are hand-written from the front-api contract (generated
client models, `ProductMappingService`), not captured responses. When front-api changes a
field the tools read, update the fixture in the same pull request and check the tool against
beta.
