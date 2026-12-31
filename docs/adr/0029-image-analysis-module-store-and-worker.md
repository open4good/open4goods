---
title: "ADR 0029: Image analysis module, analysis store and optional worker"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0029: Image analysis module, analysis store and optional worker

## Context

The vertical batch spends most of its time on images. Measured on beta on 2026-12-29, during the batch:

- The api uses 8 to 11 of the 12 cores, Elasticsearch less than one. OCR alone takes about half of the api's CPU.
- The same images are analysed again every day. On 700 laptops with offers, 70 % of the products are processed again and
  95 % of the images to process are exact duplicates: they are analysed, then dropped as duplicates, then added back by
  the next feed (GOU-5525).
- Image vectors are 60 % of the JSON of a product (49 KB out of 82 KB on average, 250 random products with a vertical
  and offers). They are not searched, and each full write carries them into both product indexes (ADR 0026).

The code has no single place for this work. OCR, perceptual hash and grouping are in `api`, the vector in
`services/embedding-djl`, conversion and dimensions in `services/image-processing`. There are two inference engines,
ONNX Runtime and PyTorch through DJL. The result lives in the product, so an image known by two products is analysed
twice, and a new model version means going through every product.

The owner decided on 2026-12-29 (GOU-5531): one module that covers every image need, one store of results, and heavy work that a
machine outside the server can take, with no message broker (Kafka or other) and no second server for now.

**Scope.** Images, and the store that text vectors will share. How feeds are read and split is decided separately, after
measurement. PDF files move to a module of their own and are not covered here.

Until a lot below is delivered, the current behaviour applies.

## Overview

Before:

```mermaid
flowchart LR
  F[Feeds] --> P[(Product indexes)]
  P --> B[Batch in api:<br/>download, hash, OCR, PyTorch vector]
  B -->|result and vector inside the product| P
```

After:

```mermaid
flowchart LR
  F[Feeds] --> P[(Product indexes)]
  P --> D[api: download at night]
  D -->|image registered as pending| S[(Analysis store)]
  S --> A[api: image-analysis on CPU]
  S <-->|lots over HTTPS| W[Optional worker: image-analysis on GPU]
  A --> S
  S --> R[api: product rules<br/>groups, added text, cover]
  R --> P
```

## Decision

### 1. One module computes, api decides

`services/image-analysis` takes an image file and returns a result. It knows neither products, verticals nor
Elasticsearch, and never depends on `api`.

| Function | Result |
|---|---|
| `describe` | format, dimensions, perceptual hash |
| `text` | raw text boxes and the shape of the product in the image |
| `vector` | image vector |
| `kind` | product alone, product in use, diagram or label, banner or logo |
| `clean` | a cleaned file (section 6) |

Every rule that needs a product stays in `api`: duplicates within a product, groups of views, the cover, the off-topic
check, and the added text verdict. That verdict depends on the vertical (the text displayed by a screen is not added
text), so the store keeps the boxes and `api` applies the rule. Changing the rule needs no new OCR.

### 2. One inference engine, chosen by the host

ONNX Runtime is the only engine. The current vector model is converted to ONNX, then DJL and PyTorch are removed.

The module does not choose the hardware. The application that embeds it brings one ONNX Runtime artifact, CPU in `api`
or GPU in the worker, never both on the same classpath.

A **reference set** of 500 annotated images (added text, right product, kind, quality of the cut-out) is replayed before
any change of engine or model. GPU results are accepted when, on 1,000 images, the added text verdict is the same as on
CPU for at least 99.5 % of them and the vectors have a cosine similarity of at least 0.999. Below that, the GPU writes
nothing to the store.

### 3. The store

`services/analysis-store` owns a dedicated Elasticsearch index. Nothing else reads or writes that index.

- **One entry per content**, whose key is the content hash, already held by the product (`Resource.md5`). It has one part per function, with the version that produced
  the result. Two products that share an image share its analysis.
