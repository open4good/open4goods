# mcp-server

Public MCP server of Nudger: eco product tools for AI assistants. Read-only, anonymous,
French content. Design and rules: [ADR 0022](../docs/adr/0022-public-mcp-server.md).

## Tools

| Tool | What it answers |
|---|---|
| `list_categories` | Categories that carry an ImpactScore, with their sub-categories. Call it first. |
| `search_products` | Products of a category ranked by ImpactScore (or price), or a site-wide text search. Optional `subcategoryId`, technical `filters`, `minImpactScore`, `activeOffersOnly`, `includeLinks` |
| `get_category_stats` | Counts, new price quartiles and ImpactScore histogram of a category or sub-category |
| `list_category_filters` | Technical filters of a category (key, name, type, unit, observed bounds or values) |
| `get_product` | ImpactScore and criteria, EPREL energy class, technical attributes, new and used offers, price trend |
| `compare_products` | 2 or 3 products side by side, best rated when same category |
| `find_used_alternatives` | Used and refurbished offers of a product, saving against new |
| `price_advice` | Current price against history, upcoming commercial events |
| `explain_impact_score` | Methodology, criteria weights and position levels of a category |

Every merchant link is a `/contrib/` link of the public site with
`from=/mcp/<client>`, so the click is tracked by front-api like any site click.
`search_products` with `includeLinks=false` returns no link at all (offers keep merchant and price).

### Where the figures come from

| Tool, field | front-api source | Exact? |
|---|---|---|
| `get_category_stats.productsCount` | `GET /stats/categories`, `totalProducts - excludedProducts` (category only) | yes |
| `withActiveOffersCount`, `newPrice.newOfferProductsCount` | total and `price.conditions` aggregation of `POST /products` (front-api lists products with a recent offer, not excluded) | yes |
| `ratedCount`, `impactScore` (category) | `GET /category/{id}/impact-score-stats` (ratedCount, 10 bands of 2, median) | yes, front-api's median |
| `ratedCount`, `impactScore` (sub-category) | `POST /products` with `impactScoreMeta.status=RATED` (and the current methodology), histogram aggregation; median read at its rank | yes |
| `newPrice.min` / `max` | bounds of a range aggregation on `price.minPrice.price`, products whose cheapest offer is new | yes |
| `newPrice.p25` / `median` / `p75` | best active new offer of the product at the nearest rank of a price-sorted `POST /products` | yes; interpolated from a histogram (`approximate: true`) beyond 20000 products |
| `list_category_filters` | indexed attributes of `GET /products/fields/filters/{id}`, then the other typed attributes of `GET /category/{id}` `attributesConfig`, plus the brand; bounds and values from aggregations of `POST /products` (filters without any value left out) | yes |
| `get_product.attributes` | `attributes.indexedAttributes`, named and ordered by `GET /category/{id}` `attributesConfig` | yes |

`newPrice` leaves out the products whose cheapest offer is used: the index keeps the cheapest offer of
any condition only. A sub-category applies its `activatedFilters` exactly as its page does.

## Run locally

front-api must run on `localhost:8082` (see the root README, "Running Locally").

```bash
mvn -pl mcp-server -am -DskipTests package
MCP_SHARED_TOKEN=<frontend shared token> java -jar mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar
```

The server listens on port `8090`, endpoint `http://localhost:8090/mcp`. Without front-api it
still starts and lists its tools; tool calls then answer "Nudger est momentanément
indisponible".

Inspect it with the MCP Inspector:

```bash
npx @modelcontextprotocol/inspector
```

Then choose "Streamable HTTP" and the URL `http://localhost:8090/mcp?client=claude`.

## Configuration

| Property | Environment | Default | Role |
|---|---|---|---|
| `mcp.front-api-url` | `MCP_FRONT_API_URL` | `http://localhost:8082` | front-api base URL |
| `mcp.shared-token` | `MCP_SHARED_TOKEN` | empty | Sent as `X-Shared-Token`; never committed |
| `mcp.site-base-url` | `MCP_SITE_BASE_URL` | `https://nudger.fr` | Base of every link handed to agents |
| `mcp.known-clients` | | `claude, chatgpt, ...` | Accepted `client` slugs, others become `autre` |
| `mcp.rate-limit.requests-per-minute` | | `300` | MCP requests per minute and per client address |
| `mcp.rate-limit.global-requests-per-minute` | | `1200` | MCP requests per minute for all clients, protects front-api |
| `mcp.rate-limit.cloudflare-ranges` | | Cloudflare ranges | Edges whose `CF-Connecting-IP` is trusted |
| `mcp.default-results` / `mcp.max-results` | | `5` / `20` | Products per search |
| `mcp.internal-listener.enabled` | | `false` | Starts a second listener, same `/mcp` endpoint and tools, not throttled |
| `mcp.internal-listener.address` | | `127.0.0.1` | IP literal the internal listener binds to |
| `mcp.internal-listener.port` | | `8095` | Fixed port of the internal listener, different from `server.port` |

The internal listener is for trusted internal agents only (the Question pages agent, ADR 0023).
`RateLimitFilter` skips the requests whose local port is `mcp.internal-listener.port`; the public
port keeps both limits.

## Install URL per client

Give each client its own URL so its clicks can be told apart:
`https://<host>/mcp?client=claude`, `...?client=chatgpt`, and so on. A missing or unknown
value is recorded as `/mcp/autre`.

## Deployment

| | Beta | Prod |
|---|---|---|
| Public URL | `https://beta.mcp.nudger.fr/mcp` | `https://mcp.nudger.fr/mcp` |
| JVM | `127.0.0.1:8090`, unit `nudger-jvm@mcp-server` | same |
| Config | open4goods-config `configs/beta/mcp-server/application-active.yml` | `configs/prod/...` |
| Token | `O4G_MACHINE_TOKEN` of the `beta` environment, tree `mcp.shared-token` | `prod` environment |

- The JAR ships with the backend: `testAndPublishBeta.yml` on every merge, `releaseDeployProd.yml` at a release.
  `publish-jars.sh` restarts it after front-api; it skips the service while `latest/mcp-server-latest.jar` is absent.
- `O4G_MACHINE_TOKEN` is a coupled secret: rotate it with `serviceSecrets.yml service=all`.
- Internal listener: off by default, see below. Caddy never proxies it.
- Health: `curl -s http://127.0.0.1:8090/actuator/health` on the host. Logs:
  `/opt/open4goods/logs/nohup-mcp-server.log`.
- Smoke test from anywhere:

```bash
curl -s -X POST 'https://mcp.nudger.fr/mcp?client=autre' -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### Internal listener

Not enabled in beta nor prod yet. To open it to the Question pages agent, enable it in
open4goods-config, bound to the agent runner's Docker network gateway, and allow its port from
that network only in the host firewall (fleet). Never add it to Caddy. The agent then calls
`http://<gateway>:8095/mcp?client=<slug>`.

```yaml
# configs/<env>/mcp-server/application-active.yml (sketch, values to be decided)
# mcp:
#   internal-listener:
#     enabled: true
#     address: "<Docker network gateway of the agent runner>"
#     port: 8095
```
