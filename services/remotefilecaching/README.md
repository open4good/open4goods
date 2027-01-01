# Remote File Caching Service

Utility for downloading remote resources with local caching and optional
archive extraction.

## Features

- Download files with configurable timeouts.
- Refresh files based on a configurable period.
- `refresh(url, reader)` downloads a text resource whatever the age of its
  cached copy, and replaces that copy only once `reader` has accepted the
  content; a refused or failed download leaves the copy as it is.
- `cachedCopy(url)` returns the cached copy as it is, without any download, for
  a caller that chooses itself between that copy and `refresh`.
- Supports GZIP decompression when retrieving archives.
- Names cached files after the SHA-256 of their URL (see below).
- Logs only the scheme, host and port of a URL, followed by the cache file
  name; `getResource(url, ttl, logLabel)` logs a caller-supplied label instead.
  Download failures, including those of `downloadToTmpFile`, are rethrown
  without the JDK message, which quotes the URL; only the HTTP status code is
  kept. `loggableUrl(url)` is public for callers that log a URL.
- `downloadToTmpFile` (feeds, reference datasets) tries a download again when it
  failed for a passing reason, see [New attempts](#new-attempts-gou-5870).
- `downloadTo(user, password, url, dest)` sends a POST with basic
  authentication and writes the answer to `dest` as it is received. It refuses
  redirects, so the credentials never leave the requested host, and deletes
  `dest` when the download fails. `readTimeout` is the longest silence of the
  server, not the length of the transfer.

## Cache file names

Remote URLs can carry credentials: Effinity and Awin take the API key as a path
segment, MaxMind as a query value. A cached file is therefore named
`RemoteFileCachingService.cacheFileName(url)`, the lowercase hexadecimal
SHA-256 of the full URL, with no extension and no fragment of the URL. The
temporary download file is `tmp-<sha256>`, followed by a unique suffix for
`refresh`. Callers that build a cache path
themselves (`IcecatFileDownloadService`) use
`RemoteFileCachingService.resolveCacheFile(folder, url)`.

Files used to be named after the URL with its punctuation removed
(`IdHelper.getHashedName`), which showed the keys in a directory listing.
Migration is automatic and per resource:

- on access, a copy left under the former name is moved to the hashed name and
  keeps its modification date, so it is not downloaded again before its refresh
  period ends;
- after a download, the copy under the former name and a former `tmp-` file are
  deleted.

Former files of resources that are no longer requested stay behind. Once every
application sharing a cache folder runs this version, Ops can purge them. The
former names start with `http` (the scheme without `://`), files at the root of
a cache folder have no other reason to, and product resources live in
subfolders. Count them without printing their names, which contain the keys,
then delete them:

```bash
# Cache folder: /opt/open4goods/.cached
find /opt/open4goods/.cached -maxdepth 1 -type f \( -name 'http*' -o -name 'tmp-http*' \) | wc -l
find /opt/open4goods/.cached -maxdepth 1 -type f \( -name 'http*' -o -name 'tmp-http*' \) -delete
```

Purged resources are downloaded again on their next request.

## Configuration

```yaml
remote-file-caching:
  connection-timeout: 30000
  read-timeout: 30000
  download-attempts: 3
  first-retry-pause: 30s
  next-retry-pause: 2m
```

### New attempts (GOU-5870)

`downloadToTmpFile`, with or without a `DownloadCancellation`, makes at most
`download-attempts` attempts (at least 1), after a pause of `first-retry-pause`,
then of `next-retry-pause` before each later one (both positive). Write the
pauses with their unit: `30` alone is 30 milliseconds. An application that binds
these keys (api, front-api, ui) does not start with a value out of these bounds.

- Tried again: connection or read timeout, connection refused or cut, unknown
  host, HTTP 429 and 5xx. A connection cut before the announced
  `Content-Length` is a failure, although some versions of the JDK (21) give it
  as the end of the file. The length is ignored with a `Transfer-Encoding`.
- Not tried again: any other HTTP 4xx, a refused certificate, a file that cannot
  be written, a cancelled download.
- After 5 downloads in a row that used up their attempts on one host, each next
  download from this host gets a single attempt, so that the pauses of a long
  failure do not add up (one WARN with the host). The host gets its attempts back
  as soon as it answers (one INFO): a downloaded file, or an HTTP error that is
  not tried again, such as 404. A cancelled download changes nothing. The count is
  kept in memory.
- Each attempt writes a new file. The file of a failed attempt is deleted before
  the pause.
- `DownloadCancellation.cancel()` ends the pause at once and deletes the file. An
  attempt blocked on a silent server ends at its read timeout, without its file
  and without a new attempt. Interrupting the thread also ends the pause.
- Each new attempt logs one WARN: name of the feed, host and first characters of
  the SHA-256 of its URL (`loggableFeedUrl(url)`), number of the attempt, class
  of the failure and HTTP status.

The call can last several minutes: never make it from an HTTP request thread.
The other downloads (`getResource`, `refresh`, `downloadTo`) are not tried again.

## Build & Test

```bash
mvn clean install
mvn test
```

## Project Links

See the [main open4goods project](../../README.md) for details.
This module is released under the [AGPL v3 license](../../LICENSE).
