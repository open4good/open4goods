# Google SSO OAuth clients

Context: GOU-317. The Nuxt BFF exchanges the Google authorization code
**server-side** with a confidential OAuth **"Web"** client (`client_secret` +
PKCE as defense in depth). A "Desktop" client only supports loopback redirect
URIs and cannot be used once the redirect URI is `https://beta.nudger.fr/...`
or `https://nudger.fr/...`.

## Variables per environment

The frontend is deployed as a built Nuxt artifact
(`node .output/server/index.mjs`): Nuxt resolves `runtimeConfig` expressions
**at build time**, so a bare env var (e.g. `GOOGLE_SSO_ENABLED`) read in
`nuxt.config.ts` is frozen into the artifact during `pnpm build` and has
**no effect** when set on the running container afterwards. Only the
`NUXT_`-prefixed names below are read by Nuxt's runtime config override
mechanism and are safe to set on an already-built deployment; they are the
names to pose in the frontend's runtime environment (container env, beta,
etc.).

| App       | Variable (runtime, pose this)         | Purpose                                                              |
| --------- | -------------------------------------- | ---------------------------------------------------------------------- |
| frontend  | `NUXT_PUBLIC_GOOGLE_SSO_ENABLED`       | Master switch for the login button and the `/auth/google*` routes.     |
| frontend  | `NUXT_GOOGLE_OAUTH_CLIENT_ID`          | OAuth "Web" client id. Not a secret, but must match front-api's value. |
| frontend  | `NUXT_GOOGLE_OAUTH_REDIRECT_URI`       | Redirect URI for this environment, must be registered on the client.  |
| frontend  | `NUXT_GOOGLE_OAUTH_EXTRA_REDIRECT_URIS` | Redirect URIs of the other hosts of this environment (see [Several hosts](#several-hosts-in-one-environment)). Empty by default. |
| frontend  | `NUXT_GOOGLE_OAUTH_CLIENT_SECRET`      | OAuth "Web" client secret. Server-only, never exposed to the browser.  |
| front-api | `FRONT_SECURITY_GOOGLE_SSO_ENABLED`    | Enables the `/auth/google` ID-token verification endpoint.             |
| front-api | `FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID`  | Expected audience when verifying the Google ID token.                |

The frontend also reads unprefixed `GOOGLE_SSO_ENABLED` / `GOOGLE_OAUTH_*`
build-time fallbacks (useful for local dev run via `pnpm dev`, which
re-evaluates `nuxt.config.ts` on every start), but these have no effect once
the app is built: always use the `NUXT_*` names above for a deployed
artifact.

Switches and redirect URIs stay in `open4goods-config`. The client id and
secret come from the `beta` GitHub Environment on beta (see
[Beta source](#beta-source-github-environment)) and from the `prod`
GitHub Environment in production (see
[Production source](#production-source-github-environment)). This document
never lists real client ids, secrets, or fingerprints.

## Beta source: GitHub Environment

Decision of 2026-10-20 (GOU-501, GOU-767, ADR-0006): on beta, the Google
"Web" client comes from the `beta` GitHub Environment of
`open4good/open4goods`, the single source of the client id:

| Environment secret          | Rendered as                          | File on the beta host                          | Rendered by                                  |
| --------------------------- | ------------------------------------ | ---------------------------------------------- | -------------------------------------------- |
| `GOOGLE_SSO_CLIENT_ID`      | `NUXT_GOOGLE_OAUTH_CLIENT_ID`        | `/etc/open4goods/frontend.env`                 | `frontend-ci.yml`, before `publish-frontend.sh` |
| `GOOGLE_SSO_CLIENT_SECRET`  | `NUXT_GOOGLE_OAUTH_CLIENT_SECRET`    | `/etc/open4goods/frontend.env`                 | `frontend-ci.yml`, before `publish-frontend.sh` |
| `GOOGLE_SSO_CLIENT_ID`      | `FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID` | `/etc/open4goods/front-api.env`               | `testAndPublishBeta.yml`, before `publish-jars.sh` |

`scripts/deploy/render-service-secrets.sh` (table of
[Service secrets](prod-service-secrets.md), GOU-1041) renders them through
`scripts/deploy/push-remote-env.sh`, which replaces only these keys in the
target file: values travel through SSH stdin (never a command line, an artifact or a
log), the file is rebuilt atomically with mode 600. These keys are no longer
in `open4goods-config` `configs/beta/*`.

- front-api: `jvm-launch.sh` sources `/etc/open4goods/front-api.env`, which
  sits outside the tree that `open4goods-config`'s deploy rsyncs with
  `--delete`, so it survives config deploys and `publishJars.yml` restarts.
  The OS environment variable also beats `application-active.yml`.
- frontend: the compose file (owned by `open4goods-config`) reads
  `config/beta/frontend/.env`, rewritten by every config deploy, then
  `/etc/open4goods/frontend.env`, whose values win (GOU-1694). That file sits
  outside the rsynced tree too, so the client survives config deploys and a
  manual `publish-frontend.sh` recreates the containers with it. Before
  `open4goods-config` reads this file on a host, the render refuses to run
  there (migration order:
  [Frontend env file](prod-service-secrets.md#frontend-env-file)).

## Production source: GitHub Environment

Decision of 2026-10-21 (GOU-255, GOU-826, ADR-0006): in production, the same
Google "Web" client as beta comes from the `prod` GitHub Environment of
`open4good/open4goods`. The `release` job of `releaseDeployProd.yml` declares
`environment: prod`:

| Environment secret          | Rendered as                          | File on the prod host                          | Rendered by                                  |
| --------------------------- | ------------------------------------ | ---------------------------------------------- | -------------------------------------------- |
| `GOOGLE_SSO_CLIENT_ID`      | `NUXT_GOOGLE_OAUTH_CLIENT_ID`        | `/etc/open4goods/frontend.env`                 | `releaseDeployProd.yml`, before `publish-frontend.sh` |
| `GOOGLE_SSO_CLIENT_SECRET`  | `NUXT_GOOGLE_OAUTH_CLIENT_SECRET`    | `/etc/open4goods/frontend.env`                 | `releaseDeployProd.yml`, before `publish-frontend.sh` |
| `GOOGLE_SSO_CLIENT_ID`      | `FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID` | `/etc/open4goods/front-api.env`               | `releaseDeployProd.yml`, before `publish-jars.sh` |

The rendering steps use `scripts/deploy/render-service-secrets.sh` (same
guarantees as beta) and only run with `mode=release`. The first step of the
job, "Check Google SSO secrets", runs in every mode, including `mode=test`: it
fails when either secret is empty or holds characters the script would reject,
without any SSH access and without printing a value. A `mode=test` rehearsal
therefore proves the `prod` Environment is ready.

The release runs the render script of the commit the workflow runs from
(checked out into `deploy-tools/`), not the one of the deployed ref (GOU-1041).

Other service secrets, rendered by the same deploys and by the dispatchable
`serviceSecrets.yml` (beta and prod), are listed in
[Service secrets](prod-service-secrets.md).

As on beta, `/etc/open4goods/front-api.env` and
`/etc/open4goods/frontend.env` survive config deploys, whenever they run: an
`open4goods-config` deploy after the release no longer drops the frontend's
client (GOU-1689, GOU-1694), and a manual `publish-frontend.sh` keeps it.

## Client id consistency

`FRONT_SECURITY_GOOGLE_SSO_CLIENT_ID` (front-api) **must** carry the exact
same "Web" client id as `NUXT_GOOGLE_OAUTH_CLIENT_ID` (frontend). front-api checks
the ID token audience (`aud`) against this value: a mismatch makes every
Google login fail the verification step even though the code exchange with
Google succeeded.

## Role allowlist (front-api)

Context: GOU-945, GOU-949. Once the ID token is verified, front-api grants
roles only to the e-mail addresses listed in
`front.security.google-sso.role-allowlist` (deny by default). The allowlist
lives in `open4goods-config`, next to the `google-sso.enabled` switch.

Each key is an e-mail address and **must be quoted and bracketed** in YAML:

```yaml
front:
  security:
    google-sso:
      role-allowlist:
        "[john.doe@example.com]": [ROLE_SITEEDITOR]
        "[jane.roe@example.org]": [ROLE_SITEEDITOR, XWIKIADMINGROUP]
```

Without brackets (`john.doe@example.com: [...]`), Spring Boot drops the `@`
while binding the map key: the entry becomes `john.doeexample.com`, never
matches a login, and every Google login of that user gets a 401.

- Keys are lower-cased on binding; the lookup ignores case.
- At startup, when Google SSO is enabled, front-api logs an `ERROR` for every
  key without `@` (masked, e.g. `j***`) and reminds the `"[adresse@domaine]"`
  notation. It logs a `WARN` when the allowlist is empty. The application
  still starts, so a bad allowlist does not take the rest of front-api down.
- Every refused Google login logs a `WARN`
  `Google SSO login refused (401): <reason>` (issuer, audience, nonce,
  unverified e-mail, token verification failure, or e-mail absent from the
  allowlist). The ID token and the nonce are never logged; the e-mail is
  masked (`j***@example.com`).

## Redirect URIs to register on the "Web" client

Register all of the following on the Google Cloud Console (project
`nudger-fr`, no. 928293707432) for the "Web" OAuth client `nudger-sso-web`
(client ID `928293707432-...`, created on 02/12, with the 8 URIs below):

- `http://localhost:3000/auth/google/callback` (local dev, default Nuxt port)
- `http://127.0.0.1:4100/auth/google/callback` (agents' dev port range)
- `https://beta.nudger.fr/auth/google/callback`
- `https://nudger.fr/auth/google/callback`
- `https://beta.sb-admin.nudger.fr/login/oauth2/code/google` (admin, beta, GOU-1091)
- `https://sb-admin.nudger.fr/login/oauth2/code/google` (admin, prod, GOU-1091)
- `https://beta.api.nudger.fr/login/oauth2/code/google` (api, beta, GOU-1393)
- `https://api.nudger.fr/login/oauth2/code/google` (api, prod, GOU-1393)

Each URI of `NUXT_GOOGLE_OAUTH_EXTRA_REDIRECT_URIS` must be registered too,
before the key is set: see
[Several hosts](#several-hosts-in-one-environment).

History: the former project `nudger-1711055953849` was suspended by Google on
29/11 (credentials leak, GOU-3153); its client `93360794577-...` answers
`disabled_client`. Reference: `runbook` document of GOU-3153.

The admin (Spring Boot Admin, `sbadmin`) reuses this client since GOU-1091:
`render-service-secrets.sh` writes `GOOGLE_SSO_CLIENT_ID` / `_SECRET` to its
config tree (`spring.security.oauth2.client.registration.google.*`). Its
redirect URI is Spring Security's default `{baseUrl}/login/oauth2/code/google`
(`server.forward-headers-strategy: FRAMEWORK`, no context path). It exchanges
the code server-side, so no JavaScript origin is needed.

The api (`api.nudger.fr`) reuses it too since GOU-1393, with the same
config tree keys and the same default redirect URI. api runs with
`server.forward-headers-strategy: NATIVE` (Tomcat `RemoteIpValve`): the proxy
must send `X-Forwarded-Proto: https` (and the public host, as `Host` or
`X-Forwarded-Host`) from a loopback or private address, otherwise the
redirect URI sent to Google starts with `http://` and Google refuses it.
`ApiGoogleSsoAccessTest` proves the `https://<host>/login/oauth2/code/google`
URI behind these headers.

A "Web" client also accepts `http://localhost` redirect URIs, so the existing
local flow keeps working unchanged.

## Several hosts in one environment

Context: GOU-5327. The cookie of a login attempt belongs to the host that
started it, so Google must send the browser back to that same host. When one
frontend serves several hosts (beta hosts of the other editions), list their
**complete** redirect URIs, separated by commas:

```bash
NUXT_GOOGLE_OAUTH_EXTRA_REDIRECT_URIS=https://beta-be.nudger.fr/auth/google/callback,https://beta-at.nudger.fr/auth/google/callback
```

- `/auth/google` and `/auth/google/callback` send the listed URI whose host is
  the host of the request (`X-Forwarded-Host`, else `Host`). Any other host
  uses `NUXT_GOOGLE_OAUTH_REDIRECT_URI`, which stays required.
- The header only selects an entry of the list: it is never copied into a URI.
  An entry that is not a complete URL is ignored.
- Register each URI on the "Web" client first (Google Cloud Console, project
  `nudger-fr`, client `nudger-sso-web`, "Authorized redirect URIs"), exactly
  as in the key. Otherwise Google answers `redirect_uri_mismatch`.
- Cookies stay on their host: one login per host. Do not add
  `Domain=nudger.fr`, which would send the beta sessions to production.
- The key is server-only and is set in `open4goods-config`
  `configs/beta/frontend/.env`. Production has one host: leave it empty.

## Role allowlist (api)

Context: GOU-1392, GOU-1393. api.nudger.fr is "pure Google SSO" for people:
no password form, no generated `user`, and HTTP Basic only for the Spring
Boot Admin monitor on `/actuator/**`. A Google login gets in only when its
e-mail is verified and listed in `api.security.google-sso.role-allowlist`
(deny by default, 403 otherwise). The values are api authorities, as checked
by its `@PreAuthorize`: `ROLE_USER` (any page, Swagger UI), `XWIKIADMINGROUP`
(admin endpoints and Actuator), `XWIKIALLGROUP`, `ROLE_TESTER`. Note that
`XWIKIADMINGROUP` has no `ROLE_` prefix here, unlike the admin console's
`ROLE_XWIKIADMINGROUP`.

```yaml
api:
  security:
    google-sso:
      role-allowlist:
        "[jane.roe@example.org]": [ROLE_USER, XWIKIADMINGROUP]
```

The keys need the same brackets and quotes as front-api's: at startup, api
logs an `ERROR` for every key without `@` (masked) and a `WARN` for an empty
allowlist. A refused login logs a `WARN` `Google SSO login refused (403)`
without the e-mail.

Anonymous access: a browser navigation (`Accept: text/html`) is redirected
to `/oauth2/authorization/google`; any other call (curl, `Accept: */*`,
JSON) gets a bare 401 without `WWW-Authenticate`, so `publish-jars.sh` and the
monitoring that expect a 401 on `/` are unchanged. API keys (`Authorization`
header or parameter) are unchanged.

## Beta access (GOU-3897)

Method D2 of GOU-3820: the beta site `beta.nudger.fr` is gated by the site's
own Google SSO instead of HTTP Basic. Caddy (fleet) calls
`GET /_beta-access/check` of the frontend by `forward_auth` on each request,
with the visitor's cookies, `X-Forwarded-Method` and `X-Forwarded-Uri`. No new
OAuth client, allowlist or secret: the check verifies front-api's access token
cookie with `FRONT_SECURITY_JWT_SECRET`, as `/api/metriks` does.

| Session (cookies of the site's SSO)                                 | `/_beta-access/check` answers                              |
| ------------------------------------------------------------------- | ---------------------------------------------------------- |
| Valid access token with a role of `NUXT_BETA_ACCESS_ROLES`          | 204: Caddy serves the request                              |
| Access token expired or absent, refresh cookie present              | 302 to `/_beta-access/refresh?redirect=<uri>`              |
| No session, `GET` navigation that accepts `text/html`               | 302 to `/auth/google?redirect=<uri>`                       |
| Valid access token without the role                                 | 403                                                        |
| Any other case (fetch or JSON call, forged token without HTML nav)  | 401                                                        |

- `/_beta-access/refresh` calls front-api's `POST /auth/refresh` (same code as
  `POST /auth/refresh` of the frontend), sets the new cookies and returns to
  the page. When front-api rejects the refresh token (4xx), it drops both
  cookies and sends the browser to `/auth/google`; on an outage (5xx,
  network), it keeps them and sends the browser to `/auth/google` too.
- An open page renews its session with `POST /auth/refresh` (GOU-4887). Caddy does not exempt that path: the check sends
  the call to `/_beta-access/refresh`, which renews the cookies, and the page takes its new state at its next check, a
  minute later.
- `<uri>` comes from `X-Forwarded-Uri` (or the `redirect` parameter of the
  refresh route) and passes `isSafeRedirectTarget`: anything else than a
  same-origin path (`//host`, `https://...`, backslash, control character)
  falls back to `/`.
- Both routes answer 404 while `NUXT_BETA_ACCESS_ENABLED` is not `true`: the
  code ships to production with the release train, switched off. Production
  has no `forward_auth`.
- `ROLE_BETA_ACCESS` is distinct from the edit roles: it is granted per
  e-mail in front-api's [role allowlist](#role-allowlist-front-api), without
  `ROLE_SITEEDITOR`.
- A missing `FRONT_SECURITY_JWT_SECRET` makes the check answer 500 (logged):
  the gate never opens without the key.

| App      | Variable (runtime, pose this) | Default            | Purpose                                         |
| -------- | ----------------------------- | ------------------ | ----------------------------------------------- |
| frontend | `NUXT_BETA_ACCESS_ENABLED`    | `false`            | Turns `/_beta-access/*` on, and accepts the [service session](beta-service-login.md). Beta only. |
| frontend | `NUXT_BETA_ACCESS_ROLES`      | `ROLE_BETA_ACCESS` | Comma separated roles that open the beta.       |

Both keys are server-only (not under `runtimeConfig.public`) and are set in
`open4goods-config` `configs/beta/frontend/.env`. Caddy lets
`/auth/google`, `/auth/google/callback` and `/_beta-access/*` through without
the check, otherwise the login would loop.

## Where the secret lives

`NUXT_GOOGLE_OAUTH_CLIENT_SECRET` comes from the `GOOGLE_SSO_CLIENT_SECRET`
secret of the `beta` GitHub Environment on beta and of the `prod` GitHub
Environment in production. It is never committed to this repository, never logged, and never
present in any `public` runtime config key.

## Rollout status

- Local dev: works with the "Web" client (code exchange includes
  `client_secret`).
- beta.nudger.fr: client id and secret rendered from the `beta` GitHub
  Environment at deploy time (GOU-767).
- Production (nudger.fr): client id and secret rendered by
  `releaseDeployProd.yml` from the `prod` GitHub Environment (GOU-826).
  The `google-sso.enabled` switches stay in `open4goods-config`.
