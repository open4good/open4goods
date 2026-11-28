# mcp-server

Public MCP server of Nudger: eco product tools for AI assistants. Read-only, anonymous,
French content. Design and rules: [ADR 0022](../docs/adr/0022-public-mcp-server.md).

## Tools

| Tool | What it answers |
|---|---|
| `list_categories` | Categories that carry an ImpactScore. Call it first. |
| `search_products` | Products of a category ranked by ImpactScore (or price), or a site-wide text search |
| `get_product` | ImpactScore and criteria, EPREL energy class, new and used offers, price trend |
| `compare_products` | 2 or 3 products side by side, best rated when same category |
| `find_used_alternatives` | Used and refurbished offers of a product, saving against new |
| `price_advice` | Current price against history, upcoming commercial events |
| `explain_impact_score` | Methodology, criteria weights and position levels of a category |

Every merchant link is a `/contrib/` link of the public site with
`from=/mcp/<client>`, so the click is tracked by front-api like any site click.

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
| `mcp.rate-limit.requests-per-minute` | | `60` | MCP requests per minute and per client IP |
| `mcp.default-results` / `mcp.max-results` | | `5` / `10` | Products per search |

## Install URL per client

Give each client its own URL so its clicks can be told apart:
`https://<host>/mcp?client=claude`, `...?client=chatgpt`, and so on. A missing or unknown
value is recorded as `/mcp/autre`.
