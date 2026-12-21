# Elasticsearch read access: which account reads which cluster

Beta and prod each run their own Elasticsearch cluster, with the same index names
(`products`, `affiliation-clicks`...). An index name never says which environment
it holds: check the target first. Accounts and roles:
[infrastructure secrets runbook](infra-secrets-rotation.md) (`es-ops-readonly`,
`es-agents-readonly`). Checked on 2026-12-04 (GOU-3535); beta target of the connector
in service since 2026-12-09 (GOU-3878).

| Account | Used by | Cluster read | How |
|---|---|---|---|
| `agents_readonly` (connection "Elasticsearch lecture") | CTO, Dev, QA (both targets), Growth (prod only) | **beta or prod**, chosen by the mandatory `target` argument of each call (`paperclip-es-readonly` service of 1box) | MCP connector |
| `ops_readonly` on `nudger-prod` | Ops | prod | `server_exec` on `nudger-prod`, `curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://127.0.0.1:9200/...` |
| `ops_readonly` on `nudger-beta` | Ops | beta | same command, on `nudger-beta` |

Each api writes to the cluster of its own host: the beta api to the beta cluster, the prod
api to the prod cluster. `agents_readonly` exists on both clusters, with the same role
(D181, GOU-3649); its role covers `products*`.

## Which index to read: the alias `products`

The applications read and write the alias `products`, never a concrete index name. The
concrete index behind it changes at each clean reindex
([product-index-reindex.md](product-index-reindex.md), step 7): `products-moustik` until the
first one, then a dated index (`products-20261221` on beta since 2026-12-21 13:44 UTC). A read
of a concrete name that is no longer behind the alias reads a frozen copy: on beta,
`products-moustik` stopped changing on 2026-12-21 at 08:11 UTC.

- Read `products`. `list_indices` shows, for each alias, the concrete index behind it.
- The connector allows the alias `products` once the change of GOU-4824 in the
  `es-readonly` service of 1box is deployed. Until then it refuses `products`
  (`index not allowed`): on beta, use the beta site, the beta api or Ops
  (`ops_readonly` on `nudger-beta`) for current product data; in prod, `products-moustik`
  is still the index behind `products` until the prod reindex.

## Which access for which check

- **Prod data** (catalogue size, a product as users see it, clicks): the connector,
  `target: prod`.
- **Acceptance of a change deployed on beta and not yet released** (new exclusion, new
  field, reindex, batch result): the connector with `target: beta`, or Ops
  (`ops_readonly` on `nudger-beta`), or the beta site or the beta api.
- State the cluster in every proof: "prod (connector)", "beta (connector)" or
  "beta (ops_readonly)".

Quick check of the cluster read: the TV count of `products-moustik` differs between the two
(on 2026-12-04: 13,641 in prod, 6,288 in beta).
