# Elasticsearch read access: which account reads which cluster

Beta and prod each run their own Elasticsearch cluster, with the same index names
(`products-moustik`, `affiliation-clicks`...). An index name never says which environment
it holds: check the account first. Accounts and roles:
[infrastructure secrets runbook](infra-secrets-rotation.md) (`es-ops-readonly`,
`es-agents-readonly`). Checked on 2026-12-04 (GOU-3535).

| Account | Used by | Cluster read | How |
|---|---|---|---|
| `agents_readonly` (connection "Elasticsearch lecture") | CTO, Dev, QA, Growth | **prod only** (NUDGER-PROD, `ES_READONLY_URL` of the `paperclip-es-readonly` service of 1box, Tailscale address of NUDGER-PROD) | MCP connector |
| `ops_readonly` on `nudger-prod` | Ops | prod | `server_exec` on `nudger-prod`, `curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://127.0.0.1:9200/...` |
| `ops_readonly` on `nudger-beta` | Ops | beta | same command, on `nudger-beta` |

Each api writes to the cluster of its own host: the beta api to the beta cluster, the prod
api to the prod cluster. `agents_readonly` exists on prod only, by design (D160): the
infra secrets workflow refuses `es-agents-readonly` on beta.

## Which access for which check

- **Prod data** (catalogue size, a product as users see it, clicks): the connector.
- **Acceptance of a change deployed on beta and not yet released** (new exclusion, new
  field, reindex, batch result): the connector shows the **old** prod data and is not
  proof. Ask Ops for a beta read (`ops_readonly` on `nudger-beta`), or check through the
  beta site or the beta api.
- State the cluster in every proof: "prod (connector)" or "beta (ops_readonly)".

Quick check of the cluster read: the TV count of `products-moustik` differs between the two
(on 2026-12-04: 13,641 in prod, 6,288 in beta).

## A beta connector for the agents

There is none. Adding one needs: an `es-agents-readonly` target allowed on beta (PR on
open4goods, workflow `infraSecrets.yml` and `infra-secrets-remote.sh`), its secret in the
`beta` GitHub Environment (Access), a second read-only service on 1box pointing at the
beta cluster (PR on open4good/fleet) and a new Paperclip connection (Goulven). Each step is
a credential campaign: see the `credential-rotation` skill.
