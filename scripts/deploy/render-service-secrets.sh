#!/bin/sh
# Render a service's secrets from the `beta` or `prod` GitHub Environment onto its host
# (ADR-0006, D140, GOU-933, GOU-957, GOU-1014, GOU-1041, GOU-1091, GOU-1092, GOU-1393, GOU-1412, GOU-1694).
#
# Usage: render-service-secrets.sh [--if-present] [--source] <check|apply> <env> <service>
#
#   check         Check that the service's secrets are well-formed, on the runner
#                 only: no SSH access, no value printed.
#   apply         Run check, then write the service's files on the host. The
#                 service is not restarted: the caller does it.
#   <env>         beta or prod: the GitHub Environment the caller's job declares.
#   <service>     api, ui, front-api, mcp-server, admin, frontend, agent-runner or infra.
#   --if-present  A missing required secret is a ::warning:: and is not rendered
#                 (release and beta deploy); without it, it fails. A secret that
#                 is set but malformed always fails, before anything is written.
#   --source      Render the `source` rows only: infraSecrets.yml passes it once the
#                 password has been changed at its source (Elasticsearch...).
#                 Without it, those rows are skipped silently and their previous
#                 render stays: a deploy never renders a password that the source
#                 does not accept yet, and infraSecrets.yml never touches the others.
#
# This script is the single definition of what a service receives, shared by
# serviceSecrets.yml, testAndPublishBeta.yml, frontend-ci.yml and
# releaseDeployProd.yml (and infraSecrets.yml for the `source` rows and the infra
# service). Each secret is read from an environment variable of the same name,
# mapped in the calling step's `env:`. Every secret is optional unless marked
# `required`: a missing one is a ::warning::, is not rendered and does not stop the
# others; the previous render, or the open4goods-config value, is kept. A `source`
# secret is optional too, and only rendered with --source (which renders nothing else).
#
# Kinds of target:
#   tree     A file of the service's Spring Boot config tree,
#            /etc/open4goods/secrets/<host service>/<property> (mode 600, directory
#            700 when new), holding the exact value without a trailing newline.
#            Any value: JSON, quotes, spaces, newlines. Spring Boot
#            reads it through SPRING_CONFIG_IMPORT=optional:configtree:<that dir>/,
#            a line of /etc/open4goods/<host service>.env written by every apply
#            of a Spring service (an empty or missing tree is a no-op). The tree
#            beats application-active.yml and application.yml (one-off imports
#            take precedence over spring.config.location); the OS environment and
#            -D system properties still beat it.
#   tree-sa  Same, and the value must be a Google service account JSON key.
#   env      A KEY=<value> line of the service's env file. The value must match
#            [A-Za-z0-9/._-] (sourced by publish-jars.sh, env_file of docker compose).
#   digits   Same as env, digits only.
#   path-sa  A Google service account JSON key written to the file named in the
#            target (KEY=<file>), plus the line KEY=<file> in the service's env file.
#
# Host service and env file: api, ui, front-api and mcp-server are themselves;
# admin runs as `sbadmin` (/etc/open4goods/sbadmin.env); frontend reads
# /etc/open4goods/frontend.env, the second env_file of open4goods-config's
# docker-compose.frontend.yml: it beats config/<env>/frontend/.env, which every
# open4goods-config deploy rewrites, and no such deploy writes /etc/open4goods/
# (GOU-1694). apply refuses to render it while the host's compose file does not read
# it (/opt/open4goods/latest/<env>/docker-compose.frontend.yml, copied by
# publish-frontend.sh): deploy open4goods-config first. agent-runner (ADR 0023, beta
# only) reads /etc/open4goods/agent-runner.env, the env_file of open4goods-config's
# docker-compose.agent-runner.yml, under the same check. infra is
# the docker compose infrastructure (Kibana, Plausible), which reads
# /etc/open4goods/infra.env as a second --env-file of publish-infra.sh: no
# open4goods-config deploy writes /etc/open4goods/, and publish-jars.sh does not
# source that file (docs/operations/infra-secrets-rotation.md).
#
# | Service   | Secret                          | Kind    | Target                                                                         | Need     |
# | --------- | ------------------------------- | ------- | ------------------------------------------------------------------------------ | -------- |
# | api       | API_GOOGLE_API_JSON             | path-sa | METRIKS_GSC_SERVICE_ACCOUNT_PATH=/etc/open4goods/secrets/metriks-gsc.json      | optional |
# | api       | API_METRIKS_AWIN_PUBLISHER_ID   | digits  | METRIKS_AFFILIATION_AWIN_PUBLISHER_ID                                          | optional |
# | api       | API_METRIKS_AWIN_API_TOKEN      | env     | METRIKS_AFFILIATION_AWIN_API_TOKEN                                             | optional |
# | api       | API_METRIKS_EFFILIATION_API_KEY | env     | METRIKS_AFFILIATION_EFFILIATION_API_KEY                                        | optional |
# | api       | API_METRIKS_PSI_API_KEY         | env     | METRIKS_PSI_API_KEY                                                            | optional |
# | api       | API_EFFILIATION_API_KEY         | env     | AFFILIATIONCONFIG_EFFILIATIONAPIKEY (affiliation-config.effiliation-api-key)   | optional |
# | api       | API_VERTEX_API_JSON             | tree-sa | gen-ai-config.google-api-json                                                  | optional |
# | api       | API_VERTEX_BATCH_JSON           | tree-sa | vertex.batch.credentials-json                                                  | optional |
# | api       | API_OPENAI_API_KEY              | tree    | spring.ai.openai.api-key                                                       | optional |
# | api       | API_AWIN_ACCESS_TOKEN           | tree    | affiliation-config.awin-access-token                                           | optional |
# | api       | API_AWIN_DATAFEED_KEY           | tree    | affiliation-config.awin-datafeed-key                                           | optional |
# | api       | API_KWANKO_TOKEN                | tree    | affiliation-config.kwanko-token                                                | optional |
# | api       | API_TRADETRACKER_API_KEY        | tree    | affiliation-config.tradetracker-api-key                                        | optional |
# | api       | API_METRIKS_MATERIELNET_LOGIN   | tree    | metriks.affiliation.materielnet.login (Post Affiliate Pro affiliate, GOU-3453) | optional |
# | api       | API_METRIKS_MATERIELNET_PASSWORD | tree   | metriks.affiliation.materielnet.password                                       | optional |
# | api       | API_TIMEONE_PARTNER_ID          | tree    | metriks.affiliation.timeone.partner-id (TimeOne API SubID, GOU-4387)           | optional |
# | api       | API_TIMEONE_API_KEY             | tree    | metriks.affiliation.timeone.api-key                                            | optional |
# | api       | API_EPREL_API_KEY               | tree    | eprel.api-key                                                                  | optional |
# | api       | O4G_ICECAT_PASSWORD             | tree    | icecat-feature-config.password                                                 | optional |
# | api       | O4G_SBA_PASSWORD                | tree    | spring.boot.admin.client.password                                              | optional |
# | api       | O4G_SBA_PASSWORD                | tree    | o4g.actuator.monitor.password                                                  | optional |
# | api       | O4G_INTERNAL_API_KEY            | tree    | admin-key                                                                      | optional |
# | api       | API_METRIKS_KEY                 | tree    | metriks-key (opens /api/metriks/** only, Metriks workflow)                     | optional |
# | api       | API_METRIKS_PLAUSIBLE_API_KEY   | tree    | metriks.plausible.api-key (Plausible Stats API, read only, GOU-4574)           | optional |
# | api       | AGENT_RUNNER_TOKEN              | tree    | questions.orchestrator.runner-token (agent-runner bearer, GOU-2817)            | optional |
# | api       | GOOGLE_SSO_CLIENT_ID            | tree    | spring.security.oauth2.client.registration.google.client-id                    | optional |
# | api       | GOOGLE_SSO_CLIENT_SECRET        | tree    | spring.security.oauth2.client.registration.google.client-secret                | optional |
# | api       | O4G_ELASTICSEARCH_PASSWORD      | tree    | spring.elasticsearch.password                                                  | source   |
# | api       | IMPACTSCORE_METHODOLOGY_OVERRIDES | tree  | impactscore.methodology-version-overrides (GitHub variable, not a secret)      | optional |
# | api       | R2_ACCOUNT_ID                   | tree    | open-data-config.publication.account-id (GitHub variable, not a secret)        | optional |
# | api       | R2_ACCESS_KEY_ID                | tree    | open-data-config.publication.access-key-id                                     | optional |
# | api       | R2_SECRET_ACCESS_KEY            | tree    | open-data-config.publication.secret-access-key                                 | optional |
# | ui        | O4G_SBA_PASSWORD                | tree    | spring.boot.admin.client.password                                              | optional |
# | ui        | O4G_SBA_PASSWORD                | tree    | o4g.actuator.monitor.password                                                  | optional |
# | ui        | O4G_ELASTICSEARCH_PASSWORD      | tree    | spring.elasticsearch.password                                                  | source   |
# | ui        | IMPACTSCORE_METHODOLOGY_OVERRIDES | tree  | impactscore.methodology-version-overrides (GitHub variable, not a secret)      | optional |
# | ui        | OPEN_DATA_REDIRECT_BASE_URL     | tree    | open-data-config.redirect-base-url (GitHub variable, not a secret)             | optional |
# | front-api | GOOGLE_SSO_CLIENT_ID            | env     | FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID (front.security.google-sso.client-id)      | required |
# | front-api | O4G_SBA_PASSWORD                | tree    | spring.boot.admin.client.password                                              | optional |
# | front-api | O4G_SBA_PASSWORD                | tree    | o4g.actuator.monitor.password                                                  | optional |
# | front-api | FRONT_API_JWT_SECRET            | tree    | front.security.jwt-secret                                                      | optional |
# | front-api | O4G_MACHINE_TOKEN               | tree    | front.security.shared-token                                                    | optional |
# | front-api | O4G_INTERNAL_API_KEY            | tree    | front.affiliation-partners.api-key                                             | optional |
# | front-api | O4G_ICECAT_PASSWORD             | tree    | icecat-feature-config.password                                                 | optional |
# | front-api | O4G_MAIL_PASSWORD               | tree    | spring.mail.password                                                           | optional |
# | front-api | O4G_CAPTCHA_SECRET              | tree    | captcha.secret-key                                                             | optional |
# | front-api | FRONT_API_GITHUB_TOKEN          | tree    | feedback.github.access-token                                                   | optional |
# | front-api | FRONT_API_CSS_SA_JSON           | tree-sa | front.css.sync.service-account-json (Google CSS API, GOU-4493)                 | optional |
# | front-api | FRONT_API_METRIKS_KEY           | tree    | front.security.metriks-key (opens /api/metriks/** only, GOU-4499)              | optional |
# | front-api | FRONT_API_SERVICE_LOGIN_TOKEN_SHA256 | tree | front.security.service-login.token-sha256 (beta only, GOU-4879)              | optional |
# | front-api | O4G_ELASTICSEARCH_PASSWORD      | tree    | spring.elasticsearch.password                                                  | source   |
# | front-api | IMPACTSCORE_METHODOLOGY_OVERRIDES | tree  | impactscore.methodology-version-overrides (GitHub variable, not a secret)      | optional |
# | front-api | OPEN_DATA_PUBLIC_BASE_URL       | tree    | open-data-config.public-base-url (GitHub variable, not a secret)               | optional |
# | mcp-server | O4G_MACHINE_TOKEN              | tree    | mcp.shared-token (X-Shared-Token sent to front-api, ADR 0022)                  | optional |
# | mcp-server | O4G_SBA_PASSWORD               | tree    | spring.boot.admin.client.password (SBA registration; actuator has no auth)     | optional |
# | admin     | O4G_SBA_PASSWORD                | tree    | spring.boot.admin.instance-auth.default-password                               | optional |
# | admin     | O4G_SBA_PASSWORD                | tree    | o4g.sba.registration.password                                                  | optional |
# | admin     | O4G_MAIL_PASSWORD               | tree    | spring.mail.password                                                           | optional |
# | admin     | GOOGLE_SSO_CLIENT_ID            | tree    | spring.security.oauth2.client.registration.google.client-id                    | optional |
# | admin     | GOOGLE_SSO_CLIENT_SECRET        | tree    | spring.security.oauth2.client.registration.google.client-secret                | optional |
# | frontend  | GOOGLE_SSO_CLIENT_ID            | env     | NUXT_GOOGLE_OAUTH_CLIENT_ID                                                    | required |
# | frontend  | GOOGLE_SSO_CLIENT_SECRET        | env     | NUXT_GOOGLE_OAUTH_CLIENT_SECRET                                                | required |
# | frontend  | O4G_MACHINE_TOKEN               | env     | NUXT_MACHINE_TOKEN (runtimeConfig.machineToken)                                | optional |
# | frontend  | O4G_MACHINE_TOKEN               | env     | MACHINE_TOKEN (token check of publish-frontend.sh)                             | optional |
# | frontend  | FRONT_API_JWT_SECRET            | env     | FRONT_SECURITY_JWT_SECRET (server/utils/auth.ts, read at request time)          | optional |
# | frontend  | API_METRIKS_KEY                 | env     | NUXT_METRIKS_API_KEY (runtimeConfig.metriksApiKey, server only, GOU-4574)      | optional |
# | frontend  | FRONT_API_METRIKS_KEY           | env     | NUXT_METRIKS_FRONT_API_KEY (runtimeConfig.metriksFrontApiKey, server only)     | optional |
# | agent-runner | AGENT_RUNNER_TOKEN           | env     | RUNNER_TOKEN (runner.token, Bearer token of every runner request)              | optional |
# | agent-runner | AGENT_RUNNER_ANTHROPIC_API_KEY | env   | ANTHROPIC_API_KEY (runner.claude.api-key, Claude Code runs)                    | optional |
# | agent-runner | AGENT_RUNNER_CODEX_API_KEY   | env     | CODEX_API_KEY (runner.codex.api-key, Codex runs)                               | optional |
# | infra     | INFRA_KIBANA_SYSTEM_PASSWORD    | env     | INFRA_KIBANA_SYSTEM_PASSWORD (kibana.yml elasticsearch.password)               | source   |
# | infra     | INFRA_KIBANA_ENCRYPTION_KEY     | env     | INFRA_KIBANA_ENCRYPTION_KEY (xpack.encryptedSavedObjects.encryptionKey)        | source   |
# | infra     | INFRA_PLAUSIBLE_SECRET_KEY_BASE | env     | PLAUSIBLE_SECRET_KEY_BASE (overrides config/<env>/infra/.env; beta)            | source   |
# | infra     | INFRA_PLAUSIBLE_PG_PASSWORD     | env     | PLAUSIBLE_PG_PASSWORD (plausible DATABASE_URL, plausible_db; beta)             | source   |
# | infra     | INFRA_CLICKHOUSE_PASSWORD       | env     | CLICKHOUSE_PASSWORD (plausible_events_db, plausible; beta)                     | source   |
# | infra     | INFRA_GOOGLE_CLIENT_ID          | env     | GOOGLE_CLIENT_ID (plausible Search Console; overrides config/<env>/infra/.env) | source   |
# | infra     | INFRA_GOOGLE_CLIENT_SECRET      | env     | GOOGLE_CLIENT_SECRET (plausible Search Console; beta)                          | source   |
#
# Coupled secrets: every consumer must receive the same value in the same deployment
# (serviceSecrets.yml service=all, or a full release), otherwise the services stop
# talking to each other until the next restart:
#   O4G_SBA_PASSWORD      api, ui, front-api, mcp-server (SBA clients) <-> admin (registration
#                         and instance-auth); api, ui and front-api actuators <-> admin (the
#                         mcp-server actuator has no auth: it listens on the loopback only).
#   O4G_MACHINE_TOKEN     front-api (X-Shared-Token check) <-> frontend and mcp-server (send it); it must
#                         match [A-Za-z0-9/._-] because the frontend reads an env line.
#   FRONT_API_JWT_SECRET  front-api (signs) <-> frontend (verifies admin tokens); same rule.
#   API_METRIKS_KEY       api (metriks-key) <-> frontend (sends it to /api/metriks/**, GOU-4574); same rule.
#   FRONT_API_METRIKS_KEY front-api (front.security.metriks-key) <-> frontend (same, GOU-4574); same rule.
#   AGENT_RUNNER_TOKEN    agent-runner (checks the Bearer token) <-> api (sends it; its row comes with the
#                         orchestrator, GOU-2817); same rule.
#   O4G_INTERNAL_API_KEY  front-api (front.affiliation-partners.api-key, sent to api) <->
#                         api (admin-key: api's only full-access key besides test-keys; metriks-key,
#                         API_METRIKS_KEY, opens /api/metriks/** only).
#   IMPACTSCORE_METHODOLOGY_OVERRIDES  api (batch) <-> front-api (display) <-> ui (sitemap): the
#                         ImpactScore methodology version forced per vertical (tv:2), a GitHub Environment
#                         variable, not a secret (docs/impactscore/v2-design.md, 5.2). Empty: not rendered,
#                         the previous render stays; set it to `none` to clear a rendered override.
# Coupled with their source (infraSecrets.yml changes the source, then renders and restarts
# every consumer in the same run; never serviceSecrets.yml nor a deploy):
#   O4G_ELASTICSEARCH_PASSWORD    Elasticsearch user `elastic` <-> api, ui, front-api.
#   INFRA_KIBANA_SYSTEM_PASSWORD  Elasticsearch user `kibana_system` <-> Kibana.
#   INFRA_PLAUSIBLE_PG_PASSWORD   Postgres user `postgres` of plausible_db <-> Plausible (beta).
#   INFRA_CLICKHOUSE_PASSWORD     ClickHouse user `default` (set from the compose env at each start) <-> Plausible (beta).
#
# Paired secrets: a service receives both or neither (one set without the other fails, even with
# --if-present, before anything is written), so that it never mixes two OAuth clients:
#   admin  GOOGLE_SSO_CLIENT_ID + GOOGLE_SSO_CLIENT_SECRET (the site's SSO client, GOU-1091; its
#          redirect URIs must list the admin's /login/oauth2/code/google).
#   api    R2_ACCESS_KEY_ID + R2_SECRET_ACCESS_KEY (the R2 token of the open data bucket, prod only,
#          GOU-2244; read by the publication on R2, GOU-2289).
#   api    GOOGLE_SSO_CLIENT_ID + GOOGLE_SSO_CLIENT_SECRET (same client, GOU-1393; its redirect
#          URIs must list the api's /login/oauth2/code/google).
#
# Beta-only secrets: never rendered in prod. With prod, the row is skipped silently when the secret is not set, and
# a set one fails before anything is written:
#   front-api  FRONT_API_SERVICE_LOGIN_TOKEN_SHA256 (SHA-256 of the token of the read-only service login of QA; the
#              token itself is in no GitHub Environment, docs/operations/beta-service-login.md).
#
# Required environment for apply: DEPLOY_SSH_HOST, DEPLOY_SSH_USER, DEPLOY_SSH_KEY.
set -eu

