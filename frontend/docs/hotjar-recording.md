# Hotjar recording gate

> **Hotjar is off since 2026-12-24** (GOU-5124): `HOTJAR_MODE` is `'never'` in
> `nuxt.config.ts`. Hotjar never loads, `?record` sets no cookie and does not
> redirect, and the footer shows no recording chip, even in a browser that still
> holds the `hotjar_record` cookie. To turn it back on, set `HOTJAR_MODE` to
> `'query'` and release the frontend.

In `query` mode, this frontend uses an opt-in gate: Hotjar only records visitors
who open a page with `?record`.

## How it works in `query` mode

1. When a page is requested with `?record`, the route middleware
   (`app/middleware/record.global.ts`):
   - sets a `hotjar_record=true` cookie (90 days),
   - redirects to the same URL without `record`, to avoid indexing the query
     string.
2. On the client, the Hotjar plugin runs only when:
   - the `hotjar_record` cookie is present (when mode is `query`),
   - Do Not Track is **not** enabled,
   - a valid `public.hotjar.siteId` is set.
3. The footer shows a recording chip while the cookie is present.

If the `record` parameter is absent, no cookie is set and Hotjar is not
initialized.

## Question tracking page

`/questions/suivi/<token>` carries the only credential of a visitor question.
Hotjar reads `location.href` and follows client-side URL changes, so it never
runs there (GOU-2996): the plugin skips a document opened on that page, and once
Hotjar runs, a client navigation to it becomes a full page load. The page sends
`Referrer-Policy: no-referrer`, so the next page does not hand the token to
Hotjar either. Plausible still counts the page, as `/questions/suivi/:token`
(`plugins/plausible-question-token.client.ts`).

## Configuration

`nuxt.config.ts` exposes `runtimeConfig.public.hotjar`. Two values are constants
of that file, not environment variables:

- `HOTJAR_MODE`: `query`, `always` or `never`. This is the only switch.
- `HOTJAR_ENABLED`: exposed as `enabled`, but neither the plugin nor the
  middleware reads it. Setting it to `false` does not stop Hotjar.

Two values can be set by an environment variable at build time:

- `HOTJAR_SITE_ID` (Hotjar site ID, defaults to `1332067`)
- `HOTJAR_SNIPPET_VERSION` (defaults to `6`)
