# Service secrets, beta and prod (render + restart)

Context: decision D140 (2026-10-22), ADR-0006, GOU-932 / GOU-933, GOU-957,
GOU-1014, GOU-1041, GOU-1412, GOU-1694 (credentials campaign GOU-1038).
Service secrets move from `open4goods-config` to the `beta` and `prod` GitHub
Environments of `open4good/open4goods` as they are rotated. A rotated secret is
rendered onto the host, and its services restarted, by the dispatchable
`serviceSecrets.yml`, without a deploy. The deploy workflows render the same
files with the same definition.

This document never lists secret values, key ids or fingerprints.

## Single definition

`scripts/deploy/render-service-secrets.sh [--if-present] [--source] <check|apply> <env> <service>`
(`env`: `beta` or `prod`; `service`: `api`, `ui`, `front-api`, `mcp-server`, `admin`,
`frontend` or `infra`) holds one table, service -> GitHub secret ->
target, documented at the top of the script. Every workflow that renders
secrets calls it:

| Workflow                 | Environment | Services                                   | Steps                                                                 |
| ------------------------ | ----------- | ------------------------------------------ | --------------------------------------------------------------------- |
| `serviceSecrets.yml`     | input       | input (`all` or one)                       | check, host check, then with `mode=apply`: render and restart         |
| `testAndPublishBeta.yml` | `beta`      | admin, api, front-api, mcp-server, ui      | `--if-present apply`, before "Publish Applications"                   |
| `frontend-ci.yml`        | `beta`      | frontend                                   | `--if-present apply`, before "Publish frontend"                       |
| `releaseDeployProd.yml`  | `prod`      | all (check); Spring services, frontend     | `--if-present check` in every mode; `apply` in `mode=release` only    |
| `infraSecrets.yml`       | input       | the target's consumers                     | `--source apply`, between the change at the source and the restart    |

Rows whose need is `source` hold a password that must first be changed at its
source (Elasticsearch) or a key of the compose infrastructure: only
`--source` renders them, and it renders nothing else. Deploys and
`serviceSecrets.yml` never do, so a value written in the Environment before
the source accepts it cannot break a service at the next deploy. Procedure:
[Infrastructure secrets](infra-secrets-rotation.md).

The release runs the script of the commit the workflow runs from (sparse
checkout into `deploy-tools/`), whatever ref it deploys: the table always
matches the secrets the workflow maps, and the rendered files only depend on
Spring Boot, not on the JAR.

### Kinds of target

- **Config tree** (`tree`, `tree-sa`): one file per Spring property,
  `/etc/open4goods/secrets/<host service>/<property>`, holding the exact value
  (no trailing newline), mode 600, directory 700 when new. Any value works:
  JSON, quotes, spaces, newlines. Every apply of a Spring service writes
  `SPRING_CONFIG_IMPORT=optional:configtree:/etc/open4goods/secrets/<host service>/`
  in `/etc/open4goods/<host service>.env`, which `jvm-launch.sh` sources
  before it starts the JVM. The import is optional: an empty or missing tree
  is a no-op. It is written even when no tree secret is set: each JVM now
  gets the environment of its own launcher (a systemd unit, or a
  `jvm-launch.sh` process started by `publish-jars.sh`), but before GOU-1912
  `publish-jars.sh` sourced every service's env file in the same shell during
  a rolling restart, and a service without its own line inherited the import
  of the service started before it. `tree-sa` values must also be a Google service account JSON key.
- **Env line** (`env`, `digits`): `KEY=<value>` in the service's env file.
  The value must match `[A-Za-z0-9/._-]` (digits only for `digits`), because
  the file is sourced by `jvm-launch.sh` or read as a docker compose
  `env_file`. Used for the existing `api.env` lines and for the frontend.
- **File and path line** (`path-sa`): `API_GOOGLE_API_JSON` is written to
  `/etc/open4goods/secrets/metriks-gsc.json`, and
  `METRIKS_GSC_SERVICE_ACCOUNT_PATH` points `api` at it (GOU-933).

Host services and files: `api`, `ui`, `front-api` and `mcp-server` keep their
name; `admin` runs as `sbadmin` (`/etc/open4goods/sbadmin.env`,
`/etc/open4goods/secrets/sbadmin/`); the frontend reads
`/etc/open4goods/frontend.env` (GOU-1694). Every rendered file lives under
`/etc/open4goods/`, which no `open4goods-config` deploy writes, so a config
deploy, whenever it runs, keeps them.