fail() { echo "::error::$*" >&2; exit 1; }

script_dir=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)

# <service> <secret> <kind> <target> <need>: see the table above.
SECRETS_TABLE='
api API_GOOGLE_API_JSON path-sa METRIKS_GSC_SERVICE_ACCOUNT_PATH=/etc/open4goods/secrets/metriks-gsc.json optional
api API_METRIKS_AWIN_PUBLISHER_ID digits METRIKS_AFFILIATION_AWIN_PUBLISHER_ID optional
api API_METRIKS_AWIN_API_TOKEN env METRIKS_AFFILIATION_AWIN_API_TOKEN optional
api API_METRIKS_EFFILIATION_API_KEY env METRIKS_AFFILIATION_EFFILIATION_API_KEY optional
api API_METRIKS_PSI_API_KEY env METRIKS_PSI_API_KEY optional
api API_EFFILIATION_API_KEY env AFFILIATIONCONFIG_EFFILIATIONAPIKEY optional
api API_VERTEX_API_JSON tree-sa gen-ai-config.google-api-json optional
api API_VERTEX_BATCH_JSON tree-sa vertex.batch.credentials-json optional
api API_OPENAI_API_KEY tree spring.ai.openai.api-key optional
api API_AWIN_ACCESS_TOKEN tree affiliation-config.awin-access-token optional
api API_AWIN_DATAFEED_KEY tree affiliation-config.awin-datafeed-key optional
api API_KWANKO_TOKEN tree affiliation-config.kwanko-token optional
api API_TRADETRACKER_API_KEY tree affiliation-config.tradetracker-api-key optional
api API_METRIKS_MATERIELNET_LOGIN tree metriks.affiliation.materielnet.login optional
api API_METRIKS_MATERIELNET_PASSWORD tree metriks.affiliation.materielnet.password optional
api API_TIMEONE_PARTNER_ID tree metriks.affiliation.timeone.partner-id optional
api API_TIMEONE_API_KEY tree metriks.affiliation.timeone.api-key optional
api API_EPREL_API_KEY tree eprel.api-key optional
api O4G_ICECAT_PASSWORD tree icecat-feature-config.password optional
api O4G_SBA_PASSWORD tree spring.boot.admin.client.password optional
api O4G_SBA_PASSWORD tree o4g.actuator.monitor.password optional
api O4G_INTERNAL_API_KEY tree admin-key optional
api API_METRIKS_KEY tree metriks-key optional
api API_METRIKS_PLAUSIBLE_API_KEY tree metriks.plausible.api-key optional
api AGENT_RUNNER_TOKEN tree questions.orchestrator.runner-token optional
api GOOGLE_SSO_CLIENT_ID tree spring.security.oauth2.client.registration.google.client-id optional
api GOOGLE_SSO_CLIENT_SECRET tree spring.security.oauth2.client.registration.google.client-secret optional
api O4G_ELASTICSEARCH_PASSWORD tree spring.elasticsearch.password source
api IMPACTSCORE_METHODOLOGY_OVERRIDES tree impactscore.methodology-version-overrides optional
api R2_ACCOUNT_ID tree open-data-config.publication.account-id optional
api R2_ACCESS_KEY_ID tree open-data-config.publication.access-key-id optional
api R2_SECRET_ACCESS_KEY tree open-data-config.publication.secret-access-key optional
ui O4G_SBA_PASSWORD tree spring.boot.admin.client.password optional
ui O4G_SBA_PASSWORD tree o4g.actuator.monitor.password optional
ui O4G_ELASTICSEARCH_PASSWORD tree spring.elasticsearch.password source
ui IMPACTSCORE_METHODOLOGY_OVERRIDES tree impactscore.methodology-version-overrides optional
ui OPEN_DATA_REDIRECT_BASE_URL tree open-data-config.redirect-base-url optional
front-api GOOGLE_SSO_CLIENT_ID env FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID required
front-api O4G_SBA_PASSWORD tree spring.boot.admin.client.password optional
front-api O4G_SBA_PASSWORD tree o4g.actuator.monitor.password optional
front-api FRONT_API_JWT_SECRET tree front.security.jwt-secret optional
front-api O4G_MACHINE_TOKEN tree front.security.shared-token optional
front-api O4G_INTERNAL_API_KEY tree front.affiliation-partners.api-key optional
front-api O4G_ICECAT_PASSWORD tree icecat-feature-config.password optional
front-api O4G_MAIL_PASSWORD tree spring.mail.password optional
front-api O4G_CAPTCHA_SECRET tree captcha.secret-key optional
front-api FRONT_API_GITHUB_TOKEN tree feedback.github.access-token optional
front-api FRONT_API_CSS_SA_JSON tree-sa front.css.sync.service-account-json optional
front-api FRONT_API_METRIKS_KEY tree front.security.metriks-key optional
front-api FRONT_API_SERVICE_LOGIN_TOKEN_SHA256 tree front.security.service-login.token-sha256 optional
front-api O4G_ELASTICSEARCH_PASSWORD tree spring.elasticsearch.password source
front-api IMPACTSCORE_METHODOLOGY_OVERRIDES tree impactscore.methodology-version-overrides optional
front-api OPEN_DATA_PUBLIC_BASE_URL tree open-data-config.public-base-url optional
mcp-server O4G_MACHINE_TOKEN tree mcp.shared-token optional
mcp-server O4G_SBA_PASSWORD tree spring.boot.admin.client.password optional
admin O4G_SBA_PASSWORD tree spring.boot.admin.instance-auth.default-password optional
admin O4G_SBA_PASSWORD tree o4g.sba.registration.password optional
admin O4G_MAIL_PASSWORD tree spring.mail.password optional
admin GOOGLE_SSO_CLIENT_ID tree spring.security.oauth2.client.registration.google.client-id optional
admin GOOGLE_SSO_CLIENT_SECRET tree spring.security.oauth2.client.registration.google.client-secret optional
frontend GOOGLE_SSO_CLIENT_ID env NUXT_GOOGLE_OAUTH_CLIENT_ID required
frontend GOOGLE_SSO_CLIENT_SECRET env NUXT_GOOGLE_OAUTH_CLIENT_SECRET required
frontend O4G_MACHINE_TOKEN env NUXT_MACHINE_TOKEN optional
frontend O4G_MACHINE_TOKEN env MACHINE_TOKEN optional
frontend FRONT_API_JWT_SECRET env FRONT_SECURITY_JWT_SECRET optional
frontend API_METRIKS_KEY env NUXT_METRIKS_API_KEY optional
frontend FRONT_API_METRIKS_KEY env NUXT_METRIKS_FRONT_API_KEY optional
agent-runner AGENT_RUNNER_TOKEN env RUNNER_TOKEN optional
agent-runner AGENT_RUNNER_ANTHROPIC_API_KEY env ANTHROPIC_API_KEY optional
agent-runner AGENT_RUNNER_CODEX_API_KEY env CODEX_API_KEY optional
infra INFRA_KIBANA_SYSTEM_PASSWORD env INFRA_KIBANA_SYSTEM_PASSWORD source
infra INFRA_KIBANA_ENCRYPTION_KEY env INFRA_KIBANA_ENCRYPTION_KEY source
infra INFRA_PLAUSIBLE_SECRET_KEY_BASE env PLAUSIBLE_SECRET_KEY_BASE source
infra INFRA_PLAUSIBLE_PG_PASSWORD env PLAUSIBLE_PG_PASSWORD source
infra INFRA_CLICKHOUSE_PASSWORD env CLICKHOUSE_PASSWORD source
infra INFRA_GOOGLE_CLIENT_ID env GOOGLE_CLIENT_ID source
infra INFRA_GOOGLE_CLIENT_SECRET env GOOGLE_CLIENT_SECRET source
'

