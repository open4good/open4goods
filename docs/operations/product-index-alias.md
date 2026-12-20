# Products index alias `products` (ADR 0026, lot 1)

This runbook puts the alias `products` over the products index
`products-moustik` on beta then prod, then switches the applications to it.
It is the prerequisite of every later lot of
[ADR 0026](../adr/0026-product-indexes-global-and-per-vertical.md): the clean
reindex (lot 6) swaps the alias to a new concrete index, so every application
must read and write the alias by then.

## What the code does (GOU-4647)

- The products index of every application (`api`, `front-api`, `ui`) is the
  Spring property `product-index.name`, default the alias `products`
  (`Product.INDEX_ALIAS`, step 5, GOU-4677; `products-moustik`,
  `Product.DEFAULT_REPO`, before). `@Document` resolves it; `ProductRepository`
  (`currentIndex()`, `mainIndexName()`), the backfill engine and the price
  expiry sweep read it from there. Nothing else names the index.
- The alias and the concrete index hold the same documents: an application on
  `products` and another on `products-moustik` see the same data. The only
  order constraint is **alias before switch**.
- `api` startup (`ProductIndexMappingRunner`) creates the index only under the
  name `products-moustik`. Under `products` (the default) and no alias, it logs
  `alias products absent` three times, then `failed after 3 attempts`, and does
  not create an empty index `products`. It reads and raises
  `index.mapping.total_fields.limit` on each concrete index behind the alias.
- The Elasticsearch roles of `scripts/deploy/infra-secrets-remote.sh` name
  `products*` (`ops_readonly`, `agents_readonly`, `ops_index_admin`): the alias,
  `products-moustik` and the indexes of later lots. The applications connect as
  `elastic` and need no role change.

## Order

Each step is additive and invisible to users until step 5. Production steps
follow the usual production approval.

| Step | Where | Who | Action |
|---|---|---|---|
| 1 | beta | Ops | Roles `products*` |
| 2 | beta | Ops | Alias `products` |
| 3 | prod | Ops | Roles `products*` |
| 4 | prod | Ops | Alias `products` |
| 5 | beta, then prod | Dev, release train | Default of `product-index.name` set to `products` (GOU-4677) |

Steps 1 and 3 need the commit of GOU-4647 on the default branch (the roles are
rendered from it). Step 5 starts only when step 4 is checked.

Status (2026-12-20): steps 1 to 4 done on beta and prod (GOU-4676: alias
`products` → `products-moustik`, same count, no concrete index `products`).
Step 5 is GOU-4677: the code is switched; the checks below follow each
deployment.

### 1 and 3. Roles `products*`

Re-apply the three Elasticsearch accounts. The `apply` mode puts the role and
sets the user password to the secret already in the GitHub Environment: it is
not a rotation, the password does not change.

```bash
for target in es-ops-readonly es-agents-readonly es-ops-index-admin; do
  gh workflow run infraSecrets.yml -f env=<beta|prod> -f target=$target -f mode=test
done
# Each run green, then:
for target in es-ops-readonly es-agents-readonly es-ops-index-admin; do
  gh workflow run infraSecrets.yml -f env=<beta|prod> -f target=$target -f mode=apply
done
```

Check: each `apply` log has `role ... set (... products* ...)` and
`GET _security/_authenticate answers as ...`. Then, with the Ops account:

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc -H 'Content-Type: application/json' \
  http://<es>:9200/_security/user/_has_privileges \
  -d '{"index":[{"names":["products","products-moustik"],"privileges":["read"]}]}'
```

Expected: `"has_all_requested": true`.

Rollback: revert the role change in the script, then `apply` again.

### 2 and 4. Alias `products`

Before: no index or alias named `products` exists.

```bash
curl -s -o /dev/null -w '%{http_code}\n' -K /etc/open4goods/ops-es-readonly.curlrc \
  http://<es>:9200/_alias/products
# Expected: 404. A 200 means the alias is already there: check its target and skip.
curl -s -K /etc/open4goods/ops-es-readonly.curlrc 'http://<es>:9200/_cat/indices/products?h=index'
# Expected: index_not_found_exception. A concrete index `products` must be investigated first.
```

Create it, with the index admin account (`manage` on `products*` covers the
index and the alias name):

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST http://<es>:9200/_aliases \
  -d '{"actions":[{"add":{"index":"products-moustik","alias":"products"}}]}'
# Expected: {"acknowledged":true,...}
```

Check:

```bash
curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/_alias/products
# Expected: {"products-moustik":{"aliases":{"products":{}}}}
curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/products/_count
curl -s -K /etc/open4goods/ops-es-readonly.curlrc http://<es>:9200/products-moustik/_count
# Expected: the same count.
```

Rollback (only while no application is on the alias):

```bash
curl -s -K /etc/open4goods/ops-es-index-admin.curlrc -H 'Content-Type: application/json' \
  -X POST http://<es>:9200/_aliases \
  -d '{"actions":[{"remove":{"index":"products-moustik","alias":"products"}}]}'
```

### 5. Switch the applications

A Dev PR (GOU-4677) changes the default of `product-index.name` in `Product`
from `DEFAULT_REPO` to `INDEX_ALIAS`; the release train deploys it on beta, then on
prod after the beta checks. On each environment, after the deployment:

- `api` log: `Products index mapping: index products, action MAPPING_UPDATED`,
  not `alias products absent`.
- No concrete index `products`: `GET _cat/indices/products?h=index` answers
  `index_not_found_exception` and `GET _cat/aliases/products?h=alias,index`
  lists `products products-moustik`. A concrete index `products` means a write
  reached Elasticsearch before the alias (auto-created index): stop the
  ingestion, roll back, and investigate before going on.
- Reads: a product page, a category page and the search answer as before.
- Writes: `GET products/_count` keeps growing with ingestion, and the last
  nightly batch logs no indexation rejection.

Rollback: revert the switch PR. Until lot 6, `products-moustik` stays the
concrete index, so the former name works again at once.

## Related

- [Products index mapping at startup](product-index-mapping.md)
- [Infra secrets rotation](infra-secrets-rotation.md) (the three accounts)
- [Elasticsearch read access](elasticsearch-read-access.md)