### Frontend env file

`docker-compose.frontend.yml` (owned by `open4goods-config`) gives
`frontend-ssr-blue` and `frontend-ssr-green` two `env_file`s:
`/opt/open4goods/config/<env>/frontend/.env` (from `configs/<env>/frontend/`,
rewritten by every config deploy), then `/etc/open4goods/frontend.env` (this
script, mode 600). The second one is read last, so its values win, and it is
optional (`required: false`, docker compose 2.24 or later) until its first
render. `publish-frontend.sh` checks front-api against the machine token of
that file when it holds one, otherwise against the `.env` one.

`apply` for the frontend first checks over SSH that
`/opt/open4goods/latest/<env>/docker-compose.frontend.yml`, the compose file
`publish-frontend.sh` copies, reads `/etc/open4goods/frontend.env`. Otherwise
it fails before writing anything: the next publish would start the container
without the secrets.

Migration order, without downtime (GOU-1694):

1. `open4goods-config` adds the optional second `env_file` and the
   `publish-frontend.sh` token check, then is deployed (beta: on merge; prod:
   a `Deploy Configuration` dispatch). Nothing changes yet: the file does
   not exist, the container keeps the `.env` values.
2. `open4goods` renders into `/etc/open4goods/frontend.env` from its next
   frontend deploy (`frontend-ci.yml` on beta, the release on prod, or
   `serviceSecrets.yml service=frontend`). Deploy step 1 on an environment
   before this step runs there: the script refuses to render otherwise.
3. The `NUXT_GOOGLE_OAUTH_CLIENT_*`, `NUXT_MACHINE_TOKEN`, `MACHINE_TOKEN`
   and `FRONT_SECURITY_JWT_SECRET` lines left in
   `config/<env>/frontend/.env` by earlier renders are overridden, and the
   next config deploy removes them. They must not be added to
   `configs/<env>/frontend/.env` in `open4goods-config`.

### Precedence

`jvm-launch.sh`, started by `publish-jars.sh` or by the `nudger-jvm@<service>`
systemd unit, starts the Spring services with
`spring.config.location=classpath:/application.yml,file:<config>/application-active.yml`
(sbadmin: the YAML file only). An import declared by `SPRING_CONFIG_IMPORT`
takes precedence over these locations, so the config tree beats
`application-active.yml` and `application.yml`, including its
`${ENV_VAR:default}` placeholders. The OS environment and `-D` system
properties still beat the tree: a property rendered in the tree must not also
be set as an environment variable in a file `jvm-launch.sh` sources
(`config/<env>/infra/.env`, `/etc/open4goods/<service>.env`,
`config/<env>/<service>/.env`).

`RenderedSecretsConfigTreeTest`, in `api`, `ui`, `front-api`, `mcp-server` and `admin`,
starts Spring Boot with that layout and reads every rendered
property back through the class that consumes it: the tree value wins, the
YAML value stays without the import or with a missing tree, and the test
fails when a `tree` row of the script has no consumer. The `api.env` lines are
covered by `GoogleSearchConsoleServiceBindingTest`,
`AffiliationCredentialsBindingTest` and `EffiliationApiKeyBindingTest`; the
frontend lines by `frontend/server/utils/rendered-secrets-env.spec.ts` (Nitro
`NUXT_*` overrides) and `auth.spec.ts` (`FRONT_SECURITY_JWT_SECRET`).

## Secrets, targets and services

All secrets are optional except `GOOGLE_SSO_CLIENT_ID` / `_SECRET` for
front-api and the frontend: a missing one is a `::warning::`, is not rendered
and does not stop the others; the service keeps its previous render or,
failing that, the `open4goods-config` value. A set but malformed secret fails
before anything is written.