# <service> <secret> <secret>: see "Paired secrets" above.
PAIRS_TABLE='
admin GOOGLE_SSO_CLIENT_ID GOOGLE_SSO_CLIENT_SECRET
api GOOGLE_SSO_CLIENT_ID GOOGLE_SSO_CLIENT_SECRET
api R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY
'

# Secrets that never leave the beta: see "Beta-only secrets" above.
BETA_ONLY_SECRETS='FRONT_API_SERVICE_LOGIN_TOKEN_SHA256'

if_present=false
with_source=false
while [ "$#" -gt 0 ]; do
  case "$1" in
    --if-present) if_present=true ;;
    --source) with_source=true ;;
    *) break ;;
  esac
  shift
done
[ "$#" -eq 3 ] || fail "Usage: $0 [--if-present] [--source] <check|apply> <beta|prod> <service>"
action=$1
env_name=$2
service=$3
case "$action" in
  check | apply) ;;
  *) fail "Unknown action: $action (check or apply)" ;;
esac
case "$env_name" in
  beta | prod) ;;
  *) fail "Unknown environment: $env_name (beta or prod)" ;;
esac
case "$service" in
  api | ui | front-api | mcp-server) host_service=$service ;;
  admin) host_service=sbadmin ;;
  frontend | agent-runner | infra) host_service=$service ;;
  *) fail "Unknown service: $service (api, ui, front-api, mcp-server, admin, frontend, agent-runner or infra)" ;;
