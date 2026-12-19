# Favicon Service

Retrieves and caches website favicons. Provides a REST API to query and
fetch icons with optional fallback mechanisms.

## Features

- Resolve favicon URLs from HTML pages or direct mappings.
- Cache icons in memory: 32 MiB and 4,096 entries at most, one day for an icon,
  one hour for a site without icon. The `http` resources of the direct mappings
  are also cached on disk via `RemoteFileCachingService`.
- Exposes metrics and health status.
- REST endpoints:
  - `GET /favicon/exists?url=...` - check if a favicon is available.
  - `GET /favicon?url=...` - retrieve the favicon bytes, 400 if there is none.
  - `DELETE /favicon/cache` - clear the cache.

## Configuration

```yaml
favicon:
  cacheFolder: "/opt/open4goods/.cached/"
  urlTimeout: 5000
  fallbackUrl: "https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url={url}&size=64"
  domainMapping:
    example.com: "http://www.example.com/favicon.ico"
```

`urlTimeout` (ms) bounds the whole read of a page or of an icon. `fallbackUrl`
must be a public URL on port 80 or 443.

## Public URLs only

`PublicWebClient` reads the requested page, the root page, their icon links and
the fallback. It contacts `http` and `https` URLs only, on port 80 or 443,
without user information, whose host has a dot and only public addresses
(`PublicAddresses`). It connects to the addresses it checked. Redirects are
followed for icons only, five at most, each one checked as a new URL. Pages are
cut at 2 MiB; an icon is an image of 1 MiB at most.

For any other requested URL there is no favicon, and nothing is contacted. The
fallback serves the sites without a usable icon and the domains that do not
resolve. `domainMapping` is looked up first and read as configured (`http`,
`file:` or `classpath:`).

## Build & Test

```bash
mvn clean install
mvn test
```

## Project Links

See the [main open4goods project](../../README.md) for details.
This module is licensed under the [AGPL v3](../../LICENSE).
