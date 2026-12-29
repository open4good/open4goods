# IndexNow for the product pages (ui, GOU-5591)

After each sitemap generation, the `ui` service can tell IndexNow which product pages changed, entered or left the
sitemap. IndexNow passes them on to Bing and the other engines of the protocol, not to Google. The pages come from the
comparison that dates the sitemap ([`lastmod`](../../frontend/docs/sitemap-generation.md#product-and-category-files-ui-generation)):
a new price or a new reading of the offers sends nothing. The editorial pages are sent by the release instead
([IndexNow après une release](ci-workflows-status.md#indexnow-après-une-release-gou-4628)).

**Off by default.** Turning it on in production is a separate decision, not part of a release.

## Properties

| Property | Default | Effect |
|---|---|---|
| `indexnow.enabled` (`INDEXNOW_ENABLED`) | `false` | Sends the URLs after each generation. Read at startup. |
| `indexnow.max-urls` (`INDEXNOW_MAXURLS`) | `5000` | Above this number of URLs to send, pending ones included, nothing leaves. Read at startup. |

Even when enabled, only an edition whose `namings.base-urls` value is `https://nudger.fr` (final slash or not) is sent:
nothing leaves, and nothing is written on disk, for beta, a local run, `nudger.be` or `nudger.at`.

## What happens

1. The generation adds its URLs to `{rootFolder}/sitemap-state/indexnow-pending.txt` (one URL per line, no duplicate,
   not served), before it writes the sitemap state: a stop in between loses nothing.
2. Once the files of the edition are all written, `ui` reads the public key file `https://nudger.fr/<key>.txt`, then
   posts the pending URLs in batches of 10,000 at most. A request lasts 30 seconds at most.
3. A batch answered 200 or 202 is removed from the file. Any other answer, a timeout or a key file not served stops
   there: the rest stays pending and leaves after the next generation, 24 hours later or at the next start of `ui`.

The first generation, without sitemap state, has no change to send. The changes found while the property was `false`
are never sent afterwards. A restart does not send again what IndexNow accepted. One batch can leave twice in three cases
only: `ui` stops between the answer and the removal from the file, the complete answer does not arrive within 30
seconds although IndexNow accepted the batch, or the file cannot be rewritten (full disk, rights).

A failure never changes the result of the sitemap generation.

## Log and metrics

In the log of `ui` (`IndexNowService`):

- `INFO` `IndexNow: <n> product URLs sent, HTTP <code>, <n> pending`, one line per batch, or `no product URL to send`;
- `WARN` with the HTTP code or the cause when a request fails: the URLs are pending, there is nothing to do unless it
  repeats every day;
- `ERROR` `<n> product URLs pending, more than indexnow.max-urls`: see below;
- `ERROR` `could not be written`: the pending file cannot be read or written, and the URLs of that generation are lost.
  Check the disk and the rights of the folder, or delete the file when it is damaged.

On the actuator of `ui` (`/actuator/metrics/<name>`):

| Metric | Meaning |
|---|---|
| `indexnow.urls.sent` | URLs accepted since the start of `ui` |
| `indexnow.urls.pending` | URLs pending at the last generation |
| `indexnow.requests` | Requests by `target` (`key`, `urls`) and `status` (HTTP code, `none` without a complete response) |

## The limit is exceeded

So many changes at once usually mean an unstable fingerprint, not real changes. The other cause is a long failure: the
URLs of several days add up, and the sending stays blocked even once IndexNow answers again. The `WARN` lines of the
previous days tell the two apart. Nothing is sent and every generation repeats the `ERROR` until someone acts:

1. In `logs/stats-sitemap.log`, read the pages changed per group and per vertical ("Sitemap lastmod of vertical").
2. If the changes are not real, fix the cause, then delete `indexnow-pending.txt`. No restart is needed: the next
   generation starts again from its own changes.
3. If they are real (a new vertical or several days of failure, for example), raise `indexnow.max-urls` well above the
   pending number and restart `ui`: the generation that follows the start adds its own URLs before the sending. Put the
   value back afterwards.

## Stop

Set `indexnow.enabled` to `false` and restart `ui`: nothing leaves and nothing is added any more. URLs still pending
stay in the file and would leave after the property is turned on again; delete the file to drop them.

## Key

The key is public and shared with `frontend/scripts/indexnow.mjs`. To change it, replace the file
`frontend/app/public/<key>.txt`, `INDEXNOW_KEY` in the script and `IndexNowService.KEY` in the same PR
(`IndexNowServiceTest` compares the three). Deploy the frontend first: `ui` sends nothing while the site does not serve
the new file.