esac

if [ "$service" = frontend ] || [ "$service" = agent-runner ]; then
  spring=false
  env_file=/etc/open4goods/$service.env
elif [ "$service" = infra ]; then
  spring=false
  env_file=/etc/open4goods/infra.env
else
  spring=true
  env_file=/etc/open4goods/$host_service.env
  tree_dir=/etc/open4goods/secrets/$host_service
fi

summary() {
  echo "$*"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    echo "$*" >> "$GITHUB_STEP_SUMMARY"
  fi
}

is_set() {
  [ -n "$(printenv "$1" || true)" ]
}

# Words of $2 contain $1.
contains() {
  case " $2 " in
    *" $1 "*) return 0 ;;
    *) return 1 ;;
  esac
}

# Rows of this service whose secret is set (one per line), and the secrets not set.
rows=
missing=
while read -r row_service secret kind target need; do
  [ "$row_service" = "$service" ] || continue
  # A `source` row is the business of infraSecrets.yml only, and only that (see --source).
  if [ "$need" = source ]; then
    [ "$with_source" = true ] || continue
  else
    [ "$with_source" = false ] || continue
  fi
  if [ "$env_name" = prod ] && contains "$secret" "$BETA_ONLY_SECRETS"; then
    is_set "$secret" && fail "$secret is a beta-only secret: never set nor map it for prod"
    continue
  fi
  if is_set "$secret"; then
    rows="$rows$secret $kind $target
