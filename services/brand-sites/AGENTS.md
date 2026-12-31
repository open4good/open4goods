# Brand sites

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#brand-sites) for detailed guidance.

**Purpose**: Reads the product pages of the brand sites (Bosch, Smeg) into a store on disk: GTIN, reference,
category and the raw rows of the characteristics table
([ADR 0028](../../docs/adr/0028-manufacturer-sites-as-a-source.md), sections 1 to 4, 9 and 10). It changes no product:
`BrandSiteReferenceProvider` (api) reads the store and `ReferenceProjectionService` projects it, by GTIN.

## Boundaries

- Package `org.open4goods.services.brandsites`. Never depends on `api` (ADR 0007): the session service, the cron and
  the admin endpoints (`BrandSiteSessionService`, `BrandSiteController`) live in `api`, outside the batch.
- No brand class: a brand is one YAML file. A new brand needs a new file and tests on its reduced real pages, not code.
- No presentation text: no name, description, price, marketing block. A value longer than 200 characters is dropped.
- No network request to a brand in the tests: real pages are reduced copies under `src/test/resources/fixtures/`, and
  the reader tests use a local JDK `HttpServer` on `127.0.0.1`.

## Contract

| Type | Role |
|---|---|
| `brand-sites/<brand>.yml` | hosts, `image-hosts` (origins the images are downloaded from; none: no image of the site), sitemaps, `product-url` (named group `ref`), `delay-ms` (1000 at least), category source (`url`, `json-ld`, `row` or `selector`) and kept categories with their vertical, extraction (`gtin`, `reference`, `images`, `rows`), control page markers, listed labels (`key`: an attribute of `verticals/.../attributes/`, or `name`: a display name; between two labels of one target, the first of the list wins), `ranges` (`min`, `max` per numeric `key` that the vertical does not bound: a value outside is not projected). The file name is the brand |
| `service.BrandSiteCatalog` | loads and validates every file at start; an invalid file stops the start. `WEIGHT` is accepted only from a label that says "net" |
| `service.PageExtractor` | jsoup extraction of the rows, of the GTIN and reference (row, selector or JSON-LD `Product`, `@graph` read) and of the image addresses |
| `service.BrandHttpClient` | the rules of ADR 0028 section 3: declared hosts only, robots.txt read by crawler-commons for `nudger` (Crawl-delay kept when longer), one request per second at most per host (`HostThrottle`, shared by the sessions), redirects followed by hand and checked hop by hop, 401, 403, 429, 503 or a cut connection stop the session, body capped at 32 MB |
| `service.BrandSiteReader` | one session of a brand: robots.txt, sitemap (read again after 30 days), then the pages due, priority references first |
| `service.BrandImageDownloader` | at the end of a session without refusal, the images of the stored pages (ADR 0028 section 8): first six of each page on an image host, only for the references wanted by the application, only when their file is missing, 3,000 per session at most |
| `service.BrandImageTarget` | implemented by `api` (`BrandImageCache`): the references whose images are wanted, and the file of an image |
| `service.BrandSiteStore` | `<root-folder>/brand-sites/<brand>/<REF>.json`, `_state.json`, `_sitemap-<site>.json`, `_images.json` (images that failed or were refused), `_report.json`, atomic writes; an unreadable file is logged (`WARN`) and named to the reader of `pages`, never taken for a page gone |
| `model.BrandReadReport` | per session: pages of the sitemap, fresh, requested, proven, gone, out of scope (by category), unproven, kept, forbidden by robots.txt, redirects refused, server errors, left, refusal, images downloaded, failed, answered by a 5xx, left, bytes and why they stopped, attributes found and unlisted labels |
| `config.yml.BrandSitesProperties` | `brand-sites.<brand>.enabled` (default `false`) and `.cron` (default `0 0 8 * * *`), validated at start; an enabled brand needs a file |

## Reading rules

- **Proof**: a page is a `PRODUCT` only with a valid GTIN (`BarcodeValidationService`, verdict `ACCEPTED`) and the
  reference of its address. Else `UNPROVEN`; 404 or 410 `GONE` (the stored values stay); a category not kept
  `OUT_OF_SCOPE`. With `category: {url: true}` a page out of scope is never requested.
- **Freshness**: a page is read again after 180 days plus 0 to 30 days given by its reference. The session keeps no
  cursor: an interrupted session (api stopped, `sessionEndedAt` not written) is resumed by the next one, which skips
  the fresh pages. An interruption while a page body is read is an interruption too, never a refusal.
- **A poor reading never replaces a good one**: a page that lost its GTIN, its category or every listed label leaves
  a stored `PRODUCT` as it is (`kept`) and counts as poor. An unproven, refused or out of scope reading neither.
- **Refusal**: the first refusal stops the session. The next session reads robots.txt only (probe). Three refused
  sessions in a row suspend the brand; a full session without refusal resets the counter.
- **Images**: same rules on the image hosts, with their own robots.txt. A refusal (401, 403, 429, 503, cut, control page)
  stops the images alone; the next session reads their robots.txt only, and after three refused sessions in a row no
  image is asked until `POST /brand-sites/{brand}/enable`. An image that gave no usable file (404, not WebP, PNG, JPEG or
  GIF, above 10 MB, forbidden by robots.txt) is asked again after 30 days; one answered by another 5xx, in the next
  session, as a page is. An image refused is asked after the others from then on. As for the pages, an image downloaded
  before the refusal does not reset the count of refused sessions: a session without refusal does. No image is analysed
  here.
- **Length of an answer**: 60 seconds from the request to the last byte, pages and images; a longer one is a cut
  connection, so a refusal.
- **Broken reader**: more than 10 poor pages out of the last 50 suspend the brand. A person enables it again with
  `POST /brand-sites/{brand}/enable` (api), after checking the site and the YAML.

## Configuration

```yaml
brand-sites:
  bosch:
    enabled: false          # default; true in beta, false in production (ADR 0028, section 10)
    cron: "0 0 8 * * *"     # default
```

The images are downloaded only when `reference-datasets.brand-<brand>` is enabled with `project: [attributes, resources]`
(beta only), and after a first projection of the brand.

## Build and test

```bash
mvn --offline -pl services/brand-sites -am install
mvn --offline -pl services/brand-sites test
```

A reduced fixture keeps the JSON-LD `Product` (identifiers, three images, a description of 300 characters at most, so
that the tests prove it is not stored) and the rows of the table, with the address and the date of the reading in a
comment. The reader tests wait one second between requests: about 40 seconds.
