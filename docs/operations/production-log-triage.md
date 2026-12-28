# Production log triage

This runbook defines the production log signals that require action and the
safe response for each. It applies to `/opt/open4goods/logs` and the frontend
SSR container logs.

## Immediate signals

| Signal | Threshold | Owner | Response |
| --- | --- | --- | --- |
| Frontend 502/504 | Any deployment burst or more than 5 in 5 minutes | Frontend and operations | Keep the active color running, inspect container restart count and Caddy upstream errors, then roll back the handover if the new color is not stable. |
| Remote resource URL exposes query values | Any occurrence | Security and service owner | Treat credentials as disclosed, rotate them with approval, and redact the logging call before redeploying. |
| EPREL no-match volume | More than 10 per minute after refresh throttling | API data pipeline | Check datasource refresh timestamps and upstream coverage; do not repeatedly query unchanged negative results. |
| Image decode/hash failures | More than 10 per minute | API data pipeline | Check source format and ImageMagick fallback; preserve a terminal resource status instead of retrying unchanged files. |
| `No image conversion slot within ...` (WARN, ui) | More than 10 per minute | UI | `.webp` cache misses are queued: `ImageResizeInterceptor` converts at most 2 at a time and answers 503 with `Retry-After` after 30 s. Each source is decoded at most 4096 x 4096 pixels (larger ones are subsampled, `decoded at 1/n` WARN), so the cache keeps a lower resolution for them. These two bounds keep the `ui` heap from an OOM (GOU-1952): look for a crawler burst in the Caddy access log before raising them. |
| `Products index mapping: ... failed after 3 attempts` (ERROR, api) | Any occurrence | API | The api runs with the mapping already in the index. Read the `Caused by` of the three WARN lines before it, then follow [products index mapping](product-index-mapping.md#after-an-error). |
| `Api shutdown: ... elements of the ... queue lost` (ERROR, api) | Any occurrence | API | The api stopped before its indexation queues were empty (GOU-5092). `not handled in time`: the limit `indexation-config.shutdown-timeout` was reached. `in error`: Elasticsearch refused the writes or was unreachable, read the errors just before. The number is approximate: a write refused by a vertical index alone and a skipped fragment are not counted, and a batch written in part counts in full. The next feed pass and the next batch write these products again. |

## Spring services: process, stdout and heap dumps

`publish-jars.sh` (open4goods-config, `bin/`) deploys and restarts the Spring
services; `jvm-launch.sh` builds the JVM command line and runs it in the
foreground (GOU-1912). The process manager is chosen per service:

- `systemctl is-enabled nudger-jvm@<service>` answers `enabled` (unit
  installed by open4good/fleet): systemd starts and stops the JVM and
  restarts it after a crash or an `OutOfMemoryError`, with the JAR in place.
  Read its state with `systemctl status nudger-jvm@<service>` and its
  restarts with `journalctl -u nudger-jvm@<service>`. The service is never
  launched with `nohup`.
- otherwise: `nohup jvm-launch.sh <env> <service>`, as before. Nothing restarts a JVM that
  dies until the next `publish-jars.sh`.

In both modes stdout goes to `logs/nohup-<service>.log` and the PID to
`run/pid-<service>.file`. The heap dump of an `OutOfMemoryError` (`api`,
`ui`, `front-api`) goes to `/opt/open4goods/heapdumps/<service>/` (0700).
At each start, an automatic restart included, `jvm-launch.sh` keeps the
first dump of a series and the most recent ones, at most 3, and deletes
those older than 7 days (`jvmdiag prune` when the host declares a `jvmdiag`
target for the service). With less than 1.5 × `-Xmx` free on that disk, the
JVM starts without a heap dump on OOM and its log carries a `WARNING`. A
dump holds the application's secrets: it never leaves the machine.

front-api restarted after an `OutOfMemoryError`: read the byte budget of its
caches before and after (`cache.weighted.size`, `cache.max.weight`,
`cache.oversized.rejections`) with the
[front-api cache metrics runbook](front-api-cache-metrics.md).

## Source and retention policy

- The canonical brand-company dataset is
  `open4good/brands-company-mapping`; per-company documents live under
  `brands/{id}.json`.
- Never log remote URL query values. They can contain signed URLs or access
  credentials.
- Caddy access logs (`/var/log/caddy/<site>.log`) are rolled by Caddy itself at 100 MiB and kept 14 days (`roll_keep_for 336h`, `roll_keep 1000`; `access` snippet of the `caddy` role in `open4good/fleet`, `common.Caddyfile.j2`).
  Application, batch, crawler, and JVM logs are rotated daily or at 128 MB
  with `copytruncate` because their processes retain file handles.
- Retain 14 compressed rotations. Do not delete current production logs or
  rotate credentials without explicit production approval.

## Deployment verification

1. Run the frontend publish script in check-only mode before a handover.
2. Start only the inactive frontend color and require two successful local
   probes with an unchanged Docker restart count before switching Caddy.
3. Check Caddy errors and frontend 5xx responses after the switch, before
   stopping the old color.
4. Record the active color, deployment timestamp, and any rollback in the
   deployment log.