"
    continue
  fi
  contains "$secret" "$missing" && continue
  missing="${missing:+$missing }$secret"
  if [ "$need" = required ] && [ "$if_present" = false ]; then
    fail "$secret is empty or missing from the $env_name GitHub Environment (required for $service)"
  fi
  echo "::warning::$secret is not set in the $env_name GitHub Environment: not rendered for $service (a previous render is kept)."
done <<EOF
$SECRETS_TABLE
EOF

# A pair is set as a whole or not at all, whatever --if-present says.
while read -r pair_service first second; do
  [ "$pair_service" = "$service" ] || continue
  first_set=false
  second_set=false
  is_set "$first" && first_set=true
  is_set "$second" && second_set=true
  [ "$first_set" = "$second_set" ] ||
    fail "$first and $second go together for $service: set both or neither in the $env_name GitHub Environment"
done <<EOF
$PAIRS_TABLE
EOF

# Checks every set secret before anything is written; the value is never printed.
while read -r secret kind target; do
  [ -n "$secret" ] || continue
  case "$kind" in
    tree)
      # Any value; the property name becomes a file name under /etc/open4goods/ (push-remote-file.sh).
      ;;
    tree-sa | path-sa)
      if [ "$kind" = tree-sa ]; then
        file=$tree_dir/$target
      else
        file=${target#*=}
      fi
      "$script_dir/push-remote-file.sh" --service-account-json --validate-only "$file" "$secret" >/dev/null
      ;;
    env | digits)
      case "$(printenv "$secret")" in
        *[!A-Za-z0-9/._-]*) fail "$secret contains characters outside [A-Za-z0-9/._-] (rendered as an env line for $service)" ;;
      esac
      if [ "$kind" = digits ]; then
        case "$(printenv "$secret")" in
          *[!0-9]*) fail "$secret must contain digits only" ;;
        esac
      fi
      ;;
    *) fail "Unknown kind $kind for $secret" ;;
  esac
