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
   `readOnlyHint` and a title. Names are English identifiers, texts are French.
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
- Directory listing (Claude, ChatGPT) waits for the attribution measure on custom
  connectors, then for the directories' review.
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
