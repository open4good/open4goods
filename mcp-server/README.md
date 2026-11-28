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
| `mcp.rate-limit.requests-per-minute` | | `300` | MCP requests per minute and per client address |
| `mcp.rate-limit.global-requests-per-minute` | | `1200` | MCP requests per minute for all clients, protects front-api |
| `mcp.rate-limit.cloudflare-ranges` | | Cloudflare ranges | Edges whose `CF-Connecting-IP` is trusted |
| `mcp.default-results` / `mcp.max-results` | | `5` / `10` | Products per search |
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