done <<EOF
$rows
EOF

if [ -z "$rows" ]; then
  echo "No secret of $service is set in the $env_name GitHub Environment."
else
  echo "Secrets of $service set in $env_name are well-formed:"
  while read -r secret kind target; do
    [ -n "$secret" ] && echo "- $secret -> ${target%%=*} ($kind)"
  done <<EOF
$rows
EOF
fi

[ "$action" = apply ] || exit 0

summary "### Secrets rendered for $service ($env_name)"
summary ""

# Identifiers only, read from the validated JSON through a pipe: never the key itself.
service_account_summary() {
  client_email=$(printenv "$1" | jq -r '.client_email')
  key_id=$(printenv "$1" | jq -r '.private_key_id // "unknown"' | cut -c1-8)
  summary "- $1: service account $client_email (private_key_id ${key_id}...)"
}

env_pairs=
while read -r secret kind target; do
  [ -n "$secret" ] || continue
  case "$kind" in
    tree | tree-sa)
      # The file content is the property value: no trailing newline (Spring Boot keeps it on multi-line values).
      option=--exact
      [ "$kind" = tree-sa ] && option="--exact --service-account-json"
      # shellcheck disable=SC2086 # $option holds flags only, split on purpose.
      result=$("$script_dir/push-remote-file.sh" $option "$tree_dir/$target" "$secret")
      summary "- $result ($secret)"
      [ "$kind" = tree-sa ] && service_account_summary "$secret"
      ;;
    path-sa)
      result=$("$script_dir/push-remote-file.sh" --service-account-json "${target#*=}" "$secret")
      summary "- $result ($secret)"
      service_account_summary "$secret"
      # The path line, as a pair whose "secret" is the literal path (exported below).
      env_pairs="$env_pairs ${target%%=*}=@${target#*=}"
      ;;
    env | digits)
      env_pairs="$env_pairs $target=$secret"
      ;;
  esac
