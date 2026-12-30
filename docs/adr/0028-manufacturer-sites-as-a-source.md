---
title: "ADR 0028: Manufacturer sites as a product data source"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0028: Manufacturer sites as a product data source

Amends [ADR 0021](0021-reference-datasets-and-projection.md) (projection) and
[ADR 0024](0024-governed-attribute-matrices.md) (source classes). Leaves
[ADR 0027](0027-same-product-link-and-proof.md) unchanged and states the border with it.

## Context

The net weight, the cable length or the depth with the door open are missing on many pages, and the brand publishes
them. A probe of 2026-12-29 (GOU-5518, 108 pages, 17 brands) found at least one new attribute on 33 pages out of the 52
proven by GTIN and readable: 3.5 on average without Icecat, 0.4 with it. The same day, our servers read Bosch and Smeg
under the name of Nudger without a refusal: 15 pages out of 20, all with our GTIN, the 5 others answering 404 (GOU-5522).

The owner decided the scope on 2026-12-29 (GOU-5518): attributes first, then images; order of trust registries and EPREL,
then the brand, then Icecat, then merchants; a sourced value enters the score at once; a brand is added by a YAML file.
This ADR covers completion **by GTIN** of existing products, with Bosch and Smeg. Page creation, and matching by
reference or by model, are later lots.

What the code does today, and that this ADR has to change:

- `MANUFACTURER` is a source class without datasource: `SourceClassResolver` would read a brand value as `MERCHANT`.
- The projection writes attributes only, and `Product.removeDatasourceData` leaves the resources of the source behind.
- `ResourceCompletionService` downloads images with a browser-like user agent and no delay between requests.
- A deployment restarts `api` and would cut a reading of about one hour (3,412 URLs for Bosch, one per second).

## Decision

### 1. Three steps: read, store, project

```text
brand site --(reader, services/brand-sites)--> store on disk --(provider)--> ReferenceProjectionService (api) --> Product
```

`services/brand-sites` owns the YAML of the brands, the HTTP client, the extraction and the store. It never depends on
`api` (ADR 0007) and runs inside `api`, outside the batch. The projection never opens a connection to a brand site, so a
slow or refusing site cannot slow the batch.

### 2. One YAML file per brand

`services/brand-sites/src/main/resources/brand-sites/<brand>.yml`: hosts, sitemaps, page URL pattern, categories kept and
their vertical, delay between requests, selectors (GTIN, reference, table rows, images), and the list of labels. A second
site of the same brand is a second entry of the file. Adding a brand changes no Java code; a page format that the
extractor does not know (embedded JSON, for example) is a new generic extraction mode, never a class for one brand.

- **Labels are an allow list.** A label maps to a catalog key of the matrices or to a display name. A label that is not
  listed is stored and never projected. Net weight is mapped only from a label or a value that says "net".
- An AI agent may write or repair the YAML, through a reviewed PR. No model reads pages at runtime.

### 3. Reading rules, held by the HTTP client

- User agent `Nudger/1.0 (+https://nudger.fr)`, no cookie, no proxy. At most one request per second and per host, or the
  `Crawl-delay` when it is longer. The limit is shared by the pages and the images of a host.
- `robots.txt` is read at the start of each session, and a forbidden URL is never requested. Only the hosts declared in
  the YAML are contacted, redirects included.
- A 401, 403, 429, a cut connection or a control page stops the brand for the session, with no other attempt. The next
  session starts with `robots.txt` alone; after three refused sessions in a row the brand is suspended until a person
  re-enables it.
- **A 200 proves nothing.** The final page must hold a valid GTIN (`BarcodeValidationService`) and the reference of the
  requested URL. Otherwise it is counted and nothing is stored as a product.

### 4. The store: one file per page, kept apart from the products

`<root-folder>/brand-sites/<brand>/<reference>.json`, written atomically: URL, GTIN, reference, category, raw rows of the
characteristics table, image URLs, reading date, content hash and outcome (`PRODUCT`, `GONE`, `OUT_OF_SCOPE`,
`UNPROVEN`).

- **Resume.** The work left is the sitemap minus the pages read and still fresh. It is computed again at each session, so
  a restart loses one page at most and needs no cursor.
- **Freshness.** Sites send no usable `ETag` or `Last-Modified` (GOU-5522). The sitemap is read again every month to find
  new pages; a page is read again after 180 days, plus up to 30 days derived from its reference to spread the load.
- **Targeted reading.** The pages of products with an offer, whose URL is known or can be built, come first.
- **A page that disappears keeps its values** (`GONE`): a withdrawn appliance has not changed.
- **A broken reader does not erase.** A reading that loses the GTIN or every mapped label never replaces a good one. When
  more than 20 % of the last 50 pages are in this case, the brand is suspended and its stored values stay.
- A change of labels is replayed from the store, without reading the site again.

Set aside: an index `ref-<id>`, which nothing searches as long as the match is by GTIN. It would bring a mapping and its
lifecycle for a few thousand records. The lot that matches by model adds it if its measurement needs it, from the store.

### 5. Projection (amends ADR 0021)

- One `ReferenceDatasetProvider` per brand reads the store; its id is `brand-<brand>`: snapshot, report, `enabled`,
  `cron` and `project` are per brand. `match` is `GTIN_ONLY` and `projection` `ENRICH_EXISTING`; creation stays refused.