| Environment secret                | Service(s): target                                                                                                                                                            | Consumer                                                       |
| --------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------- |
| `API_GOOGLE_API_JSON`             | api: `metriks-gsc.json` + `METRIKS_GSC_SERVICE_ACCOUNT_PATH`                                                                                                                  | Metriks `GoogleSearchConsoleService` (read-only), line heads of the batch (GOU-5762) |
| `API_METRIKS_AWIN_PUBLISHER_ID`   | api: `METRIKS_AFFILIATION_AWIN_PUBLISHER_ID` (digits)                                                                                                                         | Metriks affiliation report (GOU-957)                           |
| `API_METRIKS_AWIN_API_TOKEN`      | api: `METRIKS_AFFILIATION_AWIN_API_TOKEN`                                                                                                                                     | Metriks affiliation report                                     |
| `API_METRIKS_EFFILIATION_API_KEY` | api: `METRIKS_AFFILIATION_EFFILIATION_API_KEY`                                                                                                                                | Metriks affiliation report                                     |
| `API_METRIKS_PSI_API_KEY`         | api: `METRIKS_PSI_API_KEY`                                                                                                                                    | Metriks PageSpeed Insights weekly snapshot (GOU-2703)          |
| `API_EFFILIATION_API_KEY`         | api: `AFFILIATIONCONFIG_EFFILIATIONAPIKEY`                                                                                                                                    | Effiliation product feeds (GOU-1014)                           |
| `API_VERTEX_API_JSON`             | api: tree `gen-ai-config.google-api-json` (service account JSON)                                                                                                              | Vertex Gemini (`vertexnudgerclient`), `AiProvidersConfiguration` |
| `API_VERTEX_BATCH_JSON`           | api: tree `vertex.batch.credentials-json` (service account JSON)                                                                                                              | Vertex batch (`VertexBatchConfig`)                             |
| `API_OPENAI_API_KEY`              | api: tree `spring.ai.openai.api-key`                                                                                                                                          | Spring AI OpenAI                                               |
| `API_AWIN_ACCESS_TOKEN`           | api: tree `affiliation-config.awin-access-token`                                                                                                                              | Awin feeds                                                     |
| `API_AWIN_DATAFEED_KEY`           | api: tree `affiliation-config.awin-datafeed-key` (key of the catalog URL `feed.providers.awin.catalog-url`)                                                                   | Awin catalog (`${affiliation-config.awin-datafeed-key:}`)       |
| `API_KWANKO_TOKEN`                | api: tree `affiliation-config.kwanko-token`                                                                                                                                   | Kwanko feeds, Metriks affiliation report (GOU-1379)            |
| `API_TRADETRACKER_API_KEY`        | api: tree `affiliation-config.tradetracker-api-key`                                                                                                                           | TradeTracker feeds, Metriks affiliation report (GOU-1381) |
| `API_METRIKS_MATERIELNET_LOGIN`, `API_METRIKS_MATERIELNET_PASSWORD` (paired) | api: tree `metriks.affiliation.materielnet.login`, `metriks.affiliation.materielnet.password`                                                                | Materiel.net affiliate login (Post Affiliate Pro API), Metriks affiliation report (GOU-3453); read only when `metriks.affiliation.materielnet.enabled` |
| `API_TIMEONE_PARTNER_ID`, `API_TIMEONE_API_KEY` (paired; not named `API_METRIKS_*`) | api: tree `metriks.affiliation.timeone.partner-id`, `metriks.affiliation.timeone.api-key`                                                  | TimeOne API SubID, Metriks affiliation report (GOU-4387); read only when `metriks.affiliation.timeone.enabled`; the key travels in the query string and is never logged |
| `API_EPREL_API_KEY`               | api: tree `eprel.api-key`                                                                                                                                                     | EPREL (`EprelServiceProperties`)                               |
| `R2_ACCOUNT_ID` (GitHub Environment **variable**) | api: tree `open-data-config.publication.account-id`                                                                                                           | Open data publication on R2 (`OpenDataConfig.Publication`, GOU-2289); prod only |
| `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` (paired) | api: tree `open-data-config.publication.access-key-id`, `open-data-config.publication.secret-access-key`                                                    | R2 token of the `nudger-opendata` bucket (GOU-2244), also read by `opendataR2Upload.yml`; prod only |
| `O4G_ICECAT_PASSWORD`             | api, front-api: tree `icecat-feature-config.password`                                                                                                                         | Icecat account                                                 |
| `O4G_SBA_PASSWORD`                | api, ui, front-api, mcp-server: tree `spring.boot.admin.client.password`; api, ui, front-api: tree `o4g.actuator.monitor.password`; admin: tree `spring.boot.admin.instance-auth.default-password`, `o4g.sba.registration.password` | Spring Boot Admin registration and actuator access (mcp-server's actuator has no auth: loopback only) |
| `O4G_INTERNAL_API_KEY`            | api: tree `admin-key`; front-api: tree `front.affiliation-partners.api-key`                                                                                                   | front-api -> api calls (affiliation partners)                  |
| `API_METRIKS_KEY`                 | api: tree `metriks-key` (opens `/api/metriks/**` only, `ROLE_METRIKS`, GOU-1412); frontend: `NUXT_METRIKS_API_KEY` (server only, GOU-4574)                                 | Metriks workflow of open4goods-config, which sends it from its `prod/PROD_API_TOKEN` environment secret; `/metriks` of the Nuxt server (GOU-4553) |
| `API_METRIKS_PLAUSIBLE_API_KEY`   | api: tree `metriks.plausible.api-key`                                                                                                                                         | Plausible Stats API key (read only, site `nudger.fr`) of `GET /api/metriks/live` (GOU-4553, GOU-4574); created by Goulven in Plausible, ported by Accès (`secret_from_intake`) |
| `O4G_CAPTCHA_SECRET`              | front-api: tree `captcha.secret-key`                                                                                                               | hCaptcha                                                       |
| `O4G_MAIL_PASSWORD`               | front-api, admin: tree `spring.mail.password`                                                                                                                                 | Gmail application password                                     |
| `FRONT_API_JWT_SECRET`            | front-api: tree `front.security.jwt-secret`; frontend: `FRONT_SECURITY_JWT_SECRET`                                                                                            | JWT signature (front-api signs, frontend verifies admin tokens) |
| `O4G_MACHINE_TOKEN`               | front-api: tree `front.security.shared-token`; mcp-server: tree `mcp.shared-token`; frontend: `NUXT_MACHINE_TOKEN`, `MACHINE_TOKEN`                                            | `X-Shared-Token` machine calls                                 |
| `FRONT_API_GITHUB_TOKEN`          | front-api: tree `feedback.github.access-token`                                                                                                                                | GitHub feedback issues                                         |
| `FRONT_API_CSS_SA_JSON`           | front-api: tree `front.css.sync.service-account-json` (service account JSON)                                                                                                  | Google CSS API client (`GoogleCssProductsClient`, GOU-4493); prod only |
| `FRONT_API_METRIKS_KEY`           | front-api: tree `front.security.metriks-key` (opens `/api/metriks/**` only, `ROLE_METRIKS`, GOU-4498); frontend: `NUXT_METRIKS_FRONT_API_KEY` (server only, GOU-4574)       | Metriks workflow of open4goods-config (provider `google-css`), which sends it from its `prod/PROD_FRONT_API_TOKEN` environment secret (GOU-4499); `/metriks` of the Nuxt server (GOU-4553) |
| `FRONT_API_SERVICE_LOGIN_TOKEN_SHA256` (beta only) | front-api: tree `front.security.service-login.token-sha256`                                                                                                  | Read-only service login of QA (`ServiceLoginService`, GOU-4879): SHA-256 of the token, which is in no GitHub Environment ([Beta service login](beta-service-login.md)) |
| `GOOGLE_SSO_CLIENT_ID` (required) | front-api: `FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID`; frontend: `NUXT_GOOGLE_OAUTH_CLIENT_ID`; admin, api (optional, paired): tree `spring.security.oauth2.client.registration.google.client-id` | Google SSO ([Google SSO OAuth clients](google-sso-oauth-clients.md)); admin login (GOU-1091), api login (GOU-1393) |
| `GOOGLE_SSO_CLIENT_SECRET` (required) | frontend: `NUXT_GOOGLE_OAUTH_CLIENT_SECRET`; admin, api (optional, paired): tree `spring.security.oauth2.client.registration.google.client-secret`                     | Google SSO; admin and api logins                               |
| `O4G_ELASTICSEARCH_PASSWORD` (source) | api, ui, front-api: tree `spring.elasticsearch.password`                                                                                                                 | Elasticsearch user `elastic` (`infraSecrets.yml` only)         |
| `INFRA_*` (source)                | infra: `/etc/open4goods/infra.env` (Kibana, Plausible and its Postgres and ClickHouse)                                                                          | compose infrastructure (`infraSecrets.yml` only)               |
| `IMPACTSCORE_METHODOLOGY_OVERRIDES` (GitHub Environment **variable**, not a secret) | api, ui, front-api: tree `impactscore.methodology-version-overrides`                                                                              | ImpactScore methodology version forced per vertical (`tv:2`), read by `VerticalsConfigService` ([ImpactScore V2 design](../impactscore/v2-design.md), 5.2) |
| `OPEN_DATA_PUBLIC_BASE_URL`, `OPEN_DATA_REDIRECT_BASE_URL` (GitHub Environment **variables**, not secrets) | front-api: tree `open-data-config.public-base-url`; ui: tree `open-data-config.redirect-base-url` | `downloadUrl` of `/api/opendata/*` and 301 of the ui zip URLs to data.nudger.fr (`OpenDataConfig`, GOU-2247); prod only, full `https://` URL |
| `INFRA_GOOGLE_CLIENT_ID`, `INFRA_GOOGLE_CLIENT_SECRET` (source) | infra: `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` in `/etc/open4goods/infra.env` (beta)                                                         | Google OAuth client of Plausible's Search Console integration (`infraSecrets.yml` `target=plausible-google` only) |

Google service accounts (project `nudger-fr`, replacing the suspended
`nudger-1711055953849`, GOU-3153): `API_GOOGLE_API_JSON` targets
`nudger-gsc-metriks`, `API_VERTEX_API_JSON` targets `nudger-vertex-rt` and
`API_VERTEX_BATCH_JSON` targets `nudger-vertex-batch`. The keys are **still to
be issued** (campaign pending, GOU-3153); until then these three secrets hold
no valid key.
`FRONT_API_CSS_SA_JSON` targets `nudger-css-sync`, an Admin user of the CSS
domain in CSS Center (GOU-4493); front-api reads it only when
`front.css.sync.enabled=true`, and `front.css.sync.service-account-path` must
stay unset, since it wins over the rendered key.

Not rendered, on purpose:

- `API_ADMIN_KEY`: api's only full-access key is `admin-key` (besides a
  `test-keys` entry), and front-api sends `front.affiliation-partners.api-key`
  to api, so both must hold the same value: `admin-key` reads
  `O4G_INTERNAL_API_KEY`. The Metriks workflow does not use it: it has its own
  key, `API_METRIKS_KEY` (`metriks-key`), which opens `/api/metriks/**` only
  and nothing else (GOU-1412). While `API_METRIKS_KEY` is not set, api accepts
  no Metriks key and the admin key keeps opening `/api/metriks/**`.