- **GTINs.** The entry lists the GTINs of the products that carry the image, for information, statistics and later
  computations. `api` adds a GTIN when it registers the image for a product. The product stays the reference for the
  images it has: a GTIN can remain in the list after the product has dropped the image. The list is capped, because a
  placeholder image can be shared by thousands of products.
- **Work to do** is a query: the entries with a function that is pending, or whose version is older than the current one.
  There is no queue to maintain. An image is registered as pending once `api` has read its file and kept it for a
  product: an excluded, duplicate or too small file is never registered.
- **Each function has its own version.** A new OCR model recomputes the OCR only.
- **A failure is a result.** It is stored with its cause, the number of attempts and the date of the next one, further
  away each time. A permanent cause (unreadable file, over the size limit) waits for a new version. A failed download
  has no content hash: the same state is kept on the resource, by URL.
- **Lot 1 stays valid.** Lot 1 copies the analysis of an identical image to the one that is kept (GOU-5526). The store
  replaces that copy, since both images have the same key. The rules that choose the image do not change. What depends
  on the product (`consistencyScore`, group, added text verdict) stays in the product.
- **Vectors leave the product, without a new reindex.** `imageInfo` is mapped `enabled: false`, so its vectors are in
  `_source` only: neither the mapping nor the indexes of ADR 0026 change. The batch rewrites the products of the
  verticals in full, which removes the field. A product outside the verticals keeps it until its next full write, which
  is harmless. Elasticsearch frees the disk space as it merges segments.
- **Order of the change.** One release writes the store and fills it with the vectors already in the products, without
  computing them again. The next one groups from the store and removes `ImageInfo.embedding`, once the store covers the
  images of the verticals. Until then, a rollback loses nothing. Restoring an older product backup must ignore the
  field.
- **A missing analysis changes nothing.** When the store is unavailable, empty or being rebuilt, a product whose images
  are already grouped keeps its images, groups and cover. `api` never regroups with part of the vectors.
- **No backup, on one condition.** The store can be computed again from the image files. The raw text boxes exist nowhere
  today, so the first fill reads the text of every image again. Lot 4 measures the full rebuild (vectors and text) on
  beta and estimates it for production. If the CPU of the server cannot do it within a week of nightly batches, the
  store gets an Elasticsearch snapshot before it is enabled in production.

Text vectors will use the same store, with the hash of the text as key and the GTINs of its products, if the trial of
ADR 0012 concludes.

### 4. Lots and the optional worker

Heavy work is taken by lots, by `api` itself or by an external worker, through the same operations of the store:

1. Take a lot: a list of entries for one function, reserved until a given time. The reservation is a field of that part of
   the entry.
2. Compute.
3. Return the results. `api` checks them (known entry, version, size and values of the vector) before writing.

A lot that is not returned in time is available again. A result is the same whoever computes it, so a lot computed twice
is harmless.

The worker is `image-worker`, a Java application in a Docker image that embeds the same `image-analysis` module. It
calls `api` over HTTPS and receives the images from it. It has no access to Elasticsearch and no secret other than its
key. Only machines run by the owner are workers.

The worker routes are a new entry point on `api`:

- **Off by default.** A property enables them, per environment. When it is off, the routes do not exist. Opening them in
  production needs a separate approval of the owner.
- **One key of its own**, with its own role, which authenticates on the worker paths only, like the Metriks key
  (`WebSecurityConfig`). It opens no other route, and without a configured key no worker is accepted. It is read from
  the header only, never from a URL parameter, which would end up in the logs.
- **Revocation.** Removing or replacing the key and restarting `api` cuts the worker off. Its reserved lots become
  available again at their deadline.
- **Three operations only**: take a lot, read an image of a lot it holds, return the results. An image is named by its
  content hash, never by a path or a URL. The size of a lot and of a request is capped.

**The server never depends on it.** With no worker, the batch computes everything, as before.