- **All brands write under one datasource name, `manufacturer`**, with a record id `<brand>:<reference>`. A class of the
  matrices keeps a single datasource, so its rank compiles as for EPREL and Icecat, and a new brand changes no matrix.
  Retraction selects the products by datasource, then by record id, so one brand is removed without touching the others.
- `project` accepts `resources`, the part that holds the images, next to `attributes`, for these sources only. A price,
  stock, name, category or description is never written. `ReferenceRecord` gets a list of image URLs, which enters the
  content hash only when it is not empty, so that the existing sources are not projected again.
- **Disabling a brand removes its values.** The next pass of a disabled brand whose snapshot still holds projected
  records retracts them: attributes, attribution and images. The store is kept and the records of the snapshot go back
  to pending, so that enabling the brand again restores them without a request to its site. The snapshot is deleted once
  the products, read again, no longer carry the brand; until then each pass tries again.

### 6. Rank and score (amends ADR 0024)

- `SourceClassResolver` maps `manufacturer` to `MANUFACTURER`. In the nine open verticals, the class is listed after
  `REGISTRY` and `EPREL` and before `ICECAT`, `MERCHANT` and `ANY`. Without a brand value, every election is unchanged,
  and a test proves it. `laptop` is not concerned: no brand of this project covers it.
- An attribute that listed only `ANY` gets the full order `EPREL`, `MANUFACTURER`, `ICECAT`, `ANY`: naming the brand
  alone would move it ahead of EPREL. The `DURABILITY_INDEX*` attributes of televisions and washing machines, which
  listed `REGISTRY` then `ANY`, get `REGISTRY`, `MANUFACTURER`, `ANY`: naming `EPREL` there would change values elected
  today.
- The provenance (`ValueProvenance`) carries `MANUFACTURER` and the reading date of the attribution.
- A numeric value outside the plausible range is left out, whoever published it: `range` of the matrix, or a range in the
  brand YAML while the matrix is `legacy` and has none.
- **A brand is checked before it is enabled in production**: at least 95 % of right values and at most 2 % on the wrong
  product, on a sample judged by someone other than the author of its YAML. The PR that enables it cites the check.
  There is no simulation of the ImpactScore: the data changes, the method does not.
- Whether an attribute is common to a model or specific to a variant is **one field of the matrix**, shared with the
  exclusions of ADR 0027, section 5: `scope`, `MODEL` by default or `VARIANT` (GOU-5506). Matching by GTIN does not
  need it.

### 7. Border with the twins of ADR 0027

| | Brand value | Twin value |
|---|---|---|
| Proof | the GTIN of the product is in the page of the brand | the pages are joined (`CERTAIN`) |
| Stored in | `attributes.indexed`, class `MANUFACTURER` | `modelGroup` |
| Score, filters, open data | yes | never |
| Shown when | elected by the matrix | the page has no value of its own, whatever its source |

A brand value read for one GTIN reaches its twins only as a twin value. It is never projected on them through
`modelGroup`, which would bring it into the score without a proof of its own.

### 8. Images

- Six per product at most from this source, in the order of the page. The general cap of `SourceImageCap` (50) stays for
  the others.
- They are downloaded by the client of section 3, under the same rules, before the image completion, which then finds the
  file in its cache. The batch makes no request to a brand host.
- `services/brand-sites` analyses no image. Brand images follow the common path: the analysis of `api` today, then the
  module and the store of [ADR 0029](0029-image-analysis-module-store-and-worker.md).
- A brand image is never `PRIMARY`. It becomes the cover only when the current one is missing or carries added text, and
  only if it has none itself (`AddedTextDetector`).
- `Product.removeDatasourceData` also removes the resources of the source, for a brand site alone: an address is held by
  the first source that sent it, so a purge of a merchant could take the image of another one (GOU-5536). A projection
  that writes a record again keeps the analysis of the images still listed, so that a pass does not download them again.
- An address sent by a brand and by another source belongs to the other source, whichever came first.
- **`image-hosts` of the brand file is a list of its own**, apart from the hosts of the pages (GOU-5536). The images are
  downloaded at the end of the session, after a first projection, for the stored pages attached to a product and for
  those the last projection did not see or that gave no value; pages known to have no product are left out. The refusal
  of an image host stops the images and counts for them alone: the pages of the brand are still read. Bosch declares one
  host; Smeg none, since its images redirect to a host whose `robots.txt` answers 403 (2026-12-30).
- Only an image whose file is in the cache is projected. A brand image without file is dropped by the image completion,
  which never downloads it, and its address is never given to a visitor.
- Of two identical files, the one of another source stays, so that disabling a brand takes no image from it.

### 9. Two limits, each held by a test

- **No presentation text is taken.** Only the rows of the characteristics table are extracted; a value longer than 200
  characters is dropped; only listed labels are projected; the fragment carries no description.
- **No brand image in the open data.** The dataset has a closed list of columns and none reads the resources. A test
  fails if a column or a source field of the export does.

### 10. Flags

Everything is off by default. A brand is read, then projected, by two separate properties, per environment:
`brand-sites.<brand>.enabled` and `reference-datasets.brand-<brand>.enabled`. Beta turns them on first. Production needs
the approval of the owner, asked once the two checks are passed.

## Consequences

- No change of the Elasticsearch mapping: attributes, attributions, provenance and resources already exist.
- The store is lost with the disk of the server and rebuilt by reading again: about an hour for Bosch, under half an hour
  for Smeg. It is not part of the backups.
- Beta and production each read the sites, so a brand receives two readings per period.
- Rollback: disable the projection of the brand, by configuration and without a release.