done <<EOF
$rows
EOF

# Spring services always get their config tree import, even with no tree file yet: publish-jars.sh
# sources every service's env file in the same shell, so a service without the line would inherit the
# import of the service started before it.
if [ "$spring" = true ]; then
  env_pairs="$env_pairs SPRING_CONFIG_IMPORT=@optional:configtree:$tree_dir/"
fi

# The frontend's and the agent runner's env files are only read through the compose file deployed by
# open4goods-config (GOU-1694): never render secrets that the next publish would leave out of the container.
compose_check() {
  : "${DEPLOY_SSH_HOST:?DEPLOY_SSH_HOST is required}"
  : "${DEPLOY_SSH_USER:?DEPLOY_SSH_USER is required}"
  : "${DEPLOY_SSH_KEY:?DEPLOY_SSH_KEY is required}"
  compose_file=/opt/open4goods/latest/$env_name/docker-compose.$service.yml
  check_dir=$(mktemp -d)
  (umask 077 && printf '%s\n' "$DEPLOY_SSH_KEY" > "$check_dir/id")
  # The pattern has no leading slash: the path is matched, not rewritten (scripts/tests/push-remote-file.test.sh).
  reads=$(ssh -i "$check_dir/id" -o BatchMode=yes -o StrictHostKeyChecking=accept-new \
    -o UserKnownHostsFile="$check_dir/known_hosts" "$DEPLOY_SSH_USER@$DEPLOY_SSH_HOST" \
    "if grep -q 'etc/open4goods/$service\\.env' '$compose_file'; then echo reads; fi" || true)
  rm -rf "$check_dir"
  [ "$reads" = reads ] ||
    fail "$compose_file does not read $env_file (or the host is unreachable): deploy open4goods-config to $env_name first (GOU-1694)"
}

if [ -n "$env_pairs" ]; then
  if [ "$service" = frontend ] || [ "$service" = agent-runner ]; then
    compose_check
  fi
  keys=
  for pair in $env_pairs; do
    keys="$keys ${pair%%=*}"
  done
  # Each env key is mapped from its secret (or set to a literal after '@') in a subshell: export is a
  # builtin, so no value reaches a command line.
  # shellcheck disable=SC2086 # $keys holds key names only, split on purpose.
  env_result=$(
    for pair in $env_pairs; do
      source=${pair#*=}
      case "$source" in
        @*) export "${pair%%=*}=${source#@}" ;;
        *) export "${pair%%=*}=$(printenv "$source")" ;;
      esac
    done
    "$script_dir/push-remote-env.sh" "$env_file" $keys
  )
  summary "- $env_result"
fi

if [ -n "$missing" ]; then
  summary "- Not set in $env_name, not rendered: $missing"
fi
