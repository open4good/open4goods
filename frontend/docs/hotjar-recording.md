# Hotjar recording gate

This frontend uses an opt-in gate for Hotjar recordings that only activates when
users explicitly land on the homepage with `/?record`.

## How it works

1. When the homepage is requested with `/?record`, the server middleware:
   - sets a `hotjar_record=true` cookie (90 days),
   - redirects the request to the canonical `/` URL to avoid indexing the query
     string.
2. On the client, the Hotjar plugin runs only when:
   - the `hotjar_record` cookie is present (when mode is `query`),
   - Do Not Track is **not** enabled,
   - a valid `public.hotjar.siteId` is set.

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

Hotjar is configured via runtime config values exposed to the client:

- `HOTJAR_ENABLED` (defaults to `true` in production, otherwise `false`)
- `HOTJAR_MODE` (`query`, `always`, or `never`; defaults to `query`)
- `HOTJAR_SITE_ID` (Hotjar site ID, required to enable recordings)
- `HOTJAR_SNIPPET_VERSION` (defaults to `6`)

These are surfaced as `runtimeConfig.public.hotjar` in `nuxt.config.ts`.
