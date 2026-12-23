# Frontend Asset Hardening

Nuxt chunks under `/_nuxt/` are content-hashed and can be cached as immutable.
The exception is `/_nuxt/builds/latest.json`, which stays revalidated so clients
can discover the active build.

During deploy, `frontend-ci.yml` (beta) and `releaseDeployProd.yml` (production)
publish the new `.output` bundle into `/opt/open4goods/latest/frontend-ssr`, copy
any missing historical chunks from `/opt/open4goods/bin/frontend-ssr` and
`/opt/open4goods/previous/frontend-ssr`, then publish the bundle. This keeps old
browser sessions and cached HTML from requesting chunks that were removed by
`rsync --delete`.

Both workflows run `scripts/deploy/preserve-nuxt-assets.sh --ssh`, which streams
itself to the host: nothing is installed there. It never overwrites a file of the
new build, keeps the dates of the copied files and deletes nothing.

| Environment | Retention                                   | Option              |
| ----------- | ------------------------------------------- | ------------------- |
| Beta        | chunks modified in the last 14 days         | `--max-age-days 14` |
| Production  | every chunk (removing any needs a decision) | none                |

The date of a chunk is that of the last build that contained it. On beta, an older
chunk is not copied into the new bundle, and disappears when `publish-frontend.sh`
replaces the inactive blue/green directory with that bundle. After a beta freeze of
more than 14 days, the chunks of the build being replaced are left out too: a tab
opened before the deploy has to be reloaded.

After publish, the workflow fetches the SSR server through localhost, extracts
`/_nuxt/` assets from the returned HTML, and fails the deploy if any asset is not
reachable. Monitoring uses the same failure label, `frontend_asset_failure`, for
dynamic import errors and `_nuxt` 5xx responses.

## Serving the kept chunks

Nitro only serves the files listed in the manifest of its own build: a kept chunk of
an earlier build answers 404 there, even though it is on disk. Caddy fills that gap.
The rule is the `nuxt_kept` snippet of the `caddy` role in
[open4good/fleet](https://github.com/open4good/fleet) (decision F39), used by the
beta and production sites; nothing about it is configured in this repository.

| Request under `/_nuxt/`              | Answer                                                                                               |
| ------------------------------------ | ---------------------------------------------------------------------------------------------------- |
| File of the running build            | Nitro, unchanged                                                                                     |
| `builds/latest.json`                 | Nitro only, `max-age=0, must-revalidate`                                                             |
| Nitro answers 404, file kept on disk | Caddy, from `/opt/open4goods/bin/frontend-ssr/.output/public`, `public, max-age=31536000, immutable` |
| Nitro answers 404, file not on disk  | Nitro's 404, `no-store`                                                                              |

The change reaches a server through the Fleet workflow (`tags: caddy`), beta first.
The rule is in service on beta and production (GOU-4872, 22 December 2026); any later change in
production needs its own approval.

The post-publish check above calls Nitro directly, so this fallback cannot hide a chunk
missing from the new build. To check the fallback itself, request a file that is on
disk but absent from `.output/server/index.mjs`, and read `cf-cache-status`: on a `HIT`,
Cloudflare answered, not Caddy.

Use `scripts/deploy/preserve-nuxt-assets.sh` (without `--ssh`) to test asset
preservation locally, `scripts/tests/frontend-assets.test.sh` to check it, and
`scripts/sweep-nuxt-assets.py` to validate sampled pages outside GitHub Actions.
