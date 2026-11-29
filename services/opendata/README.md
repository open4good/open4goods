# OpenData service

Generates and exposes the Open4goods GTIN and ISBN datasets as CSV files compressed into ZIP archives, with their
manifests (rows, bytes, sha256, fill rate per column, ODbL licence).

- Generation runs in the `api` only (`open-data-config.generation-enabled`, weekly cron and `POST /opendata/generate`
  in the api, GOU-2248).
- Startup catch-up (GOU-2929): `open-data-config.startup-catch-up-enabled` (default `true`),
  `startup-catch-up-delay` (default 10 min) and `max-age` (default 7 days). After the delay, the api launches a pass
  when the published manifest is older than `max-age` or absent and no pass runs; an unreadable manifest only logs a
  WARN.
- Architecture and manifest contract: [docs/architecture/opendata.md](../../docs/architecture/opendata.md).
- Operations: [docs/operations/opendata-generation.md](../../docs/operations/opendata-generation.md).
