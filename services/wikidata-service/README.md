# Wikidata Service

Fetches Wikidata entities by GTIN (P3962), or by brand+model label when enabled, caches them in
Elasticsearch, and exposes services for product enrichment.

## Features

- Search by GTIN (P3962) in an in-memory table of every Wikidata GTIN, about 3 200 values loaded by a single
  SPARQL query on first use, then every `gtin-index-refresh-in-hours` (GOU-4862). GTINs are compared without
  leading zeros; non-numeric values are ignored. When a load fails, or answers without any usable GTIN, the previous
  table keeps serving; without one, the search raises `WikidataUnavailableException`. The next attempt waits
  `circuit-breaker-open-duration-ms`.
- Brand + model SPARQL fallback when no GTIN is found, off by default.
- ES-backed cache with configurable refresh interval.
- Parses: labels/aliases, images (P18), videos (P10), website (P856),
  release date (P577), numeric claims (width, height, mass, depth),
  and Wikipedia sitelinks.
- Respects Wikidata data-access policy: identifiable User-Agent, 429/Retry-After handling.
- At most `sparql-max-concurrent-queries` SPARQL queries in flight across all threads (default 4, WDQS
  accepts 5 per client); a thread waits for a free slot, held until the answer (GOU-3242). Entity fetches
  (`wbgetentities`) are not limited by it.

## Configuration

```yaml
wikidata:
  user-agent: "myapp/1.0 (https://myapp.example; contact@myapp.example) Spring-RestClient"
  politeness-delay-ms: 300
  refresh-in-days: 30                 # plus a stable per-product offset below the period (GOU-3238)
  miss-refresh-in-days: 7             # same offset; a product not found waits 7 to 14 days
  gtin-index-refresh-in-hours: 24     # table of every Wikidata GTIN, one SPARQL query per load
  sparql-max-concurrent-queries: 4   # SPARQL queries in flight, all threads; WDQS accepts 5 per client
  connect-timeout-ms: 5000
  read-timeout-ms: 15000              # whole response; WDQS itself gives up after 60 s with a 502
  circuit-breaker-failure-threshold: 20   # consecutive failed products before skipping; 0 disables
  circuit-breaker-open-duration-ms: 600000   # also the delay before a failed GTIN table load is retried
  # off: 0 product found in 25 995 searches. Turning it on brings the slowness back: up to 5 SPARQL queries per
  # product, and the circuit breaker does not open while "not found" answers come between the failures (GOU-4862)
  brand-model-fallback-enabled: false
  languages:
    - en
    - fr
```

## Build & Test

```bash
mvn --offline clean install
mvn --offline test
```

## Project Links

See the [main open4goods project](../../README.md) for details.
This module is licensed under the [AGPL v3](../../LICENSE).
