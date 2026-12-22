# Beta service login (read-only admin session for QA)

Context: GOU-4875, GOU-4879 (approved by the owner on 2026-12-22). nudger.fr signs in through Google SSO only, which a
headless browser cannot use. `POST /auth/service` gives QA a short, read-only session on the admin pages of
`https://beta.nudger.fr`.

This document never lists a token or a fingerprint.

## Principle

1. QA calls `POST https://beta.nudger.fr/auth/service` with the token in the `X-Service-Token` header, and passes the
   beta gate as usual (`X-Nudger-Beta-Access`).
2. The Nuxt server (`frontend/server/routes/auth/service.post.ts`) relays the header to front-api.
3. front-api (`ServiceLoginService`) compares the SHA-256 of the token with the configured fingerprint and signs an
   access token: subject `qa-service`, `amr=service`, role `ROLE_ADMIN_READ` alone, 30 minutes.
4. Nuxt sets it as the `httpOnly` access token cookie and answers 204. There is no refresh token, and no token in the
   body.

| Answer | Meaning                                                                                       |
| ------ | --------------------------------------------------------------------------------------------- |
| 204    | Session opened                                                                                |
| 401    | Token missing or wrong                                                                        |
| 404    | The login does not exist here: production, switched off, or no valid fingerprint rendered yet |
| 502    | front-api did not answer                                                                      |

## Limits

- **Beta only.** front-api answers 404 unless `front.security.service-login.enabled` is on (`application-beta.yml`
  only), the fingerprint is valid, the `beta` Spring profile is active and the `prod` one is not. The profile comes
  from `jvm-launch.sh`: turning the property on in production by mistake opens nothing
  (`ServiceLoginSecurityTest`). `render-service-secrets.sh` also refuses to render the fingerprint for `prod`.
- **Refused by the production Nuxt server** even with a valid signature: a token with `amr=service` is accepted only
  while `NUXT_BETA_ACCESS_ENABLED` is `true`.
- **Read only.** `ROLE_ADMIN_READ` is not an editor role. The Nuxt server accepts it in `GET` and `HEAD`, on the routes
  that opt in: `/api/metriks/**` today. `/admin/questions` stays closed. front-api gives this role no right: 403 on the
  actuators, the cache reset and the editor routes.
- **30 minutes at most, never renewed.** `front.security.service-login.session-duration` can only be shorter: above
  30 minutes, front-api does not start. `/auth/refresh` refuses a service token.

## Create the token

Two values, in two places. The token is never written in GitHub, and front-api never knows it.

| Value                 | Name                                   | Place                                                                 |
| --------------------- | -------------------------------------- | --------------------------------------------------------------------- |
| Token (clear)         | `NUDGER_BETA_SERVICE_TOKEN`            | Paperclip secret, given to the QA agent only                          |
| SHA-256 of that token | `FRONT_API_SERVICE_LOGIN_TOKEN_SHA256` | `beta` GitHub Environment of `open4good/open4goods`, never the `prod` one |

Neither value is displayed. On a trusted machine, with `gh` signed in:

```bash
umask 077
token_file=$(mktemp)
openssl rand -hex 32 | tr -d '\n' > "$token_file"
sha256sum < "$token_file" | cut -d ' ' -f 1 | tr -d '\n' \
  | gh secret set FRONT_API_SERVICE_LOGIN_TOKEN_SHA256 --env beta --repo open4good/open4goods
xclip -selection clipboard < "$token_file"   # macOS: pbcopy < "$token_file"
# Paste into the Paperclip secret NUDGER_BETA_SERVICE_TOKEN, then:
shred -u "$token_file"                       # macOS: rm -P "$token_file"
```

The fingerprint is taken without a trailing line break, as `tr -d '\n'` removed it from the token. Then render it and
restart front-api: Actions > "Service secrets (render + restart)", `env=beta`, `service=front-api`, `mode=apply`. The
next beta deploy of the Spring services does it too. Until then, the login answers 404.

## Use it (QA)

Export `BETA_ACCESS_TOKEN` and `NUDGER_BETA_SERVICE_TOKEN` from the Paperclip secrets.

- **Content review**: `pnpm content:review https://beta.nudger.fr/metriks`. The session is opened before the navigation
  when the URL is on `https://beta.nudger.fr`.
- **Playwright script**, in `frontend/`: prepare each new context before its first page.

  ```ts
  import { chromium } from '@playwright/test'
  import { prepareBetaContext } from './scripts/content-review/beta-session.ts'

  const url = 'https://beta.nudger.fr/metriks'
  const browser = await chromium.launch()
  const context = await browser.newContext()
  await prepareBetaContext(context, url)
  const page = await context.newPage()
  await page.goto(url)
  ```

- **HTTP check**, without a token on the command line:

  ```bash
  jar=$(mktemp)
  printf 'header = "X-Nudger-Beta-Access: %s"\nheader = "X-Service-Token: %s"\n' \
    "$BETA_ACCESS_TOKEN" "$NUDGER_BETA_SERVICE_TOKEN" \
    | curl -sS -K - -c "$jar" -o /dev/null -w '%{http_code}\n' -X POST https://beta.nudger.fr/auth/service
  printf 'header = "X-Nudger-Beta-Access: %s"\n' "$BETA_ACCESS_TOKEN" \
    | curl -sS -K - -b "$jar" -o /dev/null -w '%{http_code}\n' https://beta.nudger.fr/api/metriks/live
  rm -f "$jar"
  ```

After 30 minutes, the data routes answer 401: open a new session.

Never publish a Playwright trace, a HAR file, a `storageState` file or `curl -v` output of such a session: they hold the
cookie or the headers. A raw error of `context.request` lists the request headers too; `prepareBetaContext` replaces it
with a message without them.

## Open another admin page to this session

Page by page, and only for what it reads:

1. Server route: `requireAdminAccess(event, { allowReadOnlySession: true })`. Without the option, the session gets a
   403. With it, only `GET` and `HEAD` pass: check that no `GET` of the route writes anything.
2. Page: accept `hasAdminReadAccess(roles)` next to `hasAdminAccess(...)`, as `useMetriksAccess` does, and hide the
   write actions from a session without `hasAdminAccess`.
3. Tests: the route accepts the session in `GET` and refuses `POST` (`server/middleware/metriks-auth.spec.ts` is the
   model).

A route that forwards the visitor's own token to front-api, such as the questions editor, stays refused by front-api:
opening it means giving `ROLE_ADMIN_READ` a right there, which needs a new decision.

## Rotate and revoke

**Deleting the GitHub secret does not revoke the token**: `render-service-secrets.sh` does not render a missing secret
and keeps the previous file on the host. Revoking is a replacement followed by a render and a restart.

- **Rotate**: run "Create the token" again. The old token stops working when front-api restarts.
- **Close the login**: set `FRONT_API_SERVICE_LOGIN_TOKEN_SHA256` to `revoked` (any value that is not a SHA-256), then
  run "Service secrets (render + restart)" with `env=beta`, `service=front-api`, `mode=apply`, and check that
  `POST /auth/service` answers 404. Only then may the GitHub secret and the Paperclip secret be deleted.

A session already open lasts until its 30 minutes are over. To cut it at once, rotate `FRONT_API_JWT_SECRET` on the beta
(`service=all`), which signs everyone out.
