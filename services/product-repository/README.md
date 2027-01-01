# Product Repository

The **Product Repository** service handles indexing and retrieval of products in an Elasticsearch cluster. It provides queue based workers for ingesting full product documents and partial updates so that writes do not block user facing requests.

## Purpose

- Index products into Elasticsearch for fast search and filtering
- Retrieve products by identifiers or search criteria
- Process full updates and partial updates via background worker threads

## Directory Structure

```
services/product-repository
├── pom.xml
├── src
│   └── main
│       ├── java
│       │   └── org
│       │       └── open4goods
│       │           └── services
│       │               └── productrepository
│       │                   ├── config
│       │                   │   └── IndexationConfig.java
│       │                   ├── services
│       │                   │   └── ProductRepository.java
│       │                   └── workers
│       │                       ├── FullProductIndexationWorker.java
│       │                       └── PartialProductIndexationWorker.java
│       └── resources
```

## Configuration

The `IndexationConfig` class exposes properties controlling worker counts, queue sizes and bulk sizes used when indexing data. Adjust these values in your Spring configuration:

```java
IndexationConfig config = new IndexationConfig();
config.setProductWorkers(2);                // number of threads for full products
config.setPartialProductWorkers(2);         // number of threads for partial updates
config.setProductsQueueMaxSize(5000);       // queue capacity for full products
```

## Example Usage

Create a repository instance with a configured `IndexationConfig` and enqueue products for indexing. All writes are processed asynchronously by the workers.

```java
IndexationConfig config = new IndexationConfig();
ProductRepository repo = new ProductRepository(config);

// index a product
repo.save(product);

// export all indexed products as a stream (complete products, 1000 per page)
Stream<Product> all = repo.exportAll();

// export only a few fields (projection): larger pages (5000) are safe
Stream<Product> keys = repo.exportAll(new String[] {"gtinInfos"});
```

## Queues and shutdown

`IndexationQueue` follows the products until their bulk has ended, not until a worker has taken them (GOU-5092):

- `awaitQueuedProductsWritten(timeout)` waits for the products queued before the call, never for those queued after it.
  It returns the number of products left, 0 when all are written or refused by Elasticsearch.
- `stopIndexation(timeout)` closes both queues, lets the workers write what they hold, then drops what is left and
  returns the losses by queue. The api calls it before its Elasticsearch client closes (`IndexationShutdown`).
- A repository built without `IndexationConfig` (front-api, ui) has no queue: both return at once.
- `pendingWrites(ids)` returns the ids whose full or partial write still waits in a queue, and `awaitWritten(ids,
  timeout)` waits until each such write has ended, whether written, refused or failed (GOU-5665). `PendingWrites`
  starts following an id when the queue accepts its product and stops at the `done` of its batch or at the `drain`.
  The realtime aggregation calls both, so that it never reads a product in a version older than the one it queued.
- An `IndexationQueue` can be split into partitions by a key (the api splits the data fragments by product id, one
  partition per worker). The capacity is shared between the partitions and the positions stay global, so
  `settledThrough` keeps its meaning.

## Partial updates

The realtime aggregation queues a `ProductPartialUpdateHolder` (`lastChange`, `price`, `offersCount`) when a
fragment did not change. `ProductRepository.bulkUpdateDocument` writes it with a painless script
(`PARTIAL_UPDATE_SCRIPT`) that replaces each changed top-level field, as a full indexation would. A `doc` update
merged objects instead: the client serializer omits null properties, so a `price.minPrice` recomputed to null kept
the expired offer in the index, and a sub-field or a trend that disappeared stayed too (GOU-1784).
`ProductRepositoryPartialUpdateIT` checks it against a real Elasticsearch (not run by the PR CI).

## Current ImpactScore rule

`ProductRepository.currentImpactScoreQuery` and `currentImpactScoreSort` hold the query side of the "current
methodology only" rule (`docs/impactscore/v2-design.md`, 4.2): a score counts when its
`impactScoreMeta.methodologyVersion` is one the vertical's version accepts (`ImpactScoreConfig.currentMethodologyVersions(int)`:
itself, and 2 in version 3) and, for a product without offers (`offersCount` 0 or missing), when its
`impactScoreMeta.methodologyRevision` is the vertical's `ImpactScoreConfig.requiredRevisionWithoutOffers()`
(GOU-4734; `null`, in version 3: any revision). The search filters, sort and histogram, the brand scores and `exportVerticalForSitemap` use them, so they
agree with `ImpactScoreConfig.isCurrentMethodology(ImpactScoreConfig, Product)` on the product page.
`ProductRepositorySitemapExportIT` checks the rule against a real Elasticsearch.

The rated counters (`countMainIndexValidAndRated(Map)`, `countMainIndexHavingImpactScore(Map)`,
`countMainIndexValidAndRated(vertical, config)`) and `getRandomProducts(vertical, config, limit)` apply it too
(GOU-4665): the caller passes the `ImpactScoreConfig` of each vertical (`impactScoreConfigs(Collection<VerticalConfig>)`)
or of the vertical, `null` for no rule. They are not cached here, since `ImpactScoreConfig` has no value equality: the
caller caches. `ProductRepositoryCurrentImpactScoreCountIT` checks them against a real Elasticsearch.

## Export page sizes

A complete product weighs about 21 KB on average in production, and the Elasticsearch client rejects
responses above 100 MB (GOU-1134, GOU-1203). Reads of complete products therefore use pages of
`ProductRepository.FULL_PRODUCT_PAGE_SIZE` (1000) at most; only exports with a source projection use 5000.
A unit test fails if an export of complete products exceeds that constant.

## How to Build

From this directory:

```bash
mvn clean install
```

Or from the repository root:

```bash
mvn -pl services/product-repository -am clean install
```

## Testing

Run the tests with:

```bash
mvn test
```

Contributions are welcome! Please ensure that code changes include documentation and tests where applicable.