### 5. Download before the batch

New images are downloaded during the night, after the feeds, instead of during the batch. A worker can then analyse them
before the batch starts, and the batch computes only what is still missing.

### 6. Cleaning

Every image is cleaned according to its kind:

| Kind | Treatment |
|---|---|
| Product alone | cut-out, white background, crop |
| Product in use | crop of the margins only |
| Diagram, dimensions, energy label | crop of the margins only |
| Banner, logo alone | reported, not cleaned |

- The product is never retouched: no text removed from it, no upscaling, no generated pixel on it. A small image is
  replaced by a better source, not enlarged.
- The original is always kept. The cleaned file is stored on disk next to it, and the store keeps its reference.
- The cleaned file has its own URL, which carries the version, so no cache serves an older file.
- An automatic check falls back to the original when the cut-out is doubtful.
- A vertical is enabled after a review of 200 of its images, across all kinds. The site and the shopping feed then both
  serve the cleaned images.

### 7. Cover

`api` takes the cover from the first of these groups that is not empty:

1. images without added text, at least 600 px on the short side;
2. images without added text, at least 300 px on the short side;
3. the current rule.

An image that has not been analysed only enters at step 3.

Two conditions keep a replacement from being worse than the image of the current rule:

- it shows the same view: same image group, or a similarity to the centre of that group that reaches the grouping
  threshold. Otherwise an accessory or the back of the product could replace its front;
- it does not take a product under 500 px on the short side when the image of the current rule reaches it: the Google CSS
  feed refuses a smaller cover.

## Changes per module

| Module | Today | Target |
|---|---|---|
| `services/image-analysis` (new) | - | every image computation, CPU or GPU |
| `services/analysis-store` (new) | - | index, GTINs, versions, failures, reservations |
| `image-worker` (new) | - | optional worker, Docker, GPU |
| `services/embedding-djl` | DJL and PyTorch vector | removed |
| `services/image-processing` | ImageMagick conversion, dimensions | absorbed by `image-analysis`, removed |
| `api` | downloads and computes in the batch | downloads at night, applies product rules, serves the worker routes |
| `model` | vector stored in `ImageInfo` | field removed |
| `front-api` | links to the original | links to the cleaned file where the vertical is enabled |
| `ui` | serves the original files, depends on `image-processing` without using it | also serves the cleaned files, dependency dropped |
| `commons` | depends on the two removed modules | dependencies dropped |

## Lots

Each lot is useful alone, and the work can stop after any of them.

| Lot | Content | Proof expected |
|---|---|---|
| 1 | Duplicates set aside before the analysis, with a counter (GOU-5525) | batch time and number of images analysed, before and after |
| 2 | Cover rule (section 7), once OCR runs in production | share of covers with added text, per vertical |
| 3 | `image-analysis`, reference set, ONNX Runtime alone; PDF code in its own module | same results on the reference set |
| 4 | `analysis-store`, vectors out of the product | size of a product, same groups and covers, time to rebuild the store |
| 5 | Night download, lots, `image-worker` | images per second on CPU and GPU, batch with the worker off, key refused on every other route |
| 6 | Trial of one model for images and text, against the current one; it also feeds the trial of ADR 0012 | reference set, judged queries |
| 7 | `kind` and `clean`, one vertical at a time | review of 200 images per vertical, disk space checked first |

## Consequences

- An image is computed once per version, whatever the number of products and feeds that carry it.
- The product gets lighter for every reader and writer. The effect on the feed pass is not known: most of the products it
  writes have no vertical, hence no vector.
- There is one more index to operate, and a rule to keep: only `analysis-store` touches it.
- Cleaning every image adds files: about 430,000 on beta, or 43 GB at 100 KB each (estimate, before duplicates are
  removed).
- Once duplicates are gone, the daily flow of new images is small. The worker is then mostly useful for catch-ups: a new
  model version, a new vertical, the first cleaning.