- `API_URLFETCHER_PROXY_PASSWORD`: the `urlfetching` module that read
  `urlfetcher.proxy.*` was deleted; the GitHub secret can go.
- `feed.api-key` (api): no class reads it.
- Infrastructure secrets: see
  [Infrastructure secrets](infra-secrets-rotation.md) (GOU-1092). Redis
  (`spring.data.redis.password`) and XWiki (`xwiki.password`) are not
  rendered: no deployed service reads them any more.

The organisation secrets `MACHINE_TOKEN` / `BETA_MACHINE_TOKEN` are read by no
workflow of this repository.

### Coupled secrets

These values must reach every consumer in the same run, otherwise the
services stop talking to each other until the next restart: run
`serviceSecrets.yml` with `service=all`, or a full deploy (beta: deploy the
Spring services and the frontend one after the other, front-api first).

| Secret                 | Consumers                                                                                       |
| ---------------------- | ----------------------------------------------------------------------------------------------- |
| `O4G_SBA_PASSWORD`     | SBA clients (api, ui, front-api, mcp-server) and admin's registration check; api, ui and front-api actuators and admin's instance auth |
| `O4G_MACHINE_TOKEN`    | front-api (checks `X-Shared-Token`), the frontend and mcp-server (send it); `publish-frontend.sh` refuses to publish when front-api rejects the frontend's token; a stale mcp-server token makes every tool answer "indisponible" |
| `FRONT_API_JWT_SECRET` | front-api (signs) and the frontend (verifies admin access tokens)                               |
| `O4G_INTERNAL_API_KEY` | front-api (sends) and api (`admin-key`, its only full-access key)                               |
| `API_METRIKS_KEY`      | api (`metriks-key`) and the frontend (sends it to api's `/api/metriks/**`, GOU-4574)            |
| `FRONT_API_METRIKS_KEY` | front-api (`front.security.metriks-key`) and the frontend (sends it to front-api's `/api/metriks/**`, GOU-4574) |
| `IMPACTSCORE_METHODOLOGY_OVERRIDES` | api (batch), front-api (display) and ui (sitemap) must see the same ImpactScore methodology version |

`O4G_ELASTICSEARCH_PASSWORD` is coupled with its source: Elasticsearch
(`elastic`) and its three consumers (api, ui, front-api) change in one
run of `infraSecrets.yml` `target=elasticsearch`, never of this workflow.

`O4G_MACHINE_TOKEN`, `FRONT_API_JWT_SECRET`, `API_METRIKS_KEY` and
`FRONT_API_METRIKS_KEY` reach the frontend as env lines, so their value must
match `[A-Za-z0-9/._-]`.

The Nuxt server reaches api at `NUXT_METRIKS_API_URL`, which is not a secret
and is not rendered (an env line refuses `:`): on beta and prod the frontend
container runs with `network_mode: host` and api listens on
`http://localhost:8081` (checked on both hosts on 2026-12-19, GOU-4574): that
URL is the default of `runtimeConfig.metriksApiUrl` set in `nuxt.config.ts`
(GOU-4575), the same on both hosts.

`IMPACTSCORE_METHODOLOGY_OVERRIDES` is a GitHub Environment variable
(`vars.`), mapped like a secret and rendered as a config tree file. It is
empty in `beta` and `prod`: an empty value is not rendered (warning, the
previous render stays), and the property defaults to empty, so every vertical
follows its `methodologyVersion`. To force a version: `tv:2` (beta pilot) or
`tv:1` (production rollback), comma-separated pairs, versions 1 to 3 (3 needs a
scale file generated from a production export). To clear
a rendered override, set it to `none`, render, then it may be emptied. A
malformed value, an unknown vertical, or version 2 on a vertical without `v2`
block fails the startup of the three services.

`OPEN_DATA_PUBLIC_BASE_URL` (front-api, `open-data-config.public-base-url`) and
`OPEN_DATA_REDIRECT_BASE_URL` (ui, `open-data-config.redirect-base-url`) are GitHub
Environment variables too (GOU-2247, lot 0c). Set both to `https://data.nudger.fr` in `prod` only, once the
zips are on R2 and the resume is checked; `beta` leaves them empty (it does not serve the files). Then run
`serviceSecrets.yml` for `front-api` and `ui`, or ship a release. The value must be a full `https://` URL: the
render does not check it, and `data.nudger.fr` without a scheme gives a relative `Location` and relative
`downloadUrl`.

Rollback: an empty variable is not rendered (the previous render stays). First empty both variables in the `prod`
environment, otherwise the next release renders them again. Then delete
`/etc/open4goods/secrets/front-api/open-data-config.public-base-url` and
`/etc/open4goods/secrets/ui/open-data-config.redirect-base-url` on the host and restart front-api and ui. Since
GOU-2290 ui serves no file any more: without these values `downloadUrl` is `null` and ui answers 404, so a rollback
stops the downloads from nudger.fr (the mirrors data.gouv.fr, Zenodo and Kaggle remain). Browsers and Cloudflare may
keep the permanent 301 cached for a while.

### Beta-only secrets

`FRONT_API_SERVICE_LOGIN_TOKEN_SHA256` is listed in `BETA_ONLY_SECRETS` of the render script: `testAndPublishBeta.yml`
maps it, `serviceSecrets.yml` maps it for `env=beta` only, and `releaseDeployProd.yml` never does. With `prod`, the
script skips its row silently, and fails before writing anything if the secret is set.
`scripts/tests/push-remote-file.test.sh` checks both. Emptying the secret does not remove the rendered file: see
[Rotate and revoke](beta-service-login.md#rotate-and-revoke).

### Paired secrets

admin receives `GOOGLE_SSO_CLIENT_ID` and `GOOGLE_SSO_CLIENT_SECRET` together
or not at all: one set without the other fails the script, even with
`--if-present`, before anything is written, so the admin never mixes the
site's client id with its former client's secret. Admin reuses the site's SSO
client (decision of 2026-10-23, GOU-1038); the client must list the admin's
redirect URIs before the first render (see
[Google SSO OAuth clients](google-sso-oauth-clients.md#redirect-uris-to-register-on-the-web-client)).
Access stays gated by `AdminOidcUserService` (verified e-mail in
`admin.security.google-sso.role-allowlist`), proven by `AdminGoogleSsoAccessTest`.

api receives the same pair under the same rule (GOU-1393): its interactive
login is Google SSO only, gated by `ApiOidcUserService` (verified e-mail in
`api.security.google-sso.role-allowlist`), proven by `ApiGoogleSsoAccessTest`.
Without the pair, api has no interactive login at all (API keys and the
Actuator monitor keep working).

### How a file is written

`scripts/deploy/push-remote-file.sh <remote-file> <VAR>` writes a whole file
(`--exact`: without a trailing newline, for config tree files);
`scripts/deploy/push-remote-env.sh <remote-env-file> <KEY>...` replaces keys in
an env file and keeps its other lines. Both:

- read the value from the step environment, write it to a umask 077 temp file
  on the runner and stream it over SSH stdin: never on a command line, in an
  artifact or in a log;
- create the parent directory if needed (mode 700 when new), build the file
  next to its target and move it into place atomically, mode 600, keeping the
  owner of the previous file;
- accept only safe characters in the remote path (`push-remote-file.sh` only
  writes under `/etc/open4goods/`). `push-remote-env.sh` values are limited to
  `[A-Za-z0-9/._:-]` (`:` for the config tree import); the render script keeps
  secret values of env lines to `[A-Za-z0-9/._-]`.

`scripts/tests/push-remote-file.test.sh` tests the three scripts against a
fake `ssh`, and checks that every workflow step calling the render script maps
the secrets of the services it renders (run by the Lint Suite workflow).

## Workflow `serviceSecrets.yml`

Actions > "Service secrets (render + restart)" > Run workflow. It replaces
`prodSecrets.yml`.

Inputs:

- `env`: `beta` (default) or `prod`; the job declares `environment: <env>`
  and targets that environment's host;
- `service`: `all` (default), `api`, `ui`, `front-api`, `admin` or
  `frontend`;
- `mode`: `test` (default) or `apply`. `apply` only runs on `main`; `test`
  writes nothing and may run from a branch.

The job shares the concurrency group of the deploy it would race:
`deploy-prod` (release), `deploy-beta-backend` (`testAndPublishBeta.yml`, also
used for `service=all`) or `deploy-beta-frontend` (`frontend-ci.yml`), with
`cancel-in-progress: false`: it never cancels a deploy and waits for it; a
release, which cancels in progress, may still interrupt it. Each secret is mapped only when the
selected service uses it.

| Step                                                | `test` | `apply` |
| --------------------------------------------------- | ------ | ------- |
| Check the services' secrets (no SSH)                | yes    | yes     |
| Check the host (read only, over SSH)                | yes    | yes     |
| Render the services' secrets                        | no     | yes     |
| Restart (`publish-jars.sh`, `publish-frontend.sh`)  | no     | yes     |

- The secret check fails when a required secret (Google SSO) is missing or a
  set secret is malformed; each missing optional secret is a warning. The
  output lists the secrets that would be rendered and their target, never a
  value.
- The host check verifies, for each Spring service, that `/etc/open4goods`,
  `secrets/` and `secrets/<host service>/` (if present) are writable, that its
  env file is readable if present, that `publish-jars.sh` exists and that
  `/opt/open4goods/runtime/<host service>.jar` is identical to
  `/opt/open4goods/latest/<host service>-latest.jar`; for the frontend, that
  `/etc/open4goods` is writable, that `/etc/open4goods/frontend.env` is
  readable if present, that `latest/<env>/docker-compose.frontend.yml` reads
  it, that `publish-frontend.sh` exists and that the
  running bundle (`bin/frontend-ssr/.output`) has the same `nitro.json` and
  `server/index.mjs` as `latest/frontend-ssr/.output`. A restart deploys
  `latest`: when it differs, the workflow fails before any rendering.
- `service=all` restarts every Spring service (`publish-jars.sh <env>
  restart`: sbadmin, api, front-api, ui, each waiting for its health
  check) then publishes the frontend. A single service restarts alone; the
  summary then warns that coupled secrets need `service=all`.
- The `apply` summary shows the written paths with their mode and owner, the
  env keys replaced, the service account `client_email` and the first 8
  characters of `private_key_id`, and the secrets not set. No step uses
  `set -x`.

## Deploy behaviour

Without any new secret in the GitHub Environment, a deploy behaves as before:
the script writes the lines it already wrote (Google SSO, and in prod the
`api.env` lines), no tree file, and `SPRING_CONFIG_IMPORT` (an optional import
of a missing directory, a no-op); every other value stays the
`open4goods-config` one.

- `testAndPublishBeta.yml` (each merge on `main` touching the backend, or a
  dispatch, GOU-1036) renders the Spring services from `beta` before "Publish
  Applications", which restarts them; `frontend-ci.yml` renders the frontend
  before "Publish frontend". A missing secret is a warning.
- `releaseDeployProd.yml` checks every service in every mode, right after the
  checkout, and fails on a set but malformed secret before any build. With
  `mode=release`, it renders the Spring services before "Start Applications"
  and the frontend before "Publish frontend". The "Check Google SSO secrets"
  step still fails when an SSO secret is missing from `prod`.

## Rotation procedure

1. Access creates the new value and stores it in the `beta` or `prod`
   Environment of `open4good/open4goods`, under the name of the table. The
   value is never pasted in an issue, a comment or a log.
2. Ops runs `serviceSecrets.yml` with that `env`, the service (or `all` for a
   coupled secret) and `mode=test`: every check is logged, nothing is written
   or restarted.
3. Ops runs it with `mode=apply` (covered by the campaign's board approval).
4. Proof: the run summary (paths in mode 600, `client_email`, key id prefix,
   names of the lines written and of the secrets not set), the services'
   health checks, then the functional check of the credential listed in the
   campaign manifest (for `API_GOOGLE_API_JSON`: Metriks
   `seo.gsc.indexed_pages` > 0; for an affiliation secret:
   `GET /api/metriks/affiliation` shows the network's events in `ok`).
5. Access revokes the previous value, then the campaign removes the copy left
   in `open4goods-config`.

To roll back before revocation, put the previous value back in the
Environment secret and run `apply` again. A tree file or env line whose secret
is later deleted from the Environment stays on the host until it is removed
by hand.

### Awin datafeed key

`API_AWIN_DATAFEED_KEY` is the key of the Awin catalog URL, not the API token.
`feed.providers.awin.catalog-url` (open4goods-config) holds
`https://productdata.awin.com/datafeed/list/apikey/${affiliation-config.awin-datafeed-key:}`;
the key comes from the config tree file `affiliation-config.awin-datafeed-key`.
Without the secret the placeholder resolves to an empty key: the api starts and
the Awin catalog call fails, with no key in the logs.

Regenerate it in the Awin console, Toolbox > Create-a-Feed (the key is the
segment after `apikey/` of the feed list URL). The Vaultwarden note "Nudger Awin
API" keeps it in the field `datafeed_key`.

### Awin API token

One Awin token feeds two secrets that carry the same value, in `prod` and in
`beta`: `API_METRIKS_AWIN_API_TOKEN` (Metriks, api
`METRIKS_AFFILIATION_AWIN_API_TOKEN`) and `API_AWIN_ACCESS_TOKEN` (feeds and
promotions, tree `affiliation-config.awin-access-token`). Renewing one without
the other breaks the other consumer.

1. The Awin page only offers "Revoke my API key" (GOU-1429 described a
   "generate" action that does not exist). Revoking creates the new key and
   invalidates the old one. The old key stays displayed until the page is
   reloaded, and it still answers 200 for a few minutes.
2. **After the revocation, reload the page before copying the key.**
   Unproven hypothesis about the 2026-11-03 failure (GOU-1823, GOU-1816): the
   stored key was the one left on screen, so it was already revoked, with a
   delayed effect.
3. A revocation breaks the feeds and Metriks that still use the old key
   immediately. Render the new value the same day, in `prod` and in `beta`
   (`serviceSecrets.yml`, service=`api`), following the rotation procedure
   above. The value is never pasted in an issue, a comment or a log.
4. Verify twice: right after the render, then again about 24 h later.
   - The Awin `accounts` call answers 200 with the `publisherId` in the list.
   - `GET /api/metriks/affiliation` shows no `error` on `affiliation.awin.*`
     nor `affiliation.total.*`.
