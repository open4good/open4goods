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

Recommended Nginx behavior for production is to serve existing Nuxt assets from
disk before proxying to Nitro:

```nginx
location = /_nuxt/builds/latest.json {
    root /opt/open4goods/bin/frontend-ssr/.output/public;
    add_header Cache-Control "public, max-age=0, must-revalidate" always;
    try_files $uri @frontend_ssr;
}

location /_nuxt/ {
    root /opt/open4goods/bin/frontend-ssr/.output/public;
    add_header Cache-Control "public, max-age=31536000, immutable" always;
    try_files $uri @frontend_ssr;
}
```

Use `scripts/deploy/preserve-nuxt-assets.sh` (without `--ssh`) to test asset
preservation locally, `scripts/tests/frontend-assets.test.sh` to check it, and
`scripts/sweep-nuxt-assets.py` to validate sampled pages outside GitHub Actions.
